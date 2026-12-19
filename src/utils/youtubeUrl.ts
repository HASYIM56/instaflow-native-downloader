import type { MediaPlatform, MediaType } from '../types/media';

export const YOUTUBE_FOLDER_NAME = 'Youtube';

export interface ValidatedYouTubeUrl {
  normalizedUrl: string;
  videoId: string;
  mediaType: MediaType;
  platform: 'YOUTUBE';
  targetFolder: typeof YOUTUBE_FOLDER_NAME;
}

const ALLOWED_YOUTUBE_HOSTS = new Set([
  'youtube.com',
  'www.youtube.com',
  'm.youtube.com',
  'music.youtube.com',
  'youtu.be',
  'www.youtu.be',
  'youtube-nocookie.com',
  'www.youtube-nocookie.com',
]);

const VIDEO_ID_REGEX = /^[A-Za-z0-9_-]{6,64}$/;

export function isYouTubeUrl(raw: string): boolean {
  const trimmed = raw.trim();
  if (!trimmed) return false;
  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return false;
  }
  const host = parsed.hostname.toLowerCase().replace(/\.$/, '');
  return ALLOWED_YOUTUBE_HOSTS.has(host);
}

export function detectPlatformFromUrl(raw: string): MediaPlatform {
  return isYouTubeUrl(raw) ? 'YOUTUBE' : 'INSTAGRAM';
}

function isIpLiteral(host: string): boolean {
  if (/^\d{1,3}(\.\d{1,3}){3}$/.test(host)) return true;
  if (host.includes(':')) return true;
  return false;
}

export function parseAndValidateYouTubeUrl(
  raw: string
): { ok: true; value: ValidatedYouTubeUrl } | { ok: false; error: string } {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { ok: false, error: 'Please paste a YouTube video, Shorts, or music link.' };
  }
  if (trimmed.length > 2048) {
    return { ok: false, error: 'URL exceeds the maximum supported length.' };
  }

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return { ok: false, error: 'Please enter a valid YouTube HTTPS URL.' };
  }

  if (parsed.protocol !== 'https:') {
    return { ok: false, error: 'Only HTTPS YouTube links are allowed.' };
  }
  if (parsed.username || parsed.password) {
    return { ok: false, error: 'URLs containing embedded credentials are not allowed.' };
  }
  if (parsed.port && parsed.port !== '443') {
    return { ok: false, error: 'Non-standard ports are not allowed.' };
  }

  const host = parsed.hostname.toLowerCase().replace(/\.$/, '');
  if (isIpLiteral(host) || !ALLOWED_YOUTUBE_HOSTS.has(host)) {
    return {
      ok: false,
      error: 'Host not supported. Use a youtube.com, youtu.be, or music.youtube.com link.',
    };
  }

  const rawPath = parsed.pathname || '';
  let decodedPath = rawPath;
  try {
    decodedPath = decodeURIComponent(rawPath);
  } catch {
    return { ok: false, error: 'Malformed URL path encoding.' };
  }
  if (decodedPath.includes('..') || decodedPath.includes('\\')) {
    return { ok: false, error: 'Invalid path traversal characters detected.' };
  }

  const segments = rawPath.split('/').filter(Boolean);
  let videoId = '';
  let mediaType: MediaType = 'VIDEO';

  if (host === 'youtu.be' || host === 'www.youtu.be') {
    videoId = segments[0] || '';
    mediaType = 'VIDEO';
  } else if (segments.length === 1 && segments[0] === 'watch') {
    videoId = (parsed.searchParams.get('v') || '').trim();
    mediaType = 'VIDEO';
  } else if (segments.length >= 2 && segments[0] === 'shorts') {
    videoId = segments[1];
    mediaType = 'REEL';
  } else if (
    segments.length >= 2 &&
    (segments[0] === 'live' || segments[0] === 'embed' || segments[0] === 'v')
  ) {
    videoId = segments[1];
    mediaType = 'VIDEO';
  } else if (segments.length >= 2 && segments[0] === 'watch') {
    videoId = (parsed.searchParams.get('v') || '').trim();
    mediaType = 'VIDEO';
  } else {
    return {
      ok: false,
      error: 'Unsupported YouTube URL format. Use a /watch?v=, /shorts/, /live/, /embed/, or youtu.be link.',
    };
  }

  if (!VIDEO_ID_REGEX.test(videoId)) {
    return { ok: false, error: 'Could not extract a valid YouTube video ID from that link.' };
  }

  const normalizedUrl =
    mediaType === 'REEL'
      ? `https://www.youtube.com/shorts/${videoId}`
      : `https://www.youtube.com/watch?v=${videoId}`;

  return {
    ok: true,
    value: {
      normalizedUrl,
      videoId,
      mediaType,
      platform: 'YOUTUBE',
      targetFolder: YOUTUBE_FOLDER_NAME,
    },
  };
}
