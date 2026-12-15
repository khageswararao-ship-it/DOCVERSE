package main

import (
	"context"
	"encoding/json"
	"log"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"docverse/backend/internal/auth"
	"docverse/backend/internal/config"
	"docverse/backend/internal/connect"
	"docverse/backend/internal/middleware"
	"docverse/backend/internal/schedule"
	syncpkg "docverse/backend/internal/sync"
	"docverse/backend/internal/workspace"
)

func main() {
	cfg := config.Load()

	mgr, err := connect.NewManager(cfg.RelayDir, cfg.SessionTTL, cfg.MaxUploadBytes)
	if err != nil {
		log.Fatalf("failed to initialize connect relay manager: %v", err)
	}

	limiter := middleware.NewRateLimiter(cfg.RateLimitPerMin)
	handler := connect.NewHandler(mgr, limiter)

	schedMgr, err := schedule.NewManager(cfg.RelayDir+"_schedule", cfg.MaxUploadBytes)
	if err != nil {
		log.Fatalf("failed to initialize schedule manager: %v", err)
	}
	schedHandler := schedule.NewHandler(schedMgr)

	authSvc := auth.NewService()
	authHandler := auth.NewHandler(authSvc)
	syncMgr, err := syncpkg.NewManager(cfg.RelayDir+"_sync", authSvc)
	if err != nil {
		log.Fatalf("failed to initialize sync manager: %v", err)
	}
	wsMgr := workspace.NewManager(authSvc)

	mux := http.NewServeMux()
	mux.HandleFunc("GET /", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(map[string]any{
			"service":   "DOCVERSE Live Relay, Auth, Sync & Workspace API",
			"status":    "online",
			"developer": "Ravada Khageswararao",
			"role":      "Full-Stack Developer",
			"endpoints": []string{"/healthz", "/health", "/v1/app/version", "/v1/connect/session", "/v1/auth/register", "/v1/sync/status", "/v1/schedule"},
		})
	})
	mux.HandleFunc("GET /v1/app/version", func(w http.ResponseWriter, _ *http.Request) {
		dlURL := os.Getenv("DOCVERSE_APK_URL")
		if dlURL == "" {
			dlURL = "https://github.com/khageswararao-ship-it/DOCVERSE/releases/download/v1.0.2/DOCVERSE_Release.apk"
		}
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(map[string]any{
			"version_code":  3,
			"version_name":  "1.0.2",
			"download_url":  dlURL,
			"release_notes": "In-app auto-installer, built-in Audio/Video & DOCX/XLSX/CSV viewer, Storage Cleaner, Group Broadcast Share, PDF Templates/Form Stamp, and Home Widget.",
		})
	})
	healthHandler := func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(map[string]any{
			"status":          "ok",
			"service":         "docverse-connect",
			"active_sessions": mgr.ActiveCount(),
		})
	}
	mux.HandleFunc("GET /healthz", healthHandler)
	mux.HandleFunc("GET /health", healthHandler)
	handler.Register(mux)
	schedHandler.Register(mux)
	authHandler.RegisterRoutesWithLimiter(mux, limiter)
	syncMgr.RegisterRoutes(mux)
	wsMgr.RegisterRoutes(mux)

	stopReaper := make(chan struct{})
	go func() {
		ticker := time.NewTicker(15 * time.Second)
		defer ticker.Stop()
		for {
			select {
			case <-ticker.C:
				if swept := mgr.SweepExpired(); swept > 0 {
					log.Printf("swept %d expired connect session(s)", swept)
				}
				if sweptSched := schedMgr.SweepExpired(); sweptSched > 0 {
					log.Printf("swept %d expired scheduled package(s)", sweptSched)
				}
			case <-stopReaper:
				return
			}
		}
	}()

	srv := &http.Server{
		Addr:              ":" + cfg.Port,
		Handler:           withCORS(mux),
		ReadHeaderTimeout: 10 * time.Second,
	}

	go func() {
		log.Printf("DOCVERSE Connect server listening on :%s (5-min session TTL)", cfg.Port)
		if err := srv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			log.Fatalf("server error: %v", err)
		}
	}()

	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	<-sigCh
	close(stopReaper)

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	_ = srv.Shutdown(ctx)
}

func withCORS(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Receiver-Secret, X-Sender-Secret")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusNoContent)
			return
		}
		next.ServeHTTP(w, r)
	})
}
