package connect

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"strings"

	"docverse/backend/internal/middleware"
)

type Handler struct {
	mgr     *Manager
	limiter *middleware.RateLimiter
}

func NewHandler(mgr *Manager, limiter *middleware.RateLimiter) *Handler {
	return &Handler{mgr: mgr, limiter: limiter}
}

func (h *Handler) Register(mux *http.ServeMux) {
	mux.HandleFunc("POST /v1/connect/session", h.limiter.Wrap(h.createSession))
	mux.HandleFunc("GET /v1/connect/session/{code}/pubkey", h.limiter.Wrap(h.getPubKey))
	mux.HandleFunc("GET /v1/connect/session/{code}/status", h.getStatus)
	mux.HandleFunc("DELETE /v1/connect/session/{code}", h.cancelSession)
	mux.HandleFunc("POST /v1/connect/request", h.limiter.Wrap(h.submitRequest))
	mux.HandleFunc("POST /v1/connect/respond", h.respond)
	mux.HandleFunc("POST /v1/connect/session/{code}/complete", h.completeSession)
	mux.HandleFunc("PUT /v1/relay/{code}/{fileId}", h.uploadRelay)
	mux.HandleFunc("GET /v1/relay/{code}/{fileId}", h.downloadRelay)
}

func (h *Handler) createSession(w http.ResponseWriter, r *http.Request) {
	var body struct {
		ReceiverDeviceName string `json:"receiver_device_name"`
		ReceiverPubKeyB64  string `json:"receiver_pubkey_b64"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 16*1024)).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid request payload")
		return
	}
	if strings.TrimSpace(body.ReceiverPubKeyB64) == "" {
		writeErr(w, http.StatusBadRequest, "receiver_pubkey_b64 required")
		return
	}
	if body.ReceiverDeviceName == "" {
		body.ReceiverDeviceName = "DOCVERSE Device"
	}

	sess, err := h.mgr.CreateSession(body.ReceiverDeviceName, body.ReceiverPubKeyB64)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}

	writeJSON(w, http.StatusCreated, map[string]any{
		"code":            sess.Code,
		"receiver_secret": sess.ReceiverSecret,
		"expires_in":      int(sess.ExpiresAt.Sub(sess.CreatedAt).Seconds()),
		"expires_at":      sess.ExpiresAt.UnixMilli(),
	})
}

func (h *Handler) getPubKey(w http.ResponseWriter, r *http.Request) {
	code := r.PathValue("code")
	devName, pubKey, err := h.mgr.GetPublicKey(code)
	if err != nil {
		writeDomainErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{
		"code":                 NormalizeCode(code),
		"receiver_device_name": devName,
		"receiver_pubkey_b64":  pubKey,
	})
}

func (h *Handler) submitRequest(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Code             string         `json:"code"`
		SenderDeviceName string         `json:"sender_device_name"`
		SenderPubKeyB64  string         `json:"sender_pubkey_b64"`
		MessageCipherB64 string         `json:"message_ciphertext_b64"`
		Files            []FileManifest `json:"files"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 256*1024)).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid request payload")
		return
	}
	if strings.TrimSpace(body.Code) == "" || strings.TrimSpace(body.SenderPubKeyB64) == "" || len(body.Files) == 0 {
		writeErr(w, http.StatusBadRequest, "code, sender_pubkey_b64 and files are required")
		return
	}
	if body.SenderDeviceName == "" {
		body.SenderDeviceName = "Sender Device"
	}

	sess, senderSecret, err := h.mgr.SubmitRequest(body.Code, TransferRequest{
		SenderDeviceName: body.SenderDeviceName,
		SenderPubKeyB64:  body.SenderPubKeyB64,
		MessageCipherB64: body.MessageCipherB64,
		Files:            body.Files,
	})
	if err != nil {
		writeDomainErr(w, err)
		return
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"code":                 sess.Code,
		"sender_secret":        senderSecret,
		"receiver_device_name": sess.ReceiverDevice,
		"receiver_pubkey_b64":  sess.ReceiverPubKeyB64,
		"status":               sess.Status,
	})
}

func (h *Handler) respond(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Code           string `json:"code"`
		ReceiverSecret string `json:"receiver_secret"`
		Decision       string `json:"decision"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 8*1024)).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	sess, err := h.mgr.Respond(body.Code, body.ReceiverSecret, body.Decision)
	if err != nil {
		writeDomainErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, sess)
}

func (h *Handler) getStatus(w http.ResponseWriter, r *http.Request) {
	code := r.PathValue("code")
	secret := r.Header.Get("X-Session-Secret")
	sess, err := h.mgr.GetStatus(code, secret)
	if err != nil {
		writeDomainErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, sess)
}

func (h *Handler) cancelSession(w http.ResponseWriter, r *http.Request) {
	code := r.PathValue("code")
	secret := r.Header.Get("X-Session-Secret")
	if err := h.mgr.CancelSession(code, secret); err != nil {
		writeDomainErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"status": StatusCancelled})
}

func (h *Handler) completeSession(w http.ResponseWriter, r *http.Request) {
	code := r.PathValue("code")
	secret := r.Header.Get("X-Session-Secret")
	if err := h.mgr.CompleteSession(code, secret); err != nil {
		writeDomainErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"status": StatusCompleted})
}

func (h *Handler) uploadRelay(w http.ResponseWriter, r *http.Request) {
	code := r.PathValue("code")
	fileID := r.PathValue("fileId")
	secret := r.Header.Get("X-Session-Secret")
	if err := h.mgr.StoreRelayChunk(code, secret, fileID, r.Body); err != nil {
		writeDomainErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"uploaded": fileID})
}

func (h *Handler) downloadRelay(w http.ResponseWriter, r *http.Request) {
	code := r.PathValue("code")
	fileID := r.PathValue("fileId")
	secret := r.Header.Get("X-Session-Secret")
	f, err := h.mgr.OpenRelayFile(code, secret, fileID)
	if err != nil {
		writeDomainErr(w, err)
		return
	}
	defer f.Close()
	w.Header().Set("Content-Type", "application/octet-stream")
	_, _ = io.Copy(w, f)
}

func writeDomainErr(w http.ResponseWriter, err error) {
	switch {
	case errors.Is(err, ErrSessionNotFound), errors.Is(err, ErrFileNotFound):
		writeErr(w, http.StatusNotFound, err.Error())
	case errors.Is(err, ErrUnauthorized):
		writeErr(w, http.StatusUnauthorized, err.Error())
	case errors.Is(err, ErrReplayOrClaimed):
		writeErr(w, http.StatusConflict, err.Error())
	case errors.Is(err, ErrFileTooLarge):
		writeErr(w, http.StatusRequestEntityTooLarge, err.Error())
	default:
		writeErr(w, http.StatusBadRequest, err.Error())
	}
}

func writeErr(w http.ResponseWriter, status int, msg string) {
	writeJSON(w, status, map[string]string{"error": msg})
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}
