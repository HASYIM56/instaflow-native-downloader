package main

import (
	"context"
	"crypto/tls"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/instaflow/backend/internal/auth"
	"github.com/instaflow/backend/internal/config"
	"github.com/instaflow/backend/internal/handler"
	"github.com/instaflow/backend/internal/media"
	"github.com/instaflow/backend/internal/middleware"
	"github.com/instaflow/backend/internal/service"
	"github.com/instaflow/backend/internal/store"
)

func main() {
	logger := slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{Level: slog.LevelInfo}))

	cfg, err := config.Load()
	if err != nil {
		logger.Error("failed to load configuration", "error", err)
		os.Exit(1)
	}

	processor, err := media.NewProcessor(cfg.TempDir, cfg.FFmpegBin, cfg.FFprobeBin)
	if err != nil {
		logger.Error("failed to initialize media processor", "error", err)
		os.Exit(1)
	}

	jobStore := store.NewJobStore(200)
	resolver := service.NewInstagramResolver(cfg.InstagramOEmbedToken, cfg.RequestTimeout)
	manager := service.NewDownloadManager(
		jobStore,
		resolver,
		processor,
		cfg.MaxConcurrentDownloads,
		cfg.DownloadTimeout,
		cfg.MaxMediaSizeBytes,
		logger,
	)

	api := handler.NewAPIHandler(
		jobStore,
		resolver,
		manager,
		processor,
		cfg.MaxConcurrentDownloads,
		cfg.InstagramOEmbedToken != "",
	)
	api.SetBiometricService(
		auth.NewBiometricService([]byte(cfg.AuthTokenSecret), auth.DefaultChallengeTTL, auth.DefaultTokenTTL),
	)

	mux := http.NewServeMux()
	api.RegisterRoutes(mux)

	rl := middleware.NewRateLimiter(cfg.RateLimitRPM)
	wrapped := middleware.Chain(mux, logger, rl, cfg.AllowedOrigins)

	srv := &http.Server{
		Addr:              cfg.Addr,
		Handler:           wrapped,
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       cfg.RequestTimeout,
		WriteTimeout:      cfg.DownloadTimeout,
		IdleTimeout:       60 * time.Second,
		TLSConfig: &tls.Config{
			MinVersion: tls.VersionTLS12,
		},
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	go func() {
		logger.Info("starting instaflow go backend", "addr", cfg.Addr, "ffmpegReady", processor.IsAvailable())
		var listenErr error
		if cfg.TLSCertFile != "" && cfg.TLSKeyFile != "" {
			listenErr = srv.ListenAndServeTLS(cfg.TLSCertFile, cfg.TLSKeyFile)
		} else {
			listenErr = srv.ListenAndServe()
		}
		if listenErr != nil && !errors.Is(listenErr, http.ErrServerClosed) {
			logger.Error("server exited with error", "error", listenErr)
			os.Exit(1)
		}
	}()

	<-ctx.Done()
	logger.Info("shutting down instaflow go backend")

	shutdownCtx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	if err := srv.Shutdown(shutdownCtx); err != nil {
		logger.Error("graceful shutdown failed", "error", err)
	}
	manager.ClearHistory()
}
