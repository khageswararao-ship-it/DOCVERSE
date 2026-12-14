package sync

import (
	"encoding/json"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"sync"

	"docverse/backend/internal/auth"
)

type SyncedFileMeta struct {
	DocumentID string `json:"document_id"`
	FolderID   string `json:"folder_id"`
	FolderName string `json:"folder_name"`
	Filename   string `json:"filename"`
	Sha256Hash string `json:"sha256_hash"`
	SizeBytes  int64  `json:"size_bytes"`
	Version    int    `json:"version"`
	UpdatedAt  int64  `json:"updated_at"`
}

type Manager struct {
	mu      sync.RWMutex
	baseDir string
	// userID -> docID -> metadata
	index   map[string]map[string]SyncedFileMeta
	authSvc *auth.Service
}

func NewManager(baseDir string, authSvc *auth.Service) (*Manager, error) {
	if err := os.MkdirAll(baseDir, 0o700); err != nil {
		return nil, err
	}
	return &Manager{
		baseDir: baseDir,
		index:   make(map[string]map[string]SyncedFileMeta),
		authSvc: authSvc,
	}, nil
}

func (m *Manager) RegisterRoutes(mux *http.ServeMux) {
	mux.HandleFunc("GET /v1/sync/delta", m.handleDelta)
	mux.HandleFunc("PUT /v1/sync/file/{docId}", m.handlePushFile)
	mux.HandleFunc("GET /v1/sync/file/{docId}", m.handlePullFile)
}

func (m *Manager) handleDelta(w http.ResponseWriter, r *http.Request) {
	userID, _, err := m.authSvc.Authenticate(auth.ExtractBearer(r))
	if err != nil {
		writeErr(w, http.StatusUnauthorized, err.Error())
		return
	}
	m.mu.RLock()
	defer m.mu.RUnlock()
	userFiles := m.index[userID]
	list := make([]SyncedFileMeta, 0, len(userFiles))
	for _, meta := range userFiles {
		list = append(list, meta)
	}
	writeJSON(w, http.StatusOK, map[string]any{"files": list})
}

func (m *Manager) handlePushFile(w http.ResponseWriter, r *http.Request) {
	userID, _, err := m.authSvc.Authenticate(auth.ExtractBearer(r))
	if err != nil {
		writeErr(w, http.StatusUnauthorized, err.Error())
		return
	}
	docID := r.PathValue("docId")
	folderID := r.Header.Get("X-Folder-Id")
	folderName := r.Header.Get("X-Folder-Name")
	filename := r.Header.Get("X-Filename")
	sha := r.Header.Get("X-Sha256")
	forceOverwrite := r.Header.Get("X-Force-Overwrite") == "true"

	m.mu.Lock()
	if m.index[userID] == nil {
		m.index[userID] = make(map[string]SyncedFileMeta)
	}
	existing, exists := m.index[userID][docID]
	if exists && existing.Sha256Hash != "" && sha != "" && existing.Sha256Hash != sha && !forceOverwrite {
		m.mu.Unlock()
		writeJSON(w, http.StatusConflict, map[string]any{
			"error":       "sync_conflict",
			"server_meta": existing,
		})
		return
	}
	m.mu.Unlock()

	userDir := filepath.Join(m.baseDir, userID)
	if err := os.MkdirAll(userDir, 0o700); err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	targetPath := filepath.Join(userDir, docID+".sync.enc")
	f, err := os.OpenFile(targetPath, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	written, err := io.Copy(f, io.LimitReader(r.Body, 250*1024*1024))
	_ = f.Close()
	if err != nil {
		_ = os.Remove(targetPath)
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}

	m.mu.Lock()
	ver := 1
	if exists {
		ver = existing.Version + 1
	}
	meta := SyncedFileMeta{
		DocumentID: docID,
		FolderID:   folderID,
		FolderName: folderName,
		Filename:   filename,
		Sha256Hash: sha,
		SizeBytes:  written,
		Version:    ver,
	}
	m.index[userID][docID] = meta
	m.mu.Unlock()

	writeJSON(w, http.StatusOK, meta)
}

func (m *Manager) handlePullFile(w http.ResponseWriter, r *http.Request) {
	userID, _, err := m.authSvc.Authenticate(auth.ExtractBearer(r))
	if err != nil {
		writeErr(w, http.StatusUnauthorized, err.Error())
		return
	}
	docID := r.PathValue("docId")
	targetPath := filepath.Join(m.baseDir, userID, docID+".sync.enc")
	f, err := os.Open(targetPath)
	if err != nil {
		writeErr(w, http.StatusNotFound, "synced file not found")
		return
	}
	defer f.Close()
	w.Header().Set("Content-Type", "application/octet-stream")
	_, _ = io.Copy(w, f)
}

func writeErr(w http.ResponseWriter, status int, msg string) {
	writeJSON(w, status, map[string]string{"error": msg})
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}
