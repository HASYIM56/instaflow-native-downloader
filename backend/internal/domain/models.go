package domain

import "time"

type MediaType string

const (
	MediaTypePost     MediaType = "POST"
	MediaTypeReel     MediaType = "REEL"
	MediaTypeVideo    MediaType = "VIDEO"
	MediaTypeCarousel MediaType = "CAROUSEL"
)

type JobStatus string

const (
	JobStatusQueued     JobStatus = "QUEUED"
	JobStatusFetching   JobStatus = "FETCHING"
	JobStatusProcessing JobStatus = "PROCESSING"
	JobStatusCompleted  JobStatus = "COMPLETED"
	JobStatusFailed     JobStatus = "FAILED"
	JobStatusCancelled  JobStatus = "CANCELLED"
)

type ErrorCode string

const (
	ErrInvalidURL         ErrorCode = "INVALID_URL"
	ErrUnsupportedContent ErrorCode = "UNSUPPORTED_CONTENT"
	ErrAccessDenied       ErrorCode = "ACCESS_DENIED"
	ErrMediaUnavailable   ErrorCode = "MEDIA_UNAVAILABLE"
	ErrRateLimited        ErrorCode = "RATE_LIMITED"
	ErrConcurrencyLimit   ErrorCode = "CONCURRENCY_LIMIT"
	ErrTimeout            ErrorCode = "TIMEOUT"
	ErrCancelled          ErrorCode = "CANCELLED"
	ErrStorageFull        ErrorCode = "STORAGE_FULL"
	ErrNotFound           ErrorCode = "NOT_FOUND"
	ErrInternal           ErrorCode = "INTERNAL_ERROR"
	ErrBadRequest         ErrorCode = "BAD_REQUEST"
	ErrBiometricUnauth    ErrorCode = "BIOMETRIC_UNAUTHORIZED"
	ErrBiometricChallenge ErrorCode = "BIOMETRIC_CHALLENGE_ERROR"
)

type ErrorResponse struct {
	Code      ErrorCode `json:"code"`
	Message   string    `json:"message"`
	RequestID string    `json:"requestId,omitempty"`
	Retryable bool      `json:"retryable"`
}

type InspectRequest struct {
	URL string `json:"url"`
}

type MediaFormat struct {
	ID         string `json:"id"`
	Label      string `json:"label"`
	Container  string `json:"container"`
	Resolution string `json:"resolution"`
	Codec      string `json:"codec"`
	SizeBytes  int64  `json:"sizeBytes"`
	HasAudio   bool   `json:"hasAudio"`
	IsAudio    bool   `json:"isAudioOnly"`
}

type MediaMetadata struct {
	PostID        string        `json:"postId"`
	NormalizedURL string        `json:"normalizedUrl"`
	MediaType     MediaType     `json:"mediaType"`
	AuthorHandle  string        `json:"authorHandle"`
	AuthorName    string        `json:"authorName"`
	Caption       string        `json:"caption"`
	ThumbnailURL  string        `json:"thumbnailUrl,omitempty"`
	DurationSec   float64       `json:"durationSec"`
	PublishedAt   string        `json:"publishedAt"`
	SourceMode    string        `json:"sourceMode"`
	RequiresAuth  bool          `json:"requiresAuth"`
	Formats       []MediaFormat `json:"formats"`
}

type DownloadRequest struct {
	URL      string `json:"url"`
	FormatID string `json:"formatId"`
}

type DownloadJob struct {
	ID              string     `json:"id"`
	PostID          string     `json:"postId"`
	NormalizedURL   string     `json:"normalizedUrl"`
	MediaType       MediaType  `json:"mediaType"`
	FormatID        string     `json:"formatId"`
	FormatLabel     string     `json:"formatLabel"`
	Container       string     `json:"container"`
	AuthorHandle    string     `json:"authorHandle"`
	Caption         string     `json:"caption"`
	Status          JobStatus  `json:"status"`
	Progress        int        `json:"progress"`
	BytesDownloaded int64      `json:"bytesDownloaded"`
	TotalBytes      int64      `json:"totalBytes"`
	Attempt         int        `json:"attempt"`
	MaxAttempts     int        `json:"maxAttempts"`
	FileName        string     `json:"fileName,omitempty"`
	FilePath        string     `json:"-"`
	DownloadURL     string     `json:"downloadUrl,omitempty"`
	ErrorCode       ErrorCode  `json:"errorCode,omitempty"`
	ErrorMessage    string     `json:"errorMessage,omitempty"`
	CreatedAt       time.Time  `json:"createdAt"`
	UpdatedAt       time.Time  `json:"updatedAt"`
	CompletedAt     *time.Time `json:"completedAt,omitempty"`
}

type HealthResponse struct {
	Status       string `json:"status"`
	Service      string `json:"service"`
	FFmpegReady  bool   `json:"ffmpegReady"`
	OEmbedActive bool   `json:"oembedActive"`
	ActiveJobs   int    `json:"activeJobs"`
	MaxJobs      int    `json:"maxJobs"`
}

type BiometricRegisterRequest struct {
	DeviceID         string `json:"deviceId"`
	PublicKeySpkiB64 string `json:"publicKeySpkiB64"`
}

type BiometricRegisterResponse struct {
	DeviceID     string    `json:"deviceId"`
	Registered   bool      `json:"registered"`
	Algorithm    string    `json:"algorithm"`
	RegisteredAt time.Time `json:"registeredAt"`
}

type BiometricChallengeRequest struct {
	DeviceID string `json:"deviceId"`
}

type BiometricChallengeResponse struct {
	ChallengeID string    `json:"challengeId"`
	DeviceID    string    `json:"deviceId"`
	NonceB64    string    `json:"nonceB64"`
	ExpiresAt   time.Time `json:"expiresAt"`
}

type BiometricVerifyRequest struct {
	DeviceID     string `json:"deviceId"`
	ChallengeID  string `json:"challengeId"`
	SignatureB64 string `json:"signatureB64"`
}

type BiometricVerifyResponse struct {
	Verified  bool      `json:"verified"`
	DeviceID  string    `json:"deviceId"`
	Token     string    `json:"token"`
	TokenType string    `json:"tokenType"`
	ExpiresAt time.Time `json:"expiresAt"`
}
