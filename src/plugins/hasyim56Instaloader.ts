import { Capacitor, registerPlugin } from '@capacitor/core';

export const HASYIM56_INSTALOADER_SIGNATURE = 'hasyim56';

export interface InstaloaderStatus {
  available: boolean;
  engineId: string;
  pythonPath: string | null;
  venvDir: string;
  instaloaderVersion: string | null;
  installScript: string;
  message: string;
  activeJobs?: number;
  maxJobs?: number;
  maxItems?: number;
}

export interface InstaloaderSlideItem {
  index: number;
  isVideo: boolean;
  displayUrl: string;
  videoUrl?: string | null;
  extension: string;
  mimeType: string;
}

export interface InstaloaderMetadata {
  ok: boolean;
  shortcode: string;
  postId: string;
  normalizedUrl: string;
  mediaType: 'POST' | 'REEL' | 'VIDEO' | 'CAROUSEL';
  typename: string;
  isCarousel: boolean;
  authorHandle: string;
  ownerUsername: string;
  authorName: string;
  caption: string;
  likes: number;
  comments: number;
  publishedAt: string;
  totalItems: number;
  imageCount: number;
  targetFolder: string;
  sourceMode: string;
  items: InstaloaderSlideItem[];
}

export interface InstaloaderDownloadedFile {
  index?: number;
  fileName: string;
  kind: 'image' | 'caption' | 'metadata';
  mimeType: string;
  sizeBytes: number;
  sha256?: string;
  skippedDuplicate?: boolean;
  downloadUrl?: string;
}

export interface InstaloaderDownloadJob {
  id: string;
  shortcode: string;
  normalizedUrl: string;
  mediaType: 'POST' | 'REEL' | 'VIDEO' | 'CAROUSEL';
  isCarousel: boolean;
  authorHandle: string;
  ownerUsername: string;
  caption: string;
  targetFolder: string;
  status: 'QUEUED' | 'FETCHING' | 'DOWNLOADING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';
  progress: number;
  completedItems: number;
  totalItems: number;
  skippedDuplicates: number;
  bytesDownloaded: number;
  selectedIndices?: number[];
  saveCaption: boolean;
  saveMetadata: boolean;
  skipDuplicates: boolean;
  skipVideos: boolean;
  files: InstaloaderDownloadedFile[];
  errorCode?: string;
  errorMessage?: string;
  retryable?: boolean;
  createdAt: string;
  updatedAt: string;
  completedAt?: string;
}

export interface InstaloaderDownloadOptions {
  url: string;
  indices?: number[];
  saveCaption?: boolean;
  saveMetadata?: boolean;
  skipDuplicates?: boolean;
  skipVideos?: boolean;
}

export interface Hasyim56InstaloaderPlugin {
  getEngineInfo(): Promise<InstaloaderStatus>;
  validateEnvironment(): Promise<InstaloaderStatus>;
  inspectImages(options: { url: string; maxItems?: number }): Promise<InstaloaderMetadata>;
  downloadImages(options: {
    url: string;
    jobId?: string;
    options?: Omit<InstaloaderDownloadOptions, 'url'>;
  }): Promise<Record<string, unknown>>;
  cancelDownload(options: { jobId: string }): Promise<{ ok: boolean; cancelled: boolean }>;
}

export const Hasyim56InstaloaderNative = registerPlugin<Hasyim56InstaloaderPlugin>(
  'Hasyim56Instaloader',
  {
    web: () => import('./hasyim56Instaloader.web').then((m) => new m.Hasyim56InstaloaderWeb()),
  }
);

export function isHasyim56InstaloaderNativeAvailable(): boolean {
  return Capacitor.isNativePlatform() && Capacitor.isPluginAvailable('Hasyim56Instaloader');
}
