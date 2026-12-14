package schedule

import (
	"crypto/rand"
	"encoding/hex"
	"errors"
	"io"
	"os"
	"path/filepath"
	"sync"
	"time"
)

var (
	ErrNotFound    = errors.New("scheduled package not found or expired")
	ErrTooEarly    = errors.New("scheduled delivery is still time-locked")
	ErrUnauthorized = errors.New("invalid pickup secret")
	ErrTooLarge    = errors.New("scheduled package exceeds limit")
)

const (
	StatusQueued    = "queued"
	StatusUploaded  = "uploaded"
	StatusDelivered = "delivered"
	StatusExpired   = "expired"
)

type Job struct {
	ID           string    `json:"id"`
	PickupCode   string    `json:"pickup_code"`
	PickupSecret string    `json:"-"`
	SenderName   string    `json:"sender_device_name"`
	Filename     string    `json:"filename"`
	SizeBytes    int64     `json:"size_bytes"`
	DeliverAfter time.Time `json:"deliver_after"`
	ExpiresAt    time.Time `json:"expires_at"`
	Status       string    `json:"status"`
	CreatedAt    time.Time `json:"created_at"`
}

type Manager struct {
	mu       sync.RWMutex
	jobs     map[string]*Job
	storeDir string
	maxBytes int64
	nowFn    func() time.Time
}

func NewManager(storeDir string, maxBytes int64) (*Manager, error) {
	if err := os.MkdirAll(storeDir, 0o700); err != nil {
		return nil, err
	}
	return &Manager{
		jobs:     make(map[string]*Job),
		storeDir: storeDir,
		maxBytes: maxBytes,
		nowFn:    time.Now,
	}, nil
}

func (m *Manager) SetNowFunc(fn func() time.Time) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.nowFn = fn
}

func (m *Manager) Create(senderName, filename string, deliverAfter, expiresAt time.Time) (*Job, error) {
	m.mu.Lock()
	defer m.mu.Unlock()

	now := m.nowFn()
	if expiresAt.Before(deliverAfter) {
		expiresAt = deliverAfter.Add(24 * time.Hour)
	}
	id, err := randHex(12)
	if err != nil {
		return nil, err
	}
	pickup, err := randHex(4)
	if err != nil {
		return nil, err
	}
	secret, err := randHex(16)
	if err != nil {
		return nil, err
	}

	job := &Job{
		ID:           id,
		PickupCode:   "DVS-" + pickup,
		PickupSecret: secret,
		SenderName:   senderName,
		Filename:     filename,
		DeliverAfter: deliverAfter,
		ExpiresAt:    expiresAt,
		Status:       StatusQueued,
		CreatedAt:    now,
	}
	m.jobs[id] = job
	cp := *job
	return &cp, nil
}

func (m *Manager) UploadEncrypted(id, secret string, body io.Reader) (*Job, error) {
	m.mu.Lock()
	job, ok := m.jobs[id]
	if !ok || m.nowFn().After(job.ExpiresAt) {
		m.mu.Unlock()
		return nil, ErrNotFound
	}
	if job.PickupSecret != secret {
		m.mu.Unlock()
		return nil, ErrUnauthorized
	}
	m.mu.Unlock()

	path := filepath.Join(m.storeDir, id+".dvlock")
	f, err := os.OpenFile(path, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		return nil, err
	}
	defer f.Close()

	n, err := io.Copy(f, io.LimitReader(body, m.maxBytes+1024))
	if err != nil {
		_ = os.Remove(path)
		return nil, err
	}
	if n > m.maxBytes {
		_ = os.Remove(path)
		return nil, ErrTooLarge
	}

	m.mu.Lock()
	defer m.mu.Unlock()
	if j, exists := m.jobs[id]; exists {
		j.SizeBytes = n
		j.Status = StatusUploaded
		cp := *j
		return &cp, nil
	}
	return nil, ErrNotFound
}

func (m *Manager) Status(id string) (*Job, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	job, ok := m.jobs[id]
	if !ok {
		return nil, ErrNotFound
	}
	if m.nowFn().After(job.ExpiresAt) {
		m.deleteJobLocked(id)
		return nil, ErrNotFound
	}
	cp := *job
	return &cp, nil
}

func (m *Manager) OpenForDelivery(id string) (*os.File, *Job, error) {
	m.mu.Lock()
	job, ok := m.jobs[id]
	if !ok || m.nowFn().After(job.ExpiresAt) {
		if ok {
			m.deleteJobLocked(id)
		}
		m.mu.Unlock()
		return nil, nil, ErrNotFound
	}
	if m.nowFn().Before(job.DeliverAfter) {
		m.mu.Unlock()
		return nil, nil, ErrTooEarly
	}
	if job.Status != StatusUploaded {
		m.mu.Unlock()
		return nil, nil, ErrNotFound
	}
	cp := *job
	m.mu.Unlock()

	f, err := os.Open(filepath.Join(m.storeDir, id+".dvlock"))
	if err != nil {
		return nil, nil, ErrNotFound
	}
	return f, &cp, nil
}

func (m *Manager) MarkDeliveredAndWipe(id string) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if j, ok := m.jobs[id]; ok {
		j.Status = StatusDelivered
	}
	_ = os.Remove(filepath.Join(m.storeDir, id+".dvlock"))
}

func (m *Manager) SweepExpired() int {
	m.mu.Lock()
	defer m.mu.Unlock()
	now := m.nowFn()
	count := 0
	for id, j := range m.jobs {
		if now.After(j.ExpiresAt) {
			m.deleteJobLocked(id)
			count++
		}
	}
	return count
}

func (m *Manager) deleteJobLocked(id string) {
	_ = os.Remove(filepath.Join(m.storeDir, id+".dvlock"))
	delete(m.jobs, id)
}

func randHex(n int) (string, error) {
	b := make([]byte, n)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	return hex.EncodeToString(b), nil
}
