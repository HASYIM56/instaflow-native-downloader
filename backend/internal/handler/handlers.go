package handler

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"

	"github.com/instaflow/backend/internal/auth"
	"github.com/instaflow/backend/internal/domain"
	"github.com/instaflow/backend/internal/media"
	"github.com/instaflow/backend/internal/service"
	"github.com/instaflow/backend/internal/store"
	"github.com/instaflow/backend/internal/validator"
)

type APIHandler struct {
	store     *store.JobStore
	resolver  service.MediaResolver
	manager   *service.DownloadManager
	processor *media.Processor
	biometric *auth.BiometricService
	maxJobs   int
	hasOEmbed bool
}

func NewAPIHandler(
	st *store.JobStore,
	resolver service.MediaResolver,
	manager *service.DownloadManager,
	processor *media.Processor,
	maxJobs int,
	hasOEmbed bool,
) *APIHandler {
	return &APIHandler{
		store:     st,
		resolver:  resolver,
		manager:   manager,
		processor: processor,
		biometric: auth.NewBiometricService(nil, auth.DefaultChallengeTTL, auth.DefaultTokenTTL),
		maxJobs:   maxJobs,
		hasOEmbed: hasOEmbed,
	}
}

func (h *APIHandler) SetBiometricService(svc *auth.BiometricService) {
	if svc != nil {
		h.biometric = svc
	}
}

func (h *APIHandler) RegisterRoutes(mux *http.ServeMux) {
	mux.HandleFunc("GET /api/v1/health", h.handleHealth)
	mux.HandleFunc("POST /api/v1/media/inspect", h.handleInspect)
	mux.HandleFunc("POST /api/v1/downloads", h.handleStartDownload)
	mux.HandleFunc("GET /api/v1/downloads/{id}", h.handleGetDownload)
	mux.HandleFunc("POST /api/v1/downloads/{id}/cancel", h.handleCancelDownload)
	mux.HandleFunc("POST /api/v1/downloads/{id}/retry", h.handleRetryDownload)
	mux.HandleFunc("GET /api/v1/downloads/{id}/file", h.handleServeFile)
	mux.HandleFunc("GET /api/v1/history", h.handleListHistory)
	mux.HandleFunc("DELETE /api/v1/history", h.handleClearHistory)
	mux.HandleFunc("DELETE /api/v1/history/{id}", h.handleDeleteHistoryItem)
	mux.HandleFunc("POST /api/v1/auth/biometric/register", h.handleBiometricRegister)
	mux.HandleFunc("POST /api/v1/auth/biometric/challenge", h.handleBiometricChallenge)
	mux.HandleFunc("POST /api/v1/auth/biometric/verify", h.handleBiometricVerify)
}

func (h *APIHandler) handleHealth(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, domain.HealthResponse{
		Status:       "ok",
		Service:      "instaflow-go-backend",
		FFmpegReady:  h.processor != nil && h.processor.IsAvailable(),
		OEmbedActive: h.hasOEmbed,
		ActiveJobs:   h.store.ActiveCount(),
		MaxJobs:      h.maxJobs,
	})
}

func (h *APIHandler) handleInspect(w http.ResponseWriter, r *http.Request) {
	var req domain.InspectRequest
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, r, http.StatusBadRequest, domain.ErrInvalidURL, "Invalid JSON request body", false)
		return
	}

	parsed, err := validator.ParseAndValidateInstagramURL(req.URL)
	if err != nil {
		writeError(w, r, http.StatusBadRequest, domain.ErrInvalidURL, err.Error(), false)
		return
	}

	meta, err := h.resolver.Inspect(r.Context(), parsed)
	if err != nil {
		mapServiceError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, meta)
}

func (h *APIHandler) handleStartDownload(w http.ResponseWriter, r *http.Request) {
	var req domain.DownloadRequest
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, r, http.StatusBadRequest, domain.ErrInvalidURL, "Invalid JSON request body", false)
		return
	}

	job, err := h.manager.StartDownload(r.Context(), req.URL, req.FormatID)
	if err != nil {
		mapServiceError(w, r, err)
		return
	}
	writeJSON(w, http.StatusAccepted, job)
}

func (h *APIHandler) handleGetDownload(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimSpace(r.PathValue("id"))
	job, err := h.manager.GetJob(id)
	if err != nil {
		mapServiceError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, job)
}

func (h *APIHandler) handleCancelDownload(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimSpace(r.PathValue("id"))
	job, err := h.manager.CancelDownload(id)
	if err != nil {
		mapServiceError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, job)
}

func (h *APIHandler) handleRetryDownload(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimSpace(r.PathValue("id"))
	job, err := h.manager.RetryDownload(id)
	if err != nil {
		mapServiceError(w, r, err)
		return
	}
	writeJSON(w, http.StatusAccepted, job)
}

func (h *APIHandler) handleServeFile(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimSpace(r.PathValue("id"))
	job, err := h.manager.GetJob(id)
	if err != nil {
		mapServiceError(w, r, err)
		return
	}
	if job.Status != domain.JobStatusCompleted || job.FilePath == "" {
		writeError(w, r, http.StatusConflict, domain.ErrMediaUnavailable, "Media file is not ready yet", true)
		return
	}

	// Verify file path remains strictly confined inside processor tempDir
	safePath, err := h.processor.SafeTempPath(filepath.Base(job.FilePath))
	if err != nil || safePath != job.FilePath {
		writeError(w, r, http.StatusForbidden, domain.ErrAccessDenied, "Invalid file path", false)
		return
	}

	f, err := os.Open(safePath)
	if err != nil {
		writeError(w, r, http.StatusNotFound, domain.ErrMediaUnavailable, "Media file no longer exists on disk", false)
		return
	}
	defer f.Close()

	contentType := "video/mp4"
	if job.Container == "m4a" {
		contentType = "audio/mp4"
	}
	w.Header().Set("Content-Type", contentType)
	w.Header().Set("Content-Disposition", `attachment; filename="`+filepath.Base(job.FileName)+`"`)
	w.Header().Set("Cache-Control", "no-store")
	_, _ = io.Copy(w, f)
}

func (h *APIHandler) handleListHistory(w http.ResponseWriter, r *http.Request) {
	items := h.manager.ListHistory()
	writeJSON(w, http.StatusOK, map[string]any{
		"items": items,
		"total": len(items),
	})
}

func (h *APIHandler) handleClearHistory(w http.ResponseWriter, r *http.Request) {
	h.manager.ClearHistory()
	writeJSON(w, http.StatusOK, map[string]any{"cleared": true})
}

func (h *APIHandler) handleDeleteHistoryItem(w http.ResponseWriter, r *http.Request) {
	id := strings.TrimSpace(r.PathValue("id"))
	if err := h.manager.DeleteHistoryItem(id); err != nil {
		mapServiceError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"deleted": id})
}

func (h *APIHandler) handleBiometricRegister(w http.ResponseWriter, r *http.Request) {
	var req domain.BiometricRegisterRequest
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, r, http.StatusBadRequest, domain.ErrBadRequest, "Invalid JSON request body", false)
		return
	}
	resp, err := h.biometric.RegisterDevice(req.DeviceID, req.PublicKeySpkiB64)
	if err != nil {
		mapBiometricError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, resp)
}

func (h *APIHandler) handleBiometricChallenge(w http.ResponseWriter, r *http.Request) {
	var req domain.BiometricChallengeRequest
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, r, http.StatusBadRequest, domain.ErrBadRequest, "Invalid JSON request body", false)
		return
	}
	resp, err := h.biometric.IssueChallenge(req.DeviceID)
	if err != nil {
		mapBiometricError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, resp)
}

func (h *APIHandler) handleBiometricVerify(w http.ResponseWriter, r *http.Request) {
	var req domain.BiometricVerifyRequest
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, r, http.StatusBadRequest, domain.ErrBadRequest, "Invalid JSON request body", false)
		return
	}
	resp, err := h.biometric.VerifyAssertion(req.DeviceID, req.ChallengeID, req.SignatureB64)
	if err != nil {
		mapBiometricError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, resp)
}

func mapBiometricError(w http.ResponseWriter, r *http.Request, err error) {
	switch {
	case errors.Is(err, auth.ErrDeviceIDInvalid),
		errors.Is(err, auth.ErrPublicKeyInvalid):
		writeError(w, r, http.StatusBadRequest, domain.ErrBadRequest, err.Error(), false)
	case errors.Is(err, auth.ErrDeviceNotRegistered),
		errors.Is(err, auth.ErrChallengeNotFound):
		writeError(w, r, http.StatusNotFound, domain.ErrBiometricChallenge, err.Error(), false)
	case errors.Is(err, auth.ErrChallengeExpired),
		errors.Is(err, auth.ErrChallengeReplayed):
		writeError(w, r, http.StatusConflict, domain.ErrBiometricChallenge, err.Error(), true)
	case errors.Is(err, auth.ErrChallengeDeviceMismatch),
		errors.Is(err, auth.ErrSignatureInvalid):
		writeError(w, r, http.StatusUnauthorized, domain.ErrBiometricUnauth, err.Error(), false)
	default:
		writeError(w, r, http.StatusInternalServerError, domain.ErrInternal, "Unexpected biometric verification error", true)
	}
}

func mapServiceError(w http.ResponseWriter, r *http.Request, err error) {
	switch {
	case errors.Is(err, validator.ErrEmptyURL),
		errors.Is(err, validator.ErrInvalidScheme),
		errors.Is(err, validator.ErrDisallowedHost),
		errors.Is(err, validator.ErrCredentialsInURL),
		errors.Is(err, validator.ErrInvalidPostPath),
		errors.Is(err, validator.ErrPrivateNetwork),
		strings.Contains(err.Error(), "unsupported formatId"):
		writeError(w, r, http.StatusBadRequest, domain.ErrInvalidURL, err.Error(), false)
	case errors.Is(err, service.ErrPrivateOrDenied):
		writeError(w, r, http.StatusForbidden, domain.ErrAccessDenied, err.Error(), false)
	case errors.Is(err, service.ErrUnavailable):
		writeError(w, r, http.StatusNotFound, domain.ErrMediaUnavailable, err.Error(), false)
	case errors.Is(err, service.ErrUpstreamLimited):
		writeError(w, r, http.StatusTooManyRequests, domain.ErrRateLimited, err.Error(), true)
	case errors.Is(err, service.ErrConcurrencyFull):
		writeError(w, r, http.StatusServiceUnavailable, domain.ErrConcurrencyLimit, err.Error(), true)
	case errors.Is(err, service.ErrJobNotFound):
		writeError(w, r, http.StatusNotFound, domain.ErrNotFound, err.Error(), false)
	case errors.Is(err, service.ErrJobNotRetryable):
		writeError(w, r, http.StatusConflict, domain.ErrUnsupportedContent, err.Error(), false)
	case errors.Is(err, context.DeadlineExceeded):
		writeError(w, r, http.StatusGatewayTimeout, domain.ErrTimeout, "Upstream request timed out", true)
	case errors.Is(err, context.Canceled):
		writeError(w, r, 499, domain.ErrCancelled, "Request cancelled", true)
	default:
		writeError(w, r, http.StatusInternalServerError, domain.ErrInternal, "Unexpected server error", true)
	}
}

func decodeJSON(r *http.Request, dst any) error {
	defer r.Body.Close()
	dec := json.NewDecoder(io.LimitReader(r.Body, 64*1024))
	dec.DisallowUnknownFields()
	return dec.Decode(dst)
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

func writeError(w http.ResponseWriter, r *http.Request, status int, code domain.ErrorCode, msg string, retryable bool) {
	reqID := r.Header.Get("X-Request-Id")
	if reqID == "" {
		reqID = w.Header().Get("X-Request-Id")
	}
	writeJSON(w, status, domain.ErrorResponse{
		Code:      code,
		Message:   msg,
		RequestID: reqID,
		Retryable: retryable,
	})
}
