package auth

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"regexp"
	"strings"
	"sync"
	"time"

	"github.com/instaflow/backend/internal/domain"
)

var (
	ErrDeviceIDInvalid         = errors.New("invalid deviceId format")
	ErrDeviceNotRegistered     = errors.New("device public key is not registered")
	ErrPublicKeyInvalid        = errors.New("invalid ECDSA P-256 SPKI public key")
	ErrChallengeNotFound       = errors.New("biometric challenge not found")
	ErrChallengeExpired        = errors.New("biometric challenge expired")
	ErrChallengeReplayed       = errors.New("biometric challenge already consumed")
	ErrChallengeDeviceMismatch = errors.New("biometric challenge does not belong to device")
	ErrSignatureInvalid        = errors.New("biometric cryptographic signature verification failed")
	ErrTokenInvalid            = errors.New("invalid or expired session token")
)

var safeDeviceIDPattern = regexp.MustCompile(`^[a-zA-Z0-9._:-]{3,128}$`)

const (
	DefaultChallengeTTL = 60 * time.Second
	DefaultTokenTTL     = 15 * time.Minute
	maxStoredChallenges = 4096
)

type challengeRecord struct {
	id        string
	deviceID  string
	nonce     []byte
	expiresAt time.Time
	used      bool
}

type SessionClaims struct {
	Subject string `json:"sub"`
	TokenID string `json:"jti"`
	Method  string `json:"method"`
	Issued  int64  `json:"iat"`
	Expires int64  `json:"exp"`
}

// BiometricService provides challenge-response ECDSA P-256 verification and
// single-use nonce tracking for hardware-backed Android BiometricPrompt keys.
// Raw biometric data is never stored or processed on the server.
type BiometricService struct {
	mu           sync.RWMutex
	keys         map[string]*ecdsa.PublicKey
	challenges   map[string]*challengeRecord
	hmacSecret   []byte
	challengeTTL time.Duration
	tokenTTL     time.Duration
	nowFn        func() time.Time
}

func NewBiometricService(hmacSecret []byte, challengeTTL, tokenTTL time.Duration) *BiometricService {
	secretCopy := make([]byte, len(hmacSecret))
	copy(secretCopy, hmacSecret)
	if len(secretCopy) < 32 {
		secretCopy = make([]byte, 32)
		_, _ = rand.Read(secretCopy)
	}
	if challengeTTL <= 0 {
		challengeTTL = DefaultChallengeTTL
	}
	if tokenTTL <= 0 {
		tokenTTL = DefaultTokenTTL
	}
	return &BiometricService{
		keys:         make(map[string]*ecdsa.PublicKey),
		challenges:   make(map[string]*challengeRecord),
		hmacSecret:   secretCopy,
		challengeTTL: challengeTTL,
		tokenTTL:     tokenTTL,
		nowFn:        time.Now,
	}
}

func (s *BiometricService) RegisterDevice(deviceID, publicKeySpkiB64 string) (*domain.BiometricRegisterResponse, error) {
	trimmedID := strings.TrimSpace(deviceID)
	if !safeDeviceIDPattern.MatchString(trimmedID) {
		return nil, ErrDeviceIDInvalid
	}

	derBytes, err := decodeFlexibleBase64(publicKeySpkiB64)
	if err != nil || len(derBytes) == 0 {
		return nil, ErrPublicKeyInvalid
	}

	parsedAny, err := x509.ParsePKIXPublicKey(derBytes)
	if err != nil {
		return nil, ErrPublicKeyInvalid
	}
	ecKey, ok := parsedAny.(*ecdsa.PublicKey)
	if !ok || ecKey.Curve != elliptic.P256() {
		return nil, ErrPublicKeyInvalid
	}

	s.mu.Lock()
	s.keys[trimmedID] = ecKey
	s.mu.Unlock()

	return &domain.BiometricRegisterResponse{
		DeviceID:     trimmedID,
		Registered:   true,
		Algorithm:    "SHA256withECDSA-P256",
		RegisteredAt: s.nowFn().UTC(),
	}, nil
}

func (s *BiometricService) IssueChallenge(deviceID string) (*domain.BiometricChallengeResponse, error) {
	trimmedID := strings.TrimSpace(deviceID)
	if !safeDeviceIDPattern.MatchString(trimmedID) {
		return nil, ErrDeviceIDInvalid
	}

	nonce := make([]byte, 32)
	if _, err := rand.Read(nonce); err != nil {
		return nil, err
	}
	idBytes := make([]byte, 16)
	if _, err := rand.Read(idBytes); err != nil {
		return nil, err
	}
	challengeID := hex.EncodeToString(idBytes)

	s.mu.Lock()
	defer s.mu.Unlock()

	if _, ok := s.keys[trimmedID]; !ok {
		return nil, ErrDeviceNotRegistered
	}

	now := s.nowFn().UTC()
	s.evictExpiredLocked(now)

	expiresAt := now.Add(s.challengeTTL)
	s.challenges[challengeID] = &challengeRecord{
		id:        challengeID,
		deviceID:  trimmedID,
		nonce:     nonce,
		expiresAt: expiresAt,
		used:      false,
	}

	return &domain.BiometricChallengeResponse{
		ChallengeID: challengeID,
		DeviceID:    trimmedID,
		NonceB64:    base64.StdEncoding.EncodeToString(nonce),
		ExpiresAt:   expiresAt,
	}, nil
}

func (s *BiometricService) VerifyAssertion(deviceID, challengeID, signatureB64 string) (*domain.BiometricVerifyResponse, error) {
	trimmedID := strings.TrimSpace(deviceID)
	trimmedChallengeID := strings.TrimSpace(challengeID)
	if !safeDeviceIDPattern.MatchString(trimmedID) {
		return nil, ErrDeviceIDInvalid
	}
	if trimmedChallengeID == "" {
		return nil, ErrChallengeNotFound
	}

	sigBytes, err := decodeFlexibleBase64(signatureB64)
	if err != nil || len(sigBytes) == 0 {
		return nil, ErrSignatureInvalid
	}

	s.mu.Lock()
	now := s.nowFn().UTC()
	ch, exists := s.challenges[trimmedChallengeID]
	if !exists {
		s.mu.Unlock()
		return nil, ErrChallengeNotFound
	}
	if ch.deviceID != trimmedID {
		s.mu.Unlock()
		return nil, ErrChallengeDeviceMismatch
	}
	if ch.used {
		s.mu.Unlock()
		return nil, ErrChallengeReplayed
	}
	if now.After(ch.expiresAt) {
		delete(s.challenges, trimmedChallengeID)
		s.mu.Unlock()
		return nil, ErrChallengeExpired
	}
	// Mark consumed atomically before cryptographic verification to eliminate TOCTOU replay races
	ch.used = true
	pubKey := s.keys[trimmedID]
	nonceCopy := make([]byte, len(ch.nonce))
	copy(nonceCopy, ch.nonce)
	s.mu.Unlock()

	if pubKey == nil {
		return nil, ErrDeviceNotRegistered
	}

	digest := sha256.Sum256(nonceCopy)
	if !ecdsa.VerifyASN1(pubKey, digest[:], sigBytes) {
		return nil, ErrSignatureInvalid
	}

	token, exp, err := s.issueSessionToken(trimmedID, now)
	if err != nil {
		return nil, err
	}

	return &domain.BiometricVerifyResponse{
		Verified:  true,
		DeviceID:  trimmedID,
		Token:     token,
		TokenType: "Bearer",
		ExpiresAt: exp,
	}, nil
}

func (s *BiometricService) VerifySessionToken(token string) (*SessionClaims, error) {
	parts := strings.Split(strings.TrimSpace(token), ".")
	if len(parts) != 2 {
		return nil, ErrTokenInvalid
	}

	payloadBytes, err := base64.RawURLEncoding.DecodeString(parts[0])
	if err != nil {
		return nil, ErrTokenInvalid
	}
	sigBytes, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return nil, ErrTokenInvalid
	}

	mac := hmac.New(sha256.New, s.hmacSecret)
	mac.Write([]byte(parts[0]))
	expectedSig := mac.Sum(nil)
	if !hmac.Equal(sigBytes, expectedSig) {
		return nil, ErrTokenInvalid
	}

	var claims SessionClaims
	if err := json.Unmarshal(payloadBytes, &claims); err != nil {
		return nil, ErrTokenInvalid
	}
	if claims.Subject == "" || s.nowFn().UTC().Unix() > claims.Expires {
		return nil, ErrTokenInvalid
	}
	return &claims, nil
}

func (s *BiometricService) issueSessionToken(deviceID string, now time.Time) (string, time.Time, error) {
	jtiBytes := make([]byte, 12)
	if _, err := rand.Read(jtiBytes); err != nil {
		return "", time.Time{}, err
	}
	exp := now.Add(s.tokenTTL)
	claims := SessionClaims{
		Subject: deviceID,
		TokenID: hex.EncodeToString(jtiBytes),
		Method:  "biometric_ecdsa_p256",
		Issued:  now.Unix(),
		Expires: exp.Unix(),
	}
	payloadBytes, err := json.Marshal(claims)
	if err != nil {
		return "", time.Time{}, err
	}
	encodedPayload := base64.RawURLEncoding.EncodeToString(payloadBytes)
	mac := hmac.New(sha256.New, s.hmacSecret)
	mac.Write([]byte(encodedPayload))
	encodedSig := base64.RawURLEncoding.EncodeToString(mac.Sum(nil))
	return encodedPayload + "." + encodedSig, exp, nil
}

func (s *BiometricService) evictExpiredLocked(now time.Time) {
	for id, ch := range s.challenges {
		if now.After(ch.expiresAt.Add(time.Minute)) {
			delete(s.challenges, id)
		}
	}
	if len(s.challenges) >= maxStoredChallenges {
		for id, ch := range s.challenges {
			if ch.used || now.After(ch.expiresAt) {
				delete(s.challenges, id)
			}
		}
	}
}

func decodeFlexibleBase64(input string) ([]byte, error) {
	trimmed := strings.TrimSpace(input)
	if decoded, err := base64.StdEncoding.DecodeString(trimmed); err == nil {
		return decoded, nil
	}
	if decoded, err := base64.RawStdEncoding.DecodeString(trimmed); err == nil {
		return decoded, nil
	}
	if decoded, err := base64.URLEncoding.DecodeString(trimmed); err == nil {
		return decoded, nil
	}
	return base64.RawURLEncoding.DecodeString(trimmed)
}
