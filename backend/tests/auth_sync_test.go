package tests

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	"docverse/backend/internal/auth"
	syncpkg "docverse/backend/internal/sync"
)

func TestAuthDeviceRevokeAndSelectiveSyncConflict(t *testing.T) {
	authSvc := auth.NewService()
	authH := auth.NewHandler(authSvc)
	syncMgr, err := syncpkg.NewManager(t.TempDir(), authSvc)
	if err != nil {
		t.Fatalf("NewManager failed: %v", err)
	}

	mux := http.NewServeMux()
	authH.RegisterRoutes(mux)
	syncMgr.RegisterRoutes(mux)
	srv := httptest.NewServer(mux)
	defer srv.Close()

	// 1. Register user + device
	regResp, _ := http.Post(srv.URL+"/v1/auth/register", "application/json",
		bytes.NewBufferString(`{"email":"user@docverse.app","password":"secret123","device_name":"Phone1","platform":"android"}`))
	if regResp.StatusCode != http.StatusCreated {
		t.Fatalf("register failed: %d", regResp.StatusCode)
	}
	var reg struct {
		Token    string `json:"token"`
		DeviceID string `json:"device_id"`
	}
	_ = json.NewDecoder(regResp.Body).Decode(&reg)
	regResp.Body.Close()

	// 2. Push encrypted sync file
	pushReq, _ := http.NewRequest(http.MethodPut, srv.URL+"/v1/sync/file/doc1", bytes.NewBufferString("E2EE_V1"))
	pushReq.Header.Set("Authorization", "Bearer "+reg.Token)
	pushReq.Header.Set("X-Folder-Id", "f1")
	pushReq.Header.Set("X-Filename", "notes.pdf")
	pushReq.Header.Set("X-Sha256", "hash_v1")
	pushResp, _ := http.DefaultClient.Do(pushReq)
	if pushResp.StatusCode != http.StatusOK {
		t.Fatalf("push v1 failed: %d", pushResp.StatusCode)
	}
	pushResp.Body.Close()

	// 3. Pushing differing hash without force returns 409 Conflict
	conflictReq, _ := http.NewRequest(http.MethodPut, srv.URL+"/v1/sync/file/doc1", bytes.NewBufferString("E2EE_V2"))
	conflictReq.Header.Set("Authorization", "Bearer "+reg.Token)
	conflictReq.Header.Set("X-Sha256", "hash_v2")
	conflictResp, _ := http.DefaultClient.Do(conflictReq)
	if conflictResp.StatusCode != http.StatusConflict {
		t.Fatalf("expected 409 conflict, got %d", conflictResp.StatusCode)
	}
	conflictResp.Body.Close()

	// 4. Revoke device -> sync blocked with 401
	revReq, _ := http.NewRequest(http.MethodPost, srv.URL+"/v1/devices/revoke",
		bytes.NewBufferString(`{"device_id":"`+reg.DeviceID+`"}`))
	revReq.Header.Set("Authorization", "Bearer "+reg.Token)
	revResp, _ := http.DefaultClient.Do(revReq)
	if revResp.StatusCode != http.StatusOK {
		t.Fatalf("revoke failed: %d", revResp.StatusCode)
	}
	revResp.Body.Close()

	deltaReq, _ := http.NewRequest(http.MethodGet, srv.URL+"/v1/sync/delta", nil)
	deltaReq.Header.Set("Authorization", "Bearer "+reg.Token)
	deltaResp, _ := http.DefaultClient.Do(deltaReq)
	if deltaResp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expected 401 after device revoke, got %d", deltaResp.StatusCode)
	}
	deltaResp.Body.Close()
}
