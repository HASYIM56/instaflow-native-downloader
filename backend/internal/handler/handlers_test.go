package handler

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/instaflow/backend/internal/domain"
	"github.com/instaflow/backend/internal/media"
	"github.com/instaflow/backend/internal/middleware"
	"github.com/instaflow/backend/internal/service"
	"github.com/instaflow/backend/internal/store"
)

func setupTestServer(t *testing.T, rpm, maxConcurrent int) http.Handler {
	t.Helper()
	tempDir := t.TempDir()
	proc, err := media.NewProcessor(tempDir, "nonexistent-ffmpeg", "nonexistent-ffprobe")
	if err != nil {
		t.Fatalf("processor init: %v", err)
	}
	st := store.NewJobStore(50)
	res := service.NewInstagramResolver("", 5*time.Second)
	logger := slog.New(slog.NewTextHandler(io.Discard, nil))
	mgr := service.NewDownloadManager(st, res, proc, maxConcurrent, 5*time.Second, 50*1024*1024, logger)
	h := NewAPIHandler(st, res, mgr, proc, maxConcurrent, false)

	mux := http.NewServeMux()
	h.RegisterRoutes(mux)
	return middleware.Chain(mux, logger, middleware.NewRateLimiter(rpm), []string{"http://localhost:3000"})
}

func TestInspectScenarios(t *testing.T) {
	srv := setupTestServer(t, 100, 4)

	cases := []struct {
		name     string
		url      string
		wantCode int
		wantErr  domain.ErrorCode
	}{
		{"valid reel", "https://www.instagram.com/reel/DemoReel01/", http.StatusOK, ""},
		{"invalid domain", "https://youtube.com/watch?v=123", http.StatusBadRequest, domain.ErrInvalidURL},
		{"access denied", "https://www.instagram.com/reel/PrivateItem01/", http.StatusForbidden, domain.ErrAccessDenied},
		{"unavailable", "https://www.instagram.com/reel/MissingDeleted01/", http.StatusNotFound, domain.ErrMediaUnavailable},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			body, _ := json.Marshal(domain.InspectRequest{URL: tc.url})
			req := httptest.NewRequest(http.MethodPost, "/api/v1/media/inspect", bytes.NewReader(body))
			rec := httptest.NewRecorder()
			srv.ServeHTTP(rec, req)

			if rec.Code != tc.wantCode {
				t.Fatalf("status got %d want %d body=%s", rec.Code, tc.wantCode, rec.Body.String())
			}
			if tc.wantErr != "" {
				var errResp domain.ErrorResponse
				_ = json.Unmarshal(rec.Body.Bytes(), &errResp)
				if errResp.Code != tc.wantErr {
					t.Fatalf("err code got %s want %s", errResp.Code, tc.wantErr)
				}
			}
		})
	}
}

func TestDownloadCancelRetryAndHistoryFlow(t *testing.T) {
	srv := setupTestServer(t, 100, 2)

	body, _ := json.Marshal(domain.DownloadRequest{
		URL:      "https://www.instagram.com/reel/FlowTest99/",
		FormatID: "hd_1080p",
	})
	req := httptest.NewRequest(http.MethodPost, "/api/v1/downloads", bytes.NewReader(body))
	rec := httptest.NewRecorder()
	srv.ServeHTTP(rec, req)
	if rec.Code != http.StatusAccepted {
		t.Fatalf("start download status=%d body=%s", rec.Code, rec.Body.String())
	}

	var job domain.DownloadJob
	if err := json.Unmarshal(rec.Body.Bytes(), &job); err != nil {
		t.Fatal(err)
	}

	// Cancel immediately
	cancelReq := httptest.NewRequest(http.MethodPost, "/api/v1/downloads/"+job.ID+"/cancel", nil)
	cancelRec := httptest.NewRecorder()
	srv.ServeHTTP(cancelRec, cancelReq)
	if cancelRec.Code != http.StatusOK {
		t.Fatalf("cancel status=%d", cancelRec.Code)
	}
	_ = json.Unmarshal(cancelRec.Body.Bytes(), &job)
	if job.Status != domain.JobStatusCancelled {
		t.Fatalf("expected CANCELLED, got %s", job.Status)
	}

	// Retry cancelled job
	retryReq := httptest.NewRequest(http.MethodPost, "/api/v1/downloads/"+job.ID+"/retry", nil)
	retryRec := httptest.NewRecorder()
	srv.ServeHTTP(retryRec, retryReq)
	if retryRec.Code != http.StatusAccepted {
		t.Fatalf("retry status=%d body=%s", retryRec.Code, retryRec.Body.String())
	}

	// Poll until completed
	deadline := time.Now().Add(2 * time.Second)
	for time.Now().Before(deadline) {
		getReq := httptest.NewRequest(http.MethodGet, "/api/v1/downloads/"+job.ID, nil)
		getRec := httptest.NewRecorder()
		srv.ServeHTTP(getRec, getReq)
		_ = json.Unmarshal(getRec.Body.Bytes(), &job)
		if job.Status == domain.JobStatusCompleted {
			break
		}
		time.Sleep(50 * time.Millisecond)
	}
	if job.Status != domain.JobStatusCompleted || job.Attempt != 2 {
		t.Fatalf("expected COMPLETED on attempt 2, got status=%s attempt=%d", job.Status, job.Attempt)
	}

	// Serve file
	fileReq := httptest.NewRequest(http.MethodGet, "/api/v1/downloads/"+job.ID+"/file", nil)
	fileRec := httptest.NewRecorder()
	srv.ServeHTTP(fileRec, fileReq)
	if fileRec.Code != http.StatusOK || fileRec.Body.Len() == 0 {
		t.Fatalf("file download failed status=%d len=%d", fileRec.Code, fileRec.Body.Len())
	}
}

func TestRateLimitEnforced(t *testing.T) {
	srv := setupTestServer(t, 2, 2)
	for i := 0; i < 2; i++ {
		req := httptest.NewRequest(http.MethodGet, "/api/v1/health", nil)
		rec := httptest.NewRecorder()
		srv.ServeHTTP(rec, req)
		if rec.Code != http.StatusOK {
			t.Fatalf("expected 200 on request %d, got %d", i, rec.Code)
		}
	}
	req := httptest.NewRequest(http.MethodGet, "/api/v1/health", nil)
	rec := httptest.NewRecorder()
	srv.ServeHTTP(rec, req)
	if rec.Code != http.StatusTooManyRequests {
		t.Fatalf("expected 429 rate limited, got %d", rec.Code)
	}
}

func TestTimeoutErrorMapping(t *testing.T) {
	req := httptest.NewRequest(http.MethodPost, "/api/v1/media/inspect", nil)
	rec := httptest.NewRecorder()
	mapServiceError(rec, req, context.DeadlineExceeded)
	if rec.Code != http.StatusGatewayTimeout {
		t.Fatalf("expected 504 on deadline exceeded, got %d", rec.Code)
	}
}

func TestBiometricChallengeResponseHTTPFlow(t *testing.T) {
	srv := setupTestServer(t, 100, 2)

	priv, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatalf("generate ecdsa key: %v", err)
	}
	spki, err := x509.MarshalPKIXPublicKey(&priv.PublicKey)
	if err != nil {
		t.Fatalf("marshal spki: %v", err)
	}

	regBody, _ := json.Marshal(domain.BiometricRegisterRequest{
		DeviceID:         "android-test-01",
		PublicKeySpkiB64: base64.StdEncoding.EncodeToString(spki),
	})
	regReq := httptest.NewRequest(http.MethodPost, "/api/v1/auth/biometric/register", bytes.NewReader(regBody))
	regRec := httptest.NewRecorder()
	srv.ServeHTTP(regRec, regReq)
	if regRec.Code != http.StatusOK {
		t.Fatalf("register status=%d body=%s", regRec.Code, regRec.Body.String())
	}

	chBody, _ := json.Marshal(domain.BiometricChallengeRequest{DeviceID: "android-test-01"})
	chReq := httptest.NewRequest(http.MethodPost, "/api/v1/auth/biometric/challenge", bytes.NewReader(chBody))
	chRec := httptest.NewRecorder()
	srv.ServeHTTP(chRec, chReq)
	if chRec.Code != http.StatusOK {
		t.Fatalf("challenge status=%d body=%s", chRec.Code, chRec.Body.String())
	}
	var chResp domain.BiometricChallengeResponse
	if err := json.Unmarshal(chRec.Body.Bytes(), &chResp); err != nil {
		t.Fatalf("decode challenge: %v", err)
	}

	nonce, err := base64.StdEncoding.DecodeString(chResp.NonceB64)
	if err != nil {
		t.Fatalf("decode nonce: %v", err)
	}
	digest := sha256.Sum256(nonce)
	sig, err := ecdsa.SignASN1(rand.Reader, priv, digest[:])
	if err != nil {
		t.Fatalf("sign nonce: %v", err)
	}

	verBody, _ := json.Marshal(domain.BiometricVerifyRequest{
		DeviceID:     "android-test-01",
		ChallengeID:  chResp.ChallengeID,
		SignatureB64: base64.StdEncoding.EncodeToString(sig),
	})
	verReq := httptest.NewRequest(http.MethodPost, "/api/v1/auth/biometric/verify", bytes.NewReader(verBody))
	verRec := httptest.NewRecorder()
	srv.ServeHTTP(verRec, verReq)
	if verRec.Code != http.StatusOK {
		t.Fatalf("verify status=%d body=%s", verRec.Code, verRec.Body.String())
	}
	var verResp domain.BiometricVerifyResponse
	if err := json.Unmarshal(verRec.Body.Bytes(), &verResp); err != nil || !verResp.Verified || verResp.Token == "" {
		t.Fatalf("unexpected verify response: %+v err=%v", verResp, err)
	}

	// Replay attempt must fail with 409 Conflict
	replayReq := httptest.NewRequest(http.MethodPost, "/api/v1/auth/biometric/verify", bytes.NewReader(verBody))
	replayRec := httptest.NewRecorder()
	srv.ServeHTTP(replayRec, replayReq)
	if replayRec.Code != http.StatusConflict {
		t.Fatalf("expected 409 on replay, got %d body=%s", replayRec.Code, replayRec.Body.String())
	}
}
