package media

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strings"
	"time"
)

var safeIDRe = regexp.MustCompile(`^[A-Za-z0-9_-]{1,64}$`)

type ProbeResult struct {
	DurationSec float64
	Width       int
	Height      int
	VideoCodec  string
	AudioCodec  string
	SizeBytes   int64
}

type Processor struct {
	tempDir    string
	ffmpegBin  string
	ffprobeBin string
}

func NewProcessor(tempDir, ffmpegBin, ffprobeBin string) (*Processor, error) {
	absTemp, err := filepath.Abs(tempDir)
	if err != nil {
		return nil, err
	}
	if err := os.MkdirAll(absTemp, 0o750); err != nil {
		return nil, fmt.Errorf("create temp dir: %w", err)
	}
	return &Processor{
		tempDir:    absTemp,
		ffmpegBin:  ffmpegBin,
		ffprobeBin: ffprobeBin,
	}, nil
}

func (p *Processor) IsAvailable() bool {
	_, err := exec.LookPath(p.ffmpegBin)
	return err == nil
}

// SafeTempPath resolves a filename strictly within p.tempDir to prevent path traversal.
func (p *Processor) SafeTempPath(name string) (string, error) {
	base := filepath.Base(name)
	if base == "." || base == ".." || base == "" {
		return "", errors.New("invalid filename")
	}
	resolved := filepath.Clean(filepath.Join(p.tempDir, base))
	prefix := p.tempDir + string(filepath.Separator)
	if !strings.HasPrefix(resolved, prefix) {
		return "", errors.New("path escapes confined temp directory")
	}
	return resolved, nil
}

// GenerateSampleMP4 creates a deterministic, valid H.264/AAC MP4 media file via FFmpeg
// for documented preview/verification mode when no external authenticated media stream URL is available.
func (p *Processor) GenerateSampleMP4(ctx context.Context, jobID string, audioOnly bool, width, height int) (string, error) {
	if !safeIDRe.MatchString(jobID) {
		return "", errors.New("invalid job id")
	}

	ext := "mp4"
	if audioOnly {
		ext = "m4a"
	}
	outPath, err := p.SafeTempPath(fmt.Sprintf("instaflow_%s.%s", jobID, ext))
	if err != nil {
		return "", err
	}

	runCtx, cancel := context.WithTimeout(ctx, 20*time.Second)
	defer cancel()

	var args []string
	if audioOnly {
		args = []string{
			"-y",
			"-f", "lavfi",
			"-i", "sine=frequency=440:duration=3",
			"-c:a", "aac",
			"-b:a", "128k",
			"-movflags", "+faststart",
			outPath,
		}
	} else {
		if width <= 0 || height <= 0 {
			width, height = 720, 1280
		}
		filter := fmt.Sprintf("color=c=#121713:s=%dx%d:d=3:r=30", width, height)
		args = []string{
			"-y",
			"-f", "lavfi",
			"-i", filter,
			"-f", "lavfi",
			"-i", "sine=frequency=523.25:duration=3",
			"-c:v", "libx264",
			"-preset", "ultrafast",
			"-pix_fmt", "yuv420p",
			"-c:a", "aac",
			"-b:a", "128k",
			"-shortest",
			"-movflags", "+faststart",
			outPath,
		}
	}

	cmd := exec.CommandContext(runCtx, p.ffmpegBin, args...)
	if output, err := cmd.CombinedOutput(); err != nil {
		_ = os.Remove(outPath)
		return "", fmt.Errorf("ffmpeg failed: %w (%s)", err, strings.TrimSpace(string(output)))
	}
	return outPath, nil
}

// ProbeFile inspects a media file in the confined temp directory using ffprobe.
func (p *Processor) ProbeFile(ctx context.Context, filePath string) (*ProbeResult, error) {
	absPath, err := filepath.Abs(filePath)
	if err != nil {
		return nil, err
	}
	if !strings.HasPrefix(absPath, p.tempDir+string(filepath.Separator)) {
		return nil, errors.New("probe path outside confined temp dir")
	}

	runCtx, cancel := context.WithTimeout(ctx, 10*time.Second)
	defer cancel()

	cmd := exec.CommandContext(runCtx, p.ffprobeBin,
		"-v", "error",
		"-show_entries", "format=duration,size:stream=codec_type,codec_name,width,height",
		"-of", "json",
		absPath,
	)
	out, err := cmd.Output()
	if err != nil {
		return nil, fmt.Errorf("ffprobe failed: %w", err)
	}

	var parsed struct {
		Format struct {
			Duration string `json:"duration"`
			Size     string `json:"size"`
		} `json:"format"`
		Streams []struct {
			CodecType string `json:"codec_type"`
			CodecName string `json:"codec_name"`
			Width     int    `json:"width"`
			Height    int    `json:"height"`
		} `json:"streams"`
	}
	if err := json.Unmarshal(out, &parsed); err != nil {
		return nil, err
	}

	res := &ProbeResult{}
	_, _ = fmt.Sscanf(parsed.Format.Duration, "%f", &res.DurationSec)
	_, _ = fmt.Sscanf(parsed.Format.Size, "%d", &res.SizeBytes)
	for _, s := range parsed.Streams {
		switch s.CodecType {
		case "video":
			res.VideoCodec = s.CodecName
			res.Width = s.Width
			res.Height = s.Height
		case "audio":
			res.AudioCodec = s.CodecName
		}
	}
	return res, nil
}
