package auth

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"errors"
	"sync"
	"testing"
	"time"
)

func generateTestECKey(t *testing.T) (*ecdsa.PrivateKey, string) {
	t.Helper()
	priv, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatalf("generate ecdsa key: %v", err)
	}
	spki, err := x509.MarshalPKIXPublicKey(&priv.PublicKey)
	if err != nil {
		t.Fatalf("marshal spki: %v", err)
	}
	return priv, base64.StdEncoding.EncodeToString(spki)
}

func signNonceASN1(t *testing.T, priv *ecdsa.PrivateKey, nonceB64 string) string {
	t.Helper()
	nonce, err := base64.StdEncoding.DecodeString(nonceB64)
	if err != nil {
		t.Fatalf("decode nonce: %v", err)
	}
	digest := sha256.Sum256(nonce)
	sig, err := ecdsa.SignASN1(rand.Reader, priv, digest[:])
	if err != nil {
		t.Fatalf("sign asn1: %v", err)
	}
	return base64.StdEncoding.EncodeToString(sig)
}

func TestBiometricChallengeResponseSuccessAndTokenValidation(t *testing.T) {
	svc := NewBiometricService([]byte("0123456789abcdef0123456789abcdef"), 60*time.Second, 5*time.Minute)
	priv, spkiB64 := generateTestECKey(t)

	regResp, err := svc.RegisterDevice("pixel-9-pro", spkiB64)
	if err != nil {
		t.Fatalf("register device: %v", err)
	}
	if !regResp.Registered || regResp.Algorithm != "SHA256withECDSA-P256" {
		t.Fatalf("unexpected register response: %+v", regResp)
	}

	chResp, err := svc.IssueChallenge("pixel-9-pro")
	if err != nil {
		t.Fatalf("issue challenge: %v", err)
	}

	sigB64 := signNonceASN1(t, priv, chResp.NonceB64)
	verifyResp, err := svc.VerifyAssertion("pixel-9-pro", chResp.ChallengeID, sigB64)
	if err != nil {
		t.Fatalf("verify assertion: %v", err)
	}
	if !verifyResp.Verified || verifyResp.Token == "" || verifyResp.TokenType != "Bearer" {
		t.Fatalf("unexpected verify response: %+v", verifyResp)
	}

	claims, err := svc.VerifySessionToken(verifyResp.Token)
	if err != nil {
		t.Fatalf("verify session token: %v", err)
	}
	if claims.Subject != "pixel-9-pro" || claims.Method != "biometric_ecdsa_p256" {
		t.Fatalf("unexpected claims: %+v", claims)
	}
}

func TestBiometricRejectsReplayExpiryTamperAndWrongKey(t *testing.T) {
	now := time.Date(2026, 12, 16, 10, 0, 0, 0, time.UTC)
	svc := NewBiometricService(nil, 30*time.Second, 5*time.Minute)
	svc.nowFn = func() time.Time { return now }

	priv, spkiB64 := generateTestECKey(t)
	otherPriv, _ := generateTestECKey(t)

	if _, err := svc.RegisterDevice("device-alpha", spkiB64); err != nil {
		t.Fatalf("register: %v", err)
	}

	// Wrong signature fails and consumes challenge
	ch1, err := svc.IssueChallenge("device-alpha")
	if err != nil {
		t.Fatalf("issue ch1: %v", err)
	}
	badSig := signNonceASN1(t, otherPriv, ch1.NonceB64)
	if _, err := svc.VerifyAssertion("device-alpha", ch1.ChallengeID, badSig); !errors.Is(err, ErrSignatureInvalid) {
		t.Fatalf("expected ErrSignatureInvalid, got %v", err)
	}

	// Valid signature verified once, replay rejected on second attempt
	ch2, err := svc.IssueChallenge("device-alpha")
	if err != nil {
		t.Fatalf("issue ch2: %v", err)
	}
	goodSig := signNonceASN1(t, priv, ch2.NonceB64)
	if _, err := svc.VerifyAssertion("device-alpha", ch2.ChallengeID, goodSig); err != nil {
		t.Fatalf("first verify failed: %v", err)
	}
	if _, err := svc.VerifyAssertion("device-alpha", ch2.ChallengeID, goodSig); !errors.Is(err, ErrChallengeReplayed) {
		t.Fatalf("expected ErrChallengeReplayed, got %v", err)
	}

	// Expired challenge rejected
	ch3, err := svc.IssueChallenge("device-alpha")
	if err != nil {
		t.Fatalf("issue ch3: %v", err)
	}
	sig3 := signNonceASN1(t, priv, ch3.NonceB64)
	now = now.Add(31 * time.Second)
	if _, err := svc.VerifyAssertion("device-alpha", ch3.ChallengeID, sig3); !errors.Is(err, ErrChallengeExpired) {
		t.Fatalf("expected ErrChallengeExpired, got %v", err)
	}
}

func TestBiometricRejectsWeakOrMalformedInputs(t *testing.T) {
	svc := NewBiometricService(nil, time.Minute, time.Minute)

	if _, err := svc.RegisterDevice("bad id with spaces", "abc"); !errors.Is(err, ErrDeviceIDInvalid) {
		t.Fatalf("expected ErrDeviceIDInvalid, got %v", err)
	}

	rsaPriv, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatalf("generate rsa key: %v", err)
	}
	rsaSPKI, _ := x509.MarshalPKIXPublicKey(&rsaPriv.PublicKey)
	if _, err := svc.RegisterDevice("device-rsa", base64.StdEncoding.EncodeToString(rsaSPKI)); !errors.Is(err, ErrPublicKeyInvalid) {
		t.Fatalf("expected ErrPublicKeyInvalid for RSA key, got %v", err)
	}

	if _, err := svc.IssueChallenge("unregistered-device"); !errors.Is(err, ErrDeviceNotRegistered) {
		t.Fatalf("expected ErrDeviceNotRegistered, got %v", err)
	}
}

func TestBiometricConcurrentReplayProtection(t *testing.T) {
	svc := NewBiometricService(nil, time.Minute, time.Minute)
	priv, spkiB64 := generateTestECKey(t)
	_, _ = svc.RegisterDevice("concurrent-device", spkiB64)
	ch, _ := svc.IssueChallenge("concurrent-device")
	sig := signNonceASN1(t, priv, ch.NonceB64)

	const goroutines = 12
	var wg sync.WaitGroup
	wg.Add(goroutines)
	results := make(chan error, goroutines)

	for i := 0; i < goroutines; i++ {
		go func() {
			defer wg.Done()
			_, err := svc.VerifyAssertion("concurrent-device", ch.ChallengeID, sig)
			results <- err
		}()
	}
	wg.Wait()
	close(results)

	successCount := 0
	replayCount := 0
	for err := range results {
		switch {
		case err == nil:
			successCount++
		case errors.Is(err, ErrChallengeReplayed):
			replayCount++
		default:
			t.Fatalf("unexpected concurrent error: %v", err)
		}
	}
	if successCount != 1 || replayCount != goroutines-1 {
		t.Fatalf("expected 1 success and %d replays, got success=%d replay=%d", goroutines-1, successCount, replayCount)
	}
}
