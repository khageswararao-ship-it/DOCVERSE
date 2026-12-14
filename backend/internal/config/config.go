package config

import (
	"os"
	"strconv"
	"time"
)

type Config struct {
	Port              string
	RelayDir          string
	SessionTTL        time.Duration
	MaxUploadBytes    int64
	RateLimitPerMin   int
	PostgresDSN       string
	RedisAddr         string
	S3Endpoint        string
}

func Load() Config {
	ttlSec := getEnvInt("DOCVERSE_SESSION_TTL_SEC", 300) // strict 5 minutes
	maxMB := int64(getEnvInt("DOCVERSE_MAX_TRANSFER_MB", 250))
	rate := getEnvInt("DOCVERSE_RATE_LIMIT_PER_MIN", 30)

	relayDir := os.Getenv("DOCVERSE_RELAY_DIR")
	if relayDir == "" {
		relayDir = os.TempDir() + "/docverse_relay"
	}

	port := os.Getenv("DOCVERSE_PORT")
	if port == "" {
		port = os.Getenv("PORT")
	}
	if port == "" {
		port = "8080"
	}

	return Config{
		Port:            port,
		RelayDir:        relayDir,
		SessionTTL:      time.Duration(ttlSec) * time.Second,
		MaxUploadBytes:  maxMB * 1024 * 1024,
		RateLimitPerMin: rate,
		PostgresDSN:     os.Getenv("DOCVERSE_POSTGRES_DSN"),
		RedisAddr:       os.Getenv("DOCVERSE_REDIS_ADDR"),
		S3Endpoint:      os.Getenv("DOCVERSE_S3_ENDPOINT"),
	}
}

func getEnvInt(key string, fallback int) int {
	val := os.Getenv(key)
	if val == "" {
		return fallback
	}
	parsed, err := strconv.Atoi(val)
	if err != nil || parsed <= 0 {
		return fallback
	}
	return parsed
}
