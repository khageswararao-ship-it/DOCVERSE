package schedule

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"time"
)

type Handler struct {
	mgr *Manager
}

func NewHandler(mgr *Manager) *Handler {
	return &Handler{mgr: mgr}
}

func (h *Handler) Register(mux *http.ServeMux) {
	mux.HandleFunc("POST /v1/schedule/create", h.create)
	mux.HandleFunc("PUT /v1/schedule/{id}/blob", h.upload)
	mux.HandleFunc("GET /v1/schedule/{id}/status", h.status)
	mux.HandleFunc("GET /v1/schedule/{id}/deliver", h.deliver)
}

func (h *Handler) create(w http.ResponseWriter, r *http.Request) {
	var body struct {
		SenderName     string `json:"sender_device_name"`
		Filename       string `json:"filename"`
		DeliverAfterMs int64  `json:"deliver_after_ms"`
		ExpiresAtMs    int64  `json:"expires_at_ms"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 16*1024)).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	deliverAt := time.UnixMilli(body.DeliverAfterMs)
	expAt := time.UnixMilli(body.ExpiresAtMs)
	if body.ExpiresAtMs <= 0 {
		expAt = deliverAt.Add(24 * time.Hour)
	}
	job, err := h.mgr.Create(body.SenderName, body.Filename, deliverAt, expAt)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{
		"id":            job.ID,
		"pickup_code":   job.PickupCode,
		"pickup_secret": job.PickupSecret,
		"status":        job.Status,
	})
}

func (h *Handler) upload(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	secret := r.Header.Get("X-Schedule-Secret")
	job, err := h.mgr.UploadEncrypted(id, secret, r.Body)
	if err != nil {
		writeErr(w, statusCode(err), err.Error())
		return
	}
	writeJSON(w, http.StatusOK, job)
}

func (h *Handler) status(w http.ResponseWriter, r *http.Request) {
	job, err := h.mgr.Status(r.PathValue("id"))
	if err != nil {
		writeErr(w, statusCode(err), err.Error())
		return
	}
	writeJSON(w, http.StatusOK, job)
}

func (h *Handler) deliver(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	f, _, err := h.mgr.OpenForDelivery(id)
	if err != nil {
		writeErr(w, statusCode(err), err.Error())
		return
	}
	defer f.Close()
	w.Header().Set("Content-Type", "application/octet-stream")
	if _, err := io.Copy(w, f); err == nil {
		h.mgr.MarkDeliveredAndWipe(id)
	}
}

func statusCode(err error) int {
	switch {
	case errors.Is(err, ErrTooEarly):
		return http.StatusLocked
	case errors.Is(err, ErrUnauthorized):
		return http.StatusUnauthorized
	case errors.Is(err, ErrTooLarge):
		return http.StatusRequestEntityTooLarge
	default:
		return http.StatusNotFound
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
