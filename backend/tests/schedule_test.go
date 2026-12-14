package tests

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"docverse/backend/internal/schedule"
)

func TestScheduledTimeLockEnforcedBeforeDelivery(t *testing.T) {
	mgr, err := schedule.NewManager(t.TempDir(), 5*1024*1024)
	if err != nil {
		t.Fatalf("NewManager failed: %v", err)
	}
	now := time.Now()
	mgr.SetNowFunc(func() time.Time { return now })

	h := schedule.NewHandler(mgr)
	mux := http.NewServeMux()
	h.Register(mux)
	srv := httptest.NewServer(mux)
	defer srv.Close()

	deliverAt := now.Add(30 * time.Minute)
	body, _ := json.Marshal(map[string]any{
		"sender_device_name": "Phone",
		"filename":           "exam.dvlock",
		"deliver_after_ms":   deliverAt.UnixMilli(),
		"expires_at_ms":      deliverAt.Add(2 * time.Hour).UnixMilli(),
	})
	resp, _ := http.Post(srv.URL+"/v1/schedule/create", "application/json", bytes.NewReader(body))
	if resp.StatusCode != http.StatusCreated {
		t.Fatalf("create failed: %d", resp.StatusCode)
	}
	var created struct {
		ID           string `json:"id"`
		PickupSecret string `json:"pickup_secret"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&created)
	resp.Body.Close()

	putReq, _ := http.NewRequest(http.MethodPut, srv.URL+"/v1/schedule/"+created.ID+"/blob", bytes.NewBufferString("LOCKED_BLOB"))
	putReq.Header.Set("X-Schedule-Secret", created.PickupSecret)
	putResp, _ := http.DefaultClient.Do(putReq)
	if putResp.StatusCode != http.StatusOK {
		t.Fatalf("upload failed: %d", putResp.StatusCode)
	}
	putResp.Body.Close()

	// Early pickup must return 423 Locked
	earlyResp, _ := http.Get(srv.URL + "/v1/schedule/" + created.ID + "/deliver")
	if earlyResp.StatusCode != http.StatusLocked {
		t.Fatalf("expected 423 Locked before deliver_after, got %d", earlyResp.StatusCode)
	}
	earlyResp.Body.Close()

	// Advance past deliver_after -> succeeds cleanly
	mgr.SetNowFunc(func() time.Time { return deliverAt.Add(1 * time.Second) })
	okResp, _ := http.Get(srv.URL + "/v1/schedule/" + created.ID + "/deliver")
	if okResp.StatusCode != http.StatusOK {
		t.Fatalf("expected 200 OK after deliver_after, got %d", okResp.StatusCode)
	}
	okResp.Body.Close()
}
