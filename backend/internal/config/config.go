package config

import (
	"fmt"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"
)

// Config holds validated runtime configuration for the InstaFlow Go backend.
type Config struct {
	Addr                   string
	AllowedOrigins         []string
	MaxConcurrentDownloads int
	RateLimitRPM           int
	RequestTimeout         time.Duration
	DownloadTimeout        time.Duration
	MaxMediaSizeBytes      int64
	TempDir                string
	FFmpegBin              string
	FFprobeBin             string
	InstagramOEmbedToken   string
	TLSCertFile            string
	TLSKeyFile             string
	AuthTokenSecret        string
}

func Load() (*Config, error) {
	tempDir := getEnv("TEMP_DIR", filepath.Join(os.TempDir(), "instaflow-media"))
	absTemp, err := filepath.Abs(tempDir)
	if err != nil {
		return nil, fmt.Errorf("resolve temp dir: %w", err)
	}

	maxMB := getEnvInt("MAX_MEDIA_SIZE_MB", 250)
	if maxMB <= 0 || maxMB > 2048 {
		return nil, fmt.Errorf("MAX_MEDIA_SIZE_MB must be between 1 and 2048")
	}

	maxConcurrent := getEnvInt("MAX_CONCURRENT_DOWNLOADS", 4)
	if maxConcurrent <= 0 || maxConcurrent > 32 {
		return nil, fmt.Errorf("MAX_CONCURRENT_DOWNLOADS must be between 1 and 32")
	}

	rateLimit := getEnvInt("RATE_LIMIT_RPM", 60)
	if rateLimit <= 0 {
		return nil, fmt.Errorf("RATE_LIMIT_RPM must be positive")
	}

	reqTimeout := time.Duration(getEnvInt("REQUEST_TIMEOUT_SEC", 30)) * time.Second
	dlTimeout := time.Duration(getEnvInt("DOWNLOAD_TIMEOUT_SEC", 180)) * time.Second

	originsRaw := getEnv("ALLOWED_ORIGINS", "http://localhost:3000")
	var origins []string
	for _, o := range strings.Split(originsRaw, ",") {
		trimmed := strings.TrimSpace(o)
		if trimmed != "" {
			origins = append(origins, trimmed)
		}
	}

	return &Config{
		Addr:                   getEnv("GO_SERVER_ADDR", ":8080"),
		AllowedOrigins:         origins,
		MaxConcurrentDownloads: maxConcurrent,
		RateLimitRPM:           rateLimit,
		RequestTimeout:         reqTimeout,
		DownloadTimeout:        dlTimeout,
		MaxMediaSizeBytes:      int64(maxMB) * 1024 * 1024,
		TempDir:                absTemp,
		FFmpegBin:              getEnv("FFMPEG_BIN", "ffmpeg"),
		FFprobeBin:             getEnv("FFPROBE_BIN", "ffprobe"),
		InstagramOEmbedToken:   strings.TrimSpace(os.Getenv("INSTAGRAM_OEMBED_TOKEN")),
		TLSCertFile:            strings.TrimSpace(os.Getenv("TLS_CERT_FILE")),
		TLSKeyFile:             strings.TrimSpace(os.Getenv("TLS_KEY_FILE")),
		AuthTokenSecret:        strings.TrimSpace(os.Getenv("AUTH_TOKEN_SECRET")),
	}, nil
}

func getEnv(key, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		return v
	}
	return fallback
}

func getEnvInt(key string, fallback int) int {
	raw := strings.TrimSpace(os.Getenv(key))
	if raw == "" {
		return fallback
	}
	parsed, err := strconv.Atoi(raw)
	if err != nil {
		return fallback
	}
	return parsed
}
