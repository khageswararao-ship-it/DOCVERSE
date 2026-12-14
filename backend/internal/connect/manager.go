package connect

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"math/big"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

var (
	ErrSessionNotFound  = errors.New("session not found or expired")
	ErrUnauthorized     = errors.New("invalid session secret")
	ErrReplayOrClaimed  = errors.New("transfer ID already used or waiting on a sender")
	ErrInvalidState     = errors.New("operation not valid in current session state")
	ErrFileTooLarge     = errors.New("file exceeds relay transfer limit")
	ErrFileNotFound     = errors.New("relay file not found")
)

const (
	StatusWaiting    = "waiting"
	StatusRequested  = "requested"
	StatusAccepted   = "accepted"
	StatusRejected   = "rejected"
	StatusCompleted  = "completed"
	StatusCancelled  = "cancelled"
)

const codeAlphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

type FileManifest struct {
	FileID     string `json:"file_id"`
	Filename   string `json:"filename"`
	MimeType   string `json:"mime_type"`
	SizeBytes  int64  `json:"size_bytes"`
	Sha256Hash string `json:"sha256_hash"`
	Uploaded   bool   `json:"uploaded"`
}

type TransferRequest struct {
	SenderDeviceName  string         `json:"sender_device_name"`
	SenderPubKeyB64   string         `json:"sender_pubkey_b64"`
	MessageCipherB64  string         `json:"message_ciphertext_b64"`
	Files             []FileManifest `json:"files"`
	TotalBytes        int64          `json:"total_bytes"`
	RequestedAt       int64          `json:"requested_at"`
}

type Session struct {
	Code              string           `json:"code"`
	ReceiverSecret    string           `json:"-"`
	SenderSecret      string           `json:"-"`
	ReceiverDevice    string           `json:"receiver_device_name"`
	ReceiverPubKeyB64 string           `json:"receiver_pubkey_b64"`
	Status            string           `json:"status"`
	CreatedAt         time.Time        `json:"created_at"`
	ExpiresAt         time.Time        `json:"expires_at"`
	Request           *TransferRequest `json:"request,omitempty"`
}

type Manager struct {
	mu             sync.RWMutex
	sessions       map[string]*Session
	relayDir       string
	ttl            time.Duration
	maxUploadBytes int64
	nowFn          func() time.Time
}

func NewManager(relayDir string, ttl time.Duration, maxUploadBytes int64) (*Manager, error) {
	if err := os.MkdirAll(relayDir, 0o700); err != nil {
		return nil, err
	}
	return &Manager{
		sessions:       make(map[string]*Session),
		relayDir:       relayDir,
		ttl:            ttl,
		maxUploadBytes: maxUploadBytes,
		nowFn:          time.Now,
	}, nil
}

// SetNowFunc allows deterministic time-travel testing for 5-minute expiry.
func (m *Manager) SetNowFunc(fn func() time.Time) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.nowFn = fn
}

func (m *Manager) CreateSession(receiverDevice, receiverPubKeyB64 string) (*Session, error) {
	m.mu.Lock()
	defer m.mu.Unlock()

	var code string
	for range 10 {
		candidate, err := generateCode()
		if err != nil {
			return nil, err
		}
		if _, exists := m.sessions[candidate]; !exists {
			code = candidate
			break
		}
	}
	if code == "" {
		return nil, errors.New("unable to allocate unique transfer code")
	}

	secret, err := randomHex(24)
	if err != nil {
		return nil, err
	}

	now := m.nowFn()
	sess := &Session{
		Code:              code,
		ReceiverSecret:    secret,
		ReceiverDevice:    strings.TrimSpace(receiverDevice),
		ReceiverPubKeyB64: strings.TrimSpace(receiverPubKeyB64),
		Status:            StatusWaiting,
		CreatedAt:         now,
		ExpiresAt:         now.Add(m.ttl),
	}
	m.sessions[code] = sess
	return cloneSession(sess), nil
}

func (m *Manager) GetPublicKey(code string) (string, string, error) {
	norm := NormalizeCode(code)
	m.mu.Lock()
	defer m.mu.Unlock()

	sess, ok := m.sessions[norm]
	if !ok || m.isExpiredLocked(sess) {
		if ok {
			m.cleanupSessionLocked(norm)
		}
		return "", "", ErrSessionNotFound
	}
	if sess.Status != StatusWaiting {
		return "", "", ErrReplayOrClaimed
	}
	return sess.ReceiverDevice, sess.ReceiverPubKeyB64, nil
}

func (m *Manager) SubmitRequest(code string, req TransferRequest) (*Session, string, error) {
	norm := NormalizeCode(code)
	m.mu.Lock()
	defer m.mu.Unlock()

	sess, ok := m.sessions[norm]
	if !ok || m.isExpiredLocked(sess) {
		if ok {
			m.cleanupSessionLocked(norm)
		}
		return nil, "", ErrSessionNotFound
	}
	if sess.Status != StatusWaiting {
		return nil, "", ErrReplayOrClaimed
	}
	if len(req.Files) == 0 {
		return nil, "", ErrInvalidState
	}

	var total int64
	for i := range req.Files {
		if req.Files[i].SizeBytes <= 0 || req.Files[i].SizeBytes > m.maxUploadBytes {
			return nil, "", ErrFileTooLarge
		}
		total += req.Files[i].SizeBytes
		req.Files[i].Uploaded = false
	}
	if total > m.maxUploadBytes {
		return nil, "", ErrFileTooLarge
	}
	req.TotalBytes = total
	req.RequestedAt = m.nowFn().UnixMilli()

	senderSecret, err := randomHex(24)
	if err != nil {
		return nil, "", err
	}

	sess.SenderSecret = senderSecret
	sess.Status = StatusRequested
	sess.Request = &req
	// Extend transfer window up to 15m once actively requested so multi-file transfers finish cleanly
	sess.ExpiresAt = m.nowFn().Add(15 * time.Minute)

	return cloneSession(sess), senderSecret, nil
}

func (m *Manager) Respond(code, receiverSecret, decision string) (*Session, error) {
	norm := NormalizeCode(code)
	m.mu.Lock()
	defer m.mu.Unlock()

	sess, ok := m.sessions[norm]
	if !ok || m.isExpiredLocked(sess) {
		return nil, ErrSessionNotFound
	}
	if !constantTimeEq(sess.ReceiverSecret, receiverSecret) {
		return nil, ErrUnauthorized
	}
	if sess.Status != StatusRequested {
		return nil, ErrInvalidState
	}

	switch strings.ToLower(strings.TrimSpace(decision)) {
	case "accept":
		sess.Status = StatusAccepted
	case "reject":
		sess.Status = StatusRejected
		m.cleanupRelayFilesLocked(norm)
	default:
		return nil, ErrInvalidState
	}
	return cloneSession(sess), nil
}

func (m *Manager) GetStatus(code, secret string) (*Session, error) {
	norm := NormalizeCode(code)
	m.mu.Lock()
	defer m.mu.Unlock()

	sess, ok := m.sessions[norm]
	if !ok || m.isExpiredLocked(sess) {
		if ok {
			m.cleanupSessionLocked(norm)
		}
		return nil, ErrSessionNotFound
	}
	if !constantTimeEq(sess.ReceiverSecret, secret) && !constantTimeEq(sess.SenderSecret, secret) {
		return nil, ErrUnauthorized
	}
	return cloneSession(sess), nil
}

func (m *Manager) CancelSession(code, secret string) error {
	norm := NormalizeCode(code)
	m.mu.Lock()
	defer m.mu.Unlock()

	sess, ok := m.sessions[norm]
	if !ok {
		return ErrSessionNotFound
	}
	if !constantTimeEq(sess.ReceiverSecret, secret) && !constantTimeEq(sess.SenderSecret, secret) {
		return ErrUnauthorized
	}
	sess.Status = StatusCancelled
	m.cleanupSessionLocked(norm)
	return nil
}

func (m *Manager) CompleteSession(code, receiverSecret string) error {
	norm := NormalizeCode(code)
	m.mu.Lock()
	defer m.mu.Unlock()

	sess, ok := m.sessions[norm]
	if !ok {
		return ErrSessionNotFound
	}
	if !constantTimeEq(sess.ReceiverSecret, receiverSecret) {
		return ErrUnauthorized
	}
	sess.Status = StatusCompleted
	m.cleanupSessionLocked(norm)
	return nil
}

func (m *Manager) StoreRelayChunk(code, senderSecret, fileID string, body io.Reader) error {
	norm := NormalizeCode(code)
	m.mu.Lock()
	sess, ok := m.sessions[norm]
	if !ok || m.isExpiredLocked(sess) {
		m.mu.Unlock()
		return ErrSessionNotFound
	}
	if !constantTimeEq(sess.SenderSecret, senderSecret) {
		m.mu.Unlock()
		return ErrUnauthorized
	}
	if sess.Status != StatusAccepted || sess.Request == nil {
		m.mu.Unlock()
		return ErrInvalidState
	}
	fileIdx := -1
	for i, f := range sess.Request.Files {
		if f.FileID == fileID {
			fileIdx = i
			break
		}
	}
	if fileIdx < 0 {
		m.mu.Unlock()
		return ErrFileNotFound
	}
	m.mu.Unlock()

	safeID := sanitizeID(fileID)
	sessionDir := filepath.Join(m.relayDir, norm)
	if err := os.MkdirAll(sessionDir, 0o700); err != nil {
		return err
	}
	targetPath := filepath.Join(sessionDir, safeID+".enc")
	f, err := os.OpenFile(targetPath, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		return err
	}
	defer f.Close()

	limited := io.LimitReader(body, m.maxUploadBytes+1024*1024)
	written, err := io.Copy(f, limited)
	if err != nil {
		_ = os.Remove(targetPath)
		return err
	}
	if written > m.maxUploadBytes {
		_ = os.Remove(targetPath)
		return ErrFileTooLarge
	}

	m.mu.Lock()
	if s, stillExists := m.sessions[norm]; stillExists && s.Request != nil && fileIdx < len(s.Request.Files) {
		s.Request.Files[fileIdx].Uploaded = true
	}
	m.mu.Unlock()
	return nil
}

func (m *Manager) OpenRelayFile(code, receiverSecret, fileID string) (*os.File, error) {
	norm := NormalizeCode(code)
	m.mu.RLock()
	sess, ok := m.sessions[norm]
	if !ok || m.isExpiredLocked(sess) {
		m.mu.RUnlock()
		return nil, ErrSessionNotFound
	}
	if !constantTimeEq(sess.ReceiverSecret, receiverSecret) {
		m.mu.RUnlock()
		return nil, ErrUnauthorized
	}
	if sess.Status != StatusAccepted {
		m.mu.RUnlock()
		return nil, ErrInvalidState
	}
	m.mu.RUnlock()

	safeID := sanitizeID(fileID)
	targetPath := filepath.Join(m.relayDir, norm, safeID+".enc")
	f, err := os.Open(targetPath)
	if err != nil {
		return nil, ErrFileNotFound
	}
	return f, nil
}

func (m *Manager) SweepExpired() int {
	m.mu.Lock()
	defer m.mu.Unlock()
	removed := 0
	for code, sess := range m.sessions {
		if m.isExpiredLocked(sess) {
			m.cleanupSessionLocked(code)
			removed++
		}
	}
	return removed
}

func (m *Manager) ActiveCount() int {
	m.mu.RLock()
	defer m.mu.RUnlock()
	return len(m.sessions)
}

func (m *Manager) isExpiredLocked(sess *Session) bool {
	return m.nowFn().After(sess.ExpiresAt)
}

func (m *Manager) cleanupSessionLocked(code string) {
	m.cleanupRelayFilesLocked(code)
	delete(m.sessions, code)
}

func (m *Manager) cleanupRelayFilesLocked(code string) {
	_ = os.RemoveAll(filepath.Join(m.relayDir, code))
}

func NormalizeCode(raw string) string {
	clean := strings.ToUpper(strings.TrimSpace(raw))
	clean = strings.TrimPrefix(clean, "DV-")
	clean = strings.ReplaceAll(clean, "-", "")
	clean = strings.ReplaceAll(clean, " ", "")
	if clean == "" {
		return ""
	}
	return "DV-" + clean
}

func generateCode() (string, error) {
	var sb strings.Builder
	sb.WriteString("DV-")
	max := big.NewInt(int64(len(codeAlphabet)))
	for range 6 {
		n, err := rand.Int(rand.Reader, max)
		if err != nil {
			return "", err
		}
		sb.WriteByte(codeAlphabet[n.Int64()])
	}
	return sb.String(), nil
}

func randomHex(nBytes int) (string, error) {
	b := make([]byte, nBytes)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	return hex.EncodeToString(b), nil
}

func constantTimeEq(a, b string) bool {
	if a == "" || b == "" || len(a) != len(b) {
		return false
	}
	return subtle.ConstantTimeCompare([]byte(a), []byte(b)) == 1
}

func sanitizeID(id string) string {
	var sb strings.Builder
	for _, ch := range id {
		if (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-' {
			sb.WriteRune(ch)
		}
	}
	if sb.Len() == 0 {
		return fmt.Sprintf("file_%d", time.Now().UnixNano())
	}
	return sb.String()
}

func cloneSession(s *Session) *Session {
	cp := *s
	if s.Request != nil {
		reqCopy := *s.Request
		reqCopy.Files = append([]FileManifest(nil), s.Request.Files...)
		cp.Request = &reqCopy
	}
	return &cp
}
