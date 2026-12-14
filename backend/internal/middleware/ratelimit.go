package middleware

import (
	"net"
	"net/http"
	"sync"
	"time"
)

type bucket struct {
	count     int
	windowEnd time.Time
}

// RateLimiter restricts per-IP request rates to block brute-force guessing of 5-minute Connect IDs.
type RateLimiter struct {
	mu      sync.Mutex
	maxReq  int
	window  time.Duration
	buckets map[string]*bucket
}

func NewRateLimiter(maxPerMinute int) *RateLimiter {
	return &RateLimiter{
		maxReq:  maxPerMinute,
		window:  time.Minute,
		buckets: make(map[string]*bucket),
	}
}

func (rl *RateLimiter) Allow(ip string) bool {
	now := time.Now()
	rl.mu.Lock()
	defer rl.mu.Unlock()

	b, ok := rl.buckets[ip]
	if !ok || now.After(b.windowEnd) {
		rl.buckets[ip] = &bucket{count: 1, windowEnd: now.Add(rl.window)}
		return true
	}
	if b.count >= rl.maxReq {
		return false
	}
	b.count++
	return true
}

func (rl *RateLimiter) Wrap(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		ip := ExtractClientIP(r)
		if !rl.Allow(ip) {
			http.Error(w, `{"error":"Too many requests. Please slow down."}`, http.StatusTooManyRequests)
			return
		}
		next(w, r)
	}
}

func ExtractClientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		return r.RemoteAddr
	}
	return host
}
