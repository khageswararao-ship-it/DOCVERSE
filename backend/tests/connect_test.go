package tests

import (
	"bytes"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"docverse/backend/internal/connect"
	"docverse/backend/internal/middleware"
)

func setupTestServer(t *testing.T, ttl time.Duration) (*httptest.Server, *connect.Manager) {
	t.Helper()
	mgr, err := connect.NewManager(t.TempDir(), ttl, 10*1024*1024)
	if err != nil {
		t.Fatalf("NewManager failed: %v", err)
	}
	limiter := middleware.NewRateLimiter(50)
	h := connect.NewHandler(mgr, limiter)
	mux := http.NewServeMux()
	h.Register(mux)
	return httptest.NewServer(mux), mgr
}

func TestConnectFullEndToEndRelayAndCleanup(t *testing.T) {
	srv, mgr := setupTestServer(t, 5*time.Minute)
	defer srv.Close()

	// 1. Receiver creates 5-min session
	resp, err := http.Post(srv.URL+"/v1/connect/session", "application/json",
		bytes.NewBufferString(`{"receiver_device_name":"Pixel Phone","receiver_pubkey_b64":"REC_PUB_KEY"}`))
	if err != nil || resp.StatusCode != http.StatusCreated {
		t.Fatalf("create session failed: %v status=%v", err, resp.StatusCode)
	}
	var created struct {
		Code           string `json:"code"`
		ReceiverSecret string `json:"receiver_secret"`
		ExpiresIn      int    `json:"expires_in"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&created)
	resp.Body.Close()

	if created.ExpiresIn != 300 {
		t.Fatalf("expected 300s expiry, got %d", created.ExpiresIn)
	}

	// 2. Sender submits multi-file request
	reqBody := map[string]any{
		"code":                   created.Code,
		"sender_device_name":     "Laptop",
		"sender_pubkey_b64":      "SEND_PUB_KEY",
		"message_ciphertext_b64": "ENC_MSG",
		"files": []map[string]any{
			{"file_id": "f1", "filename": "notes.pdf", "mime_type": "application/pdf", "size_bytes": 1200, "sha256_hash": "abc"},
		},
	}
	rawReq, _ := json.Marshal(reqBody)
	resp, err = http.Post(srv.URL+"/v1/connect/request", "application/json", bytes.NewReader(rawReq))
	if err != nil || resp.StatusCode != http.StatusOK {
		t.Fatalf("submit request failed: %v status=%v", err, resp.StatusCode)
	}
	var sent struct {
		SenderSecret string `json:"sender_secret"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&sent)
	resp.Body.Close()

	// Replay/duplicate request using same 5-min code must be blocked (409 Conflict)
	respReplay, _ := http.Post(srv.URL+"/v1/connect/request", "application/json", bytes.NewReader(rawReq))
	if respReplay.StatusCode != http.StatusConflict {
		t.Fatalf("expected 409 on code reuse, got %d", respReplay.StatusCode)
	}
	respReplay.Body.Close()

	// 3. Receiver accepts transfer
	acceptBody, _ := json.Marshal(map[string]string{
		"code":            created.Code,
		"receiver_secret": created.ReceiverSecret,
		"decision":        "accept",
	})
	resp, _ = http.Post(srv.URL+"/v1/connect/respond", "application/json", bytes.NewReader(acceptBody))
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("accept failed: status=%d", resp.StatusCode)
	}
	resp.Body.Close()

	// 4. Sender uploads encrypted relay blob
	putReq, _ := http.NewRequest(http.MethodPut, srv.URL+"/v1/relay/"+created.Code+"/f1", bytes.NewBufferString("CIPHERTEXT_BLOB"))
	putReq.Header.Set("X-Session-Secret", sent.SenderSecret)
	putResp, err := http.DefaultClient.Do(putReq)
	if err != nil || putResp.StatusCode != http.StatusOK {
		t.Fatalf("relay upload failed: %v status=%d", err, putResp.StatusCode)
	}
	putResp.Body.Close()

	// 5. Receiver downloads encrypted relay blob
	getReq, _ := http.NewRequest(http.MethodGet, srv.URL+"/v1/relay/"+created.Code+"/f1", nil)
	getReq.Header.Set("X-Session-Secret", created.ReceiverSecret)
	getResp, err := http.DefaultClient.Do(getReq)
	if err != nil || getResp.StatusCode != http.StatusOK {
		t.Fatalf("relay download failed: %v status=%d", err, getResp.StatusCode)
	}
	gotBytes, _ := io.ReadAll(getResp.Body)
	getResp.Body.Close()
	if string(gotBytes) != "CIPHERTEXT_BLOB" {
		t.Fatalf("unexpected relay bytes: %s", string(gotBytes))
	}

	// 6. Receiver completes session -> cleans up session & temp relay file immediately
	doneReq, _ := http.NewRequest(http.MethodPost, srv.URL+"/v1/connect/session/"+created.Code+"/complete", nil)
	doneReq.Header.Set("X-Session-Secret", created.ReceiverSecret)
	doneResp, _ := http.DefaultClient.Do(doneReq)
	if doneResp.StatusCode != http.StatusOK {
		t.Fatalf("complete failed: status=%d", doneResp.StatusCode)
	}
	doneResp.Body.Close()

	if mgr.ActiveCount() != 0 {
		t.Fatalf("expected 0 active sessions after completion, got %d", mgr.ActiveCount())
	}
}

func TestExpiredFiveMinuteIdIsRejected(t *testing.T) {
	srv, mgr := setupTestServer(t, 5*time.Minute)
	defer srv.Close()

	now := time.Now()
	mgr.SetNowFunc(func() time.Time { return now })

	resp, _ := http.Post(srv.URL+"/v1/connect/session", "application/json",
		bytes.NewBufferString(`{"receiver_device_name":"Phone","receiver_pubkey_b64":"PK"}`))
	var created struct {
		Code string `json:"code"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&created)
	resp.Body.Close()

	// Advance clock past 5 minutes
	mgr.SetNowFunc(func() time.Time { return now.Add(5*time.Minute + 2*time.Second) })

	reqBody := `{"code":"` + created.Code + `","sender_device_name":"S","sender_pubkey_b64":"SPK","files":[{"file_id":"f1","filename":"a.pdf","mime_type":"application/pdf","size_bytes":100,"sha256_hash":"h"}]}`
	resp2, _ := http.Post(srv.URL+"/v1/connect/request", "application/json", bytes.NewBufferString(reqBody))
	if resp2.StatusCode != http.StatusNotFound {
		t.Fatalf("expected 404 for expired 5-min ID, got %d", resp2.StatusCode)
	}
	resp2.Body.Close()
}
