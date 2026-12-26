export type MediaType = 'POST' | 'REEL' | 'VIDEO' | 'CAROUSEL';
export type MediaPlatform = 'INSTAGRAM' | 'YOUTUBE';

export type JobStatus =
  | 'QUEUED'
  | 'FETCHING'
  | 'PROCESSING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED';

export type ErrorCode =
  | 'INVALID_URL'
  | 'UNSUPPORTED_CONTENT'
  | 'ACCESS_DENIED'
  | 'MEDIA_UNAVAILABLE'
  | 'RATE_LIMITED'
  | 'CONCURRENCY_LIMIT'
  | 'TIMEOUT'
  | 'CANCELLED'
  | 'STORAGE_FULL'
  | 'NOT_FOUND'
  | 'INTERNAL_ERROR';

export interface MediaFormat {
  id: string;
  label: string;
  container: string;
  resolution: string;
  codec: string;
  sizeBytes: number;
  hasAudio: boolean;
  isAudioOnly: boolean;
  sizeEstimated?: boolean;
  sizeSource?: string;
}

export interface MediaMetadata {
  postId: string;
  normalizedUrl: string;
  mediaType: MediaType;
  authorHandle: string;
  authorName: string;
  caption: string;
  thumbnailUrl?: string;
  durationSec: number;
  publishedAt: string;
  sourceMode: string;
  requiresAuth: boolean;
  platform?: MediaPlatform;
  targetFolder?: string;
  formats: MediaFormat[];
}

export interface DownloadJob {
  id: string;
  postId: string;
  normalizedUrl: string;
  mediaType: MediaType;
  formatId: string;
  formatLabel: string;
  container: string;
  authorHandle: string;
  caption: string;
  status: JobStatus;
  progress: number;
  bytesDownloaded: number;
  totalBytes: number;
  attempt: number;
  maxAttempts: number;
  fileName?: string;
  downloadUrl?: string;
  errorCode?: ErrorCode;
  errorMessage?: string;
  platform?: MediaPlatform;
  targetFolder?: string;
  createdAt: string;
  updatedAt: string;
  completedAt?: string;
}

export interface ApiErrorPayload {
  code: ErrorCode;
  message: string;
  requestId?: string;
  retryable: boolean;
}

import type { SubtitleSettingsPayload } from '../plugins/hasyim56Subtitle';

export type ThemeSurface = 'pitch' | 'charcoal' | 'light' | 'dark_silver' | 'veloris';

export interface UserSettings {
  darkMode: boolean;
  themeId?: ThemeSurface;
  autoPreview: boolean;
  hapticFeedback: boolean;
  biometricLock: boolean;
  defaultFormatId: string;
  aiSubtitle?: SubtitleSettingsPayload;
}
