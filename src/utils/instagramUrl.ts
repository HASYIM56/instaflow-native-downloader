import type { MediaType } from '../types/media';

export interface ParsedInstagramUrl {
  normalizedUrl: string;
  mediaType: MediaType;
  postId: string;
  host: string;
}

const ALLOWED_HOSTS = new Set([
  'instagram.com',
  'www.instagram.com',
  'm.instagram.com',
  'instagr.am',
  'www.instagr.am',
]);

const PATH_PATTERN = /^\/(?:[A-Za-z0-9._]{1,30}\/)?(p|reel|reels|tv)\/([A-Za-z0-9_-]{4,64})\/?$/;

const IPV4_OR_PRIVATE_HOST =
  /^(localhost|127\.\d+\.\d+\.\d+|10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|169\.254\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+|\[::1\]|0\.0\.0\.0)$/i;

export function parseAndValidateInstagramUrl(
  rawInput: string
): { ok: true; value: ParsedInstagramUrl } | { ok: false; error: string } {
  const trimmed = rawInput.trim();
  if (!trimmed) {
    return { ok: false, error: 'Please enter an Instagram URL.' };
  }
  if (trimmed.length > 2048) {
    return { ok: false, error: 'URL exceeds the maximum allowed length.' };
  }

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return { ok: false, error: 'Invalid URL format. Include https://www.instagram.com/...' };
  }

  if (parsed.username || parsed.password) {
    return { ok: false, error: 'Embedded URL credentials are not permitted.' };
  }

  if (parsed.protocol !== 'https:') {
    return { ok: false, error: 'Only HTTPS Instagram URLs are allowed.' };
  }

  const host = parsed.hostname.toLowerCase();
  if (IPV4_OR_PRIVATE_HOST.test(host)) {
    return { ok: false, error: 'Private or loopback addresses are blocked.' };
  }
  if (!ALLOWED_HOSTS.has(host)) {
    return { ok: false, error: 'URL must belong to an official Instagram domain.' };
  }

  if (parsed.port && parsed.port !== '443') {
    return { ok: false, error: 'Non-standard ports are not permitted.' };
  }

  const match = parsed.pathname.match(PATH_PATTERN);
  if (!match) {
    return {
      ok: false,
      error: 'URL must point to an Instagram Post (/p/), Reel (/reel/), or Video (/tv/).',
    };
  }

  const segment = match[1].toLowerCase();
  const postId = match[2];
  if (postId.includes('..') || postId.includes('/')) {
    return { ok: false, error: 'Invalid media identifier.' };
  }

  const mediaType: MediaType =
    segment === 'p' ? 'POST' : segment.includes('reel') ? 'REEL' : 'VIDEO';
  const canonicalSegment = segment === 'reels' ? 'reel' : segment;

  return {
    ok: true,
    value: {
      normalizedUrl: `https://www.instagram.com/${canonicalSegment}/${postId}/`,
      mediaType,
      postId,
      host,
    },
  };
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(1)} KB`;
  const mb = kb / 1024;
  return `${mb.toFixed(2)} MB`;
}

export function formatMediaSize(bytes: number, estimated = false): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return 'Size pending';
  return `${estimated ? '~' : ''}${formatBytes(bytes)}`;
}

export function formatDuration(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) return '0:00';
  const mins = Math.floor(seconds / 60);
  const secs = Math.floor(seconds % 60);
  return `${mins}:${secs.toString().padStart(2, '0')}`;
}
