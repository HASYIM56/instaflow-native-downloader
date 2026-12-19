package validator

import (
	"errors"
	"net"
	"net/url"
	"regexp"
	"strings"

	"github.com/instaflow/backend/internal/domain"
)

var (
	ErrEmptyURL         = errors.New("URL is required")
	ErrInvalidScheme    = errors.New("only HTTPS Instagram URLs are allowed")
	ErrDisallowedHost   = errors.New("URL host must be an official Instagram domain")
	ErrCredentialsInURL = errors.New("embedded URL credentials are not permitted")
	ErrInvalidPostPath  = errors.New("URL does not point to a supported Instagram post, reel, or video")
	ErrPrivateNetwork   = errors.New("private or loopback addresses are blocked")

	allowedHosts = map[string]struct{}{
		"instagram.com":     {},
		"www.instagram.com": {},
		"m.instagram.com":   {},
		"instagr.am":        {},
		"www.instagr.am":    {},
	}

	// Matches /p/{shortcode}, /reel/{shortcode}, /reels/{shortcode}, /tv/{shortcode}
	// or /{username}/reel/{shortcode}, /{username}/p/{shortcode}
	pathPattern = regexp.MustCompile(`^/(?:[A-Za-z0-9._]{1,30}/)?(p|reel|reels|tv)/([A-Za-z0-9_-]{4,64})/?$`)
)

type ParsedInstagramURL struct {
	NormalizedURL string
	MediaType     domain.MediaType
	PostID        string
	Host          string
}

// ParseAndValidateInstagramURL validates an untrusted URL against scheme, host allowlist,
// SSRF rules, and supported Instagram media path structure.
func ParseAndValidateInstagramURL(raw string) (*ParsedInstagramURL, error) {
	trimmed := strings.TrimSpace(raw)
	if trimmed == "" {
		return nil, ErrEmptyURL
	}
	if len(trimmed) > 2048 {
		return nil, errors.New("URL exceeds maximum allowed length")
	}

	parsed, err := url.Parse(trimmed)
	if err != nil {
		return nil, errors.New("malformed URL syntax")
	}

	if parsed.User != nil {
		return nil, ErrCredentialsInURL
	}

	scheme := strings.ToLower(parsed.Scheme)
	if scheme != "https" {
		return nil, ErrInvalidScheme
	}

	host := strings.ToLower(parsed.Hostname())
	if host == "" {
		return nil, ErrDisallowedHost
	}

	if ip := net.ParseIP(host); ip != nil {
		if ip.IsLoopback() || ip.IsPrivate() || ip.IsLinkLocalUnicast() || ip.IsMulticast() || ip.IsUnspecified() {
			return nil, ErrPrivateNetwork
		}
		return nil, ErrDisallowedHost
	}

	if _, ok := allowedHosts[host]; !ok {
		return nil, ErrDisallowedHost
	}

	// Reject explicit non-standard ports to prevent SSRF port probing.
	if port := parsed.Port(); port != "" && port != "443" {
		return nil, ErrDisallowedHost
	}

	cleanPath := parsed.EscapedPath()
	matches := pathPattern.FindStringSubmatch(cleanPath)
	if len(matches) != 3 {
		return nil, ErrInvalidPostPath
	}

	segment := strings.ToLower(matches[1])
	postID := matches[2]

	// Guard against path traversal characters in shortcode.
	if strings.Contains(postID, "..") || strings.Contains(postID, "/") || strings.Contains(postID, "\\") {
		return nil, ErrInvalidPostPath
	}

	var mediaType domain.MediaType
	switch segment {
	case "p":
		mediaType = domain.MediaTypePost
	case "reel", "reels":
		mediaType = domain.MediaTypeReel
	case "tv":
		mediaType = domain.MediaTypeVideo
	default:
		return nil, ErrInvalidPostPath
	}

	canonicalSegment := segment
	if canonicalSegment == "reels" {
		canonicalSegment = "reel"
	}

	normalized := "https://www.instagram.com/" + canonicalSegment + "/" + postID + "/"

	return &ParsedInstagramURL{
		NormalizedURL: normalized,
		MediaType:     mediaType,
		PostID:        postID,
		Host:          host,
	}, nil
}

// ValidateOutboundMediaURL verifies any media CDN URL returned by an upstream API
// before the backend fetches it, preventing SSRF and protocol downgrade attacks.
func ValidateOutboundMediaURL(raw string) (*url.URL, error) {
	parsed, err := url.Parse(strings.TrimSpace(raw))
	if err != nil {
		return nil, err
	}
	if parsed.User != nil {
		return nil, ErrCredentialsInURL
	}
	if strings.ToLower(parsed.Scheme) != "https" {
		return nil, ErrInvalidScheme
	}
	host := strings.ToLower(parsed.Hostname())
	if host == "" || host == "localhost" {
		return nil, ErrPrivateNetwork
	}
	if ip := net.ParseIP(host); ip != nil {
		return nil, ErrPrivateNetwork
	}
	isCDN := strings.HasSuffix(host, ".cdninstagram.com") ||
		strings.HasSuffix(host, ".fbcdn.net") ||
		host == "www.instagram.com" ||
		host == "instagram.com"
	if !isCDN {
		return nil, ErrDisallowedHost
	}
	return parsed, nil
}
