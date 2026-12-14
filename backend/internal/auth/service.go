package auth

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"strings"
	"sync"
	"time"

	"docverse/backend/internal/middleware"
)

var (
	ErrInvalidCreds = errors.New("invalid email or password")
	ErrUserExists   = errors.New("account already exists")
	ErrUnauthorized = errors.New("invalid or revoked session")
)

type Device struct {
	ID         string    `json:"device_id"`
	Name       string    `json:"device_name"`
	Platform   string    `json:"platform"`
	Revoked    bool      `json:"revoked"`
	LastSeenAt time.Time `json:"last_seen_at"`
}

type User struct {
	ID           string
	Email        string
	SaltHex      string
	PasswordHash string
	Devices      map[string]*Device
}

type tokenEntry struct {
	UserID   string
	DeviceID string
}

type Service struct {
	mu     sync.RWMutex
	users  map[string]*User // keyed by lowercase email
	tokens map[string]tokenEntry
}

func NewService() *Service {
	return &Service{
		users:  make(map[string]*User),
		tokens: make(map[string]tokenEntry),
	}
}

func (s *Service) Register(email, password, deviceName, platform string) (string, string, error) {
	normEmail := strings.ToLower(strings.TrimSpace(email))
	if !strings.Contains(normEmail, "@") || len(password) < 6 {
		return "", "", errors.New("valid email and password (min 6 chars) required")
	}

	s.mu.Lock()
	defer s.mu.Unlock()
	if _, exists := s.users[normEmail]; exists {
		return "", "", ErrUserExists
	}

	saltHex := randomHex(16)
	hash := stretchPassword(password, saltHex)
	userID := "usr_" + randomHex(8)
	devID := "dev_" + randomHex(8)
	tok := randomHex(24)

	user := &User{
		ID:           userID,
		Email:        normEmail,
		SaltHex:      saltHex,
		PasswordHash: hash,
		Devices: map[string]*Device{
			devID: {ID: devID, Name: fallbackName(deviceName), Platform: fallbackPlatform(platform), LastSeenAt: time.Now()},
		},
	}
	s.users[normEmail] = user
	s.tokens[tok] = tokenEntry{UserID: userID, DeviceID: devID}
	return tok, devID, nil
}

func (s *Service) Login(email, password, deviceName, platform string) (string, string, error) {
	normEmail := strings.ToLower(strings.TrimSpace(email))
	s.mu.Lock()
	defer s.mu.Unlock()

	user, ok := s.users[normEmail]
	if !ok {
		return "", "", ErrInvalidCreds
	}
	expected := stretchPassword(password, user.SaltHex)
	if subtle.ConstantTimeCompare([]byte(expected), []byte(user.PasswordHash)) != 1 {
		return "", "", ErrInvalidCreds
	}

	devID := "dev_" + randomHex(8)
	tok := randomHex(24)
	user.Devices[devID] = &Device{
		ID:         devID,
		Name:       fallbackName(deviceName),
		Platform:   fallbackPlatform(platform),
		LastSeenAt: time.Now(),
	}
	s.tokens[tok] = tokenEntry{UserID: user.ID, DeviceID: devID}
	return tok, devID, nil
}

func (s *Service) Authenticate(token string) (string, string, error) {
	s.mu.RLock()
	defer s.mu.RUnlock()

	entry, ok := s.tokens[token]
	if !ok {
		return "", "", ErrUnauthorized
	}
	for _, u := range s.users {
		if u.ID == entry.UserID {
			if d, found := u.Devices[entry.DeviceID]; found && !d.Revoked {
				return u.ID, entry.DeviceID, nil
			}
			return "", "", ErrUnauthorized
		}
	}
	return "", "", ErrUnauthorized
}

func (s *Service) ListDevices(token string) ([]Device, error) {
	userID, _, err := s.Authenticate(token)
	if err != nil {
		return nil, err
	}
	s.mu.RLock()
	defer s.mu.RUnlock()
	for _, u := range s.users {
		if u.ID == userID {
			out := make([]Device, 0, len(u.Devices))
			for _, d := range u.Devices {
				out = append(out, *d)
			}
			return out, nil
		}
	}
	return nil, ErrUnauthorized
}

func (s *Service) EmailForUser(userID string) string {
	s.mu.RLock()
	defer s.mu.RUnlock()
	for _, u := range s.users {
		if u.ID == userID {
			return u.Email
		}
	}
	return ""
}

func (s *Service) RevokeDevice(token, targetDeviceID string) error {
	userID, _, err := s.Authenticate(token)
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	for _, u := range s.users {
		if u.ID == userID {
			d, ok := u.Devices[targetDeviceID]
			if !ok {
				return errors.New("device not found")
			}
			d.Revoked = true
			for tok, entry := range s.tokens {
				if entry.UserID == userID && entry.DeviceID == targetDeviceID {
					delete(s.tokens, tok)
				}
			}
			return nil
		}
	}
	return ErrUnauthorized
}

type Handler struct {
	svc *Service
}

func NewHandler(svc *Service) *Handler {
	return &Handler{svc: svc}
}

func (h *Handler) RegisterRoutes(mux *http.ServeMux) {
	h.RegisterRoutesWithLimiter(mux, nil)
}

func (h *Handler) RegisterRoutesWithLimiter(mux *http.ServeMux, limiter *middleware.RateLimiter) {
	wrap := func(fn http.HandlerFunc) http.HandlerFunc {
		if limiter == nil {
			return fn
		}
		return limiter.Wrap(fn)
	}
	mux.HandleFunc("POST /v1/auth/register", wrap(h.handleRegister))
	mux.HandleFunc("POST /v1/auth/login", wrap(h.handleLogin))
	mux.HandleFunc("GET /v1/devices", h.handleListDevices)
	mux.HandleFunc("POST /v1/devices/revoke", h.handleRevokeDevice)
}

func (h *Handler) handleRegister(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Email      string `json:"email"`
		Password   string `json:"password"`
		DeviceName string `json:"device_name"`
		Platform   string `json:"platform"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 8*1024)).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	tok, devID, err := h.svc.Register(body.Email, body.Password, body.DeviceName, body.Platform)
	if err != nil {
		code := http.StatusBadRequest
		if errors.Is(err, ErrUserExists) {
			code = http.StatusConflict
		}
		writeErr(w, code, err.Error())
		return
	}
	writeJSON(w, http.StatusCreated, map[string]string{"token": tok, "device_id": devID})
}

func (h *Handler) handleLogin(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Email      string `json:"email"`
		Password   string `json:"password"`
		DeviceName string `json:"device_name"`
		Platform   string `json:"platform"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 8*1024)).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	tok, devID, err := h.svc.Login(body.Email, body.Password, body.DeviceName, body.Platform)
	if err != nil {
		writeErr(w, http.StatusUnauthorized, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"token": tok, "device_id": devID})
}

func (h *Handler) handleListDevices(w http.ResponseWriter, r *http.Request) {
	tok := ExtractBearer(r)
	devs, err := h.svc.ListDevices(tok)
	if err != nil {
		writeErr(w, http.StatusUnauthorized, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"devices": devs})
}

func (h *Handler) handleRevokeDevice(w http.ResponseWriter, r *http.Request) {
	tok := ExtractBearer(r)
	var body struct {
		DeviceID string `json:"device_id"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 4*1024)).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	if err := h.svc.RevokeDevice(tok, body.DeviceID); err != nil {
		writeErr(w, http.StatusBadRequest, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"revoked": body.DeviceID})
}

func ExtractBearer(r *http.Request) string {
	h := strings.TrimSpace(r.Header.Get("Authorization"))
	if strings.HasPrefix(strings.ToLower(h), "bearer ") {
		return strings.TrimSpace(h[7:])
	}
	return ""
}

func stretchPassword(password, saltHex string) string {
	salt, _ := hex.DecodeString(saltHex)
	cur := []byte(password)
	for range 50000 {
		m := hmac.New(sha256.New, salt)
		m.Write(cur)
		cur = m.Sum(nil)
	}
	return hex.EncodeToString(cur)
}

func randomHex(n int) string {
	b := make([]byte, n)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func fallbackName(s string) string {
	if strings.TrimSpace(s) == "" {
		return "DOCVERSE Device"
	}
	return strings.TrimSpace(s)
}

func fallbackPlatform(s string) string {
	if strings.TrimSpace(s) == "" {
		return "android"
	}
	return strings.TrimSpace(s)
}

func writeErr(w http.ResponseWriter, status int, msg string) {
	writeJSON(w, status, map[string]string{"error": msg})
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}
