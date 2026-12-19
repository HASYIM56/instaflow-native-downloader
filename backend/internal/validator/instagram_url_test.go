package validator

import (
	"testing"

	"github.com/instaflow/backend/internal/domain"
)

func TestParseAndValidateInstagramURL_Valid(t *testing.T) {
	cases := []struct {
		input    string
		wantType domain.MediaType
		wantID   string
		wantURL  string
	}{
		{"https://www.instagram.com/reel/C8xYzDemo01/", domain.MediaTypeReel, "C8xYzDemo01", "https://www.instagram.com/reel/C8xYzDemo01/"},
		{"https://instagram.com/p/AbCdEf1234/?igsh=xyz", domain.MediaTypePost, "AbCdEf1234", "https://www.instagram.com/p/AbCdEf1234/"},
		{"https://www.instagram.com/creator_name/reels/ZyXw9876", domain.MediaTypeReel, "ZyXw9876", "https://www.instagram.com/reel/ZyXw9876/"},
		{"https://instagr.am/tv/VideoId_77/", domain.MediaTypeVideo, "VideoId_77", "https://www.instagram.com/tv/VideoId_77/"},
	}

	for _, tc := range cases {
		got, err := ParseAndValidateInstagramURL(tc.input)
		if err != nil {
			t.Fatalf("unexpected error for %q: %v", tc.input, err)
		}
		if got.MediaType != tc.wantType || got.PostID != tc.wantID || got.NormalizedURL != tc.wantURL {
			t.Fatalf("mismatch for %q: got=%+v", tc.input, got)
		}
	}
}

func TestParseAndValidateInstagramURL_RejectsSSRFAndInvalid(t *testing.T) {
	invalid := []string{
		"",
		"not-a-url",
		"http://www.instagram.com/reel/C8xYzDemo01/",
		"https://user:pass@www.instagram.com/reel/C8xYzDemo01/",
		"https://127.0.0.1/reel/C8xYzDemo01/",
		"https://169.254.169.254/latest/meta-data/",
		"https://10.0.0.1/reel/C8xYzDemo01/",
		"https://evil.example.com/reel/C8xYzDemo01/",
		"https://www.instagram.com:8443/reel/C8xYzDemo01/",
		"https://www.instagram.com/reel/../../etc/passwd",
		"https://www.instagram.com/explore/tags/travel/",
	}

	for _, input := range invalid {
		if _, err := ParseAndValidateInstagramURL(input); err == nil {
			t.Fatalf("expected error for invalid/unsafe input %q", input)
		}
	}
}

func TestValidateOutboundMediaURL(t *testing.T) {
	if _, err := ValidateOutboundMediaURL("https://scontent.cdninstagram.com/v/t50/video.mp4"); err != nil {
		t.Fatalf("expected valid cdninstagram URL, got: %v", err)
	}
	for _, bad := range []string{
		"http://scontent.cdninstagram.com/video.mp4",
		"https://127.0.0.1/video.mp4",
		"https://localhost/video.mp4",
		"https://169.254.169.254/latest",
		"https://attacker.com/video.mp4",
	} {
		if _, err := ValidateOutboundMediaURL(bad); err == nil {
			t.Fatalf("expected outbound SSRF guard to block %q", bad)
		}
	}
}
