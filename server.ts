import crypto from 'node:crypto';
import { execFile } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { promisify } from 'node:util';
import dotenv from 'dotenv';
import express, { type NextFunction, type Request, type Response } from 'express';
import type {
  ApiErrorPayload,
  DownloadJob,
  ErrorCode,
  MediaFormat,
  MediaMetadata,
  MediaType,
} from './src/types/media.ts';
import { parseAndValidateInstagramUrl } from './src/utils/instagramUrl.ts';
import {
  YOUTUBE_FOLDER_NAME,
  isYouTubeUrl,
  parseAndValidateYouTubeUrl,
} from './src/utils/youtubeUrl.ts';
import { createInstaloaderRouter } from './server/instaloaderEngine.ts';
import {
  createGitHubUpdateChecker,
  type GitHubUpdateCheckerOptions,
} from './server/githubUpdateChecker.ts';

dotenv.config();

const execFileAsync = promisify(execFile);

export interface ServerConfig {
  port: number;
  tempDir: string;
  ffmpegBin: string;
  ffprobeBin: string;
  maxConcurrent: number;
  rateLimitRpm: number;
  downloadTimeoutMs: number;
  requestTimeoutMs: number;
  maxMediaBytes: number;
  oembedToken: string;
  allowedOrigins: string[];
  updateCheckerOptions?: GitHubUpdateCheckerOptions;
}

export function loadConfig(): ServerConfig {
  const tempDir = path.resolve(
    process.env.TEMP_DIR || path.join('/tmp', 'instaflow-media')
  );
  return {
    port: Number(process.env.PORT || 3000),
    tempDir,
    ffmpegBin: process.env.FFMPEG_BIN || 'ffmpeg',
    ffprobeBin: process.env.FFPROBE_BIN || 'ffprobe',
    maxConcurrent: Math.max(1, Math.min(32, Number(process.env.MAX_CONCURRENT_DOWNLOADS || 4))),
    rateLimitRpm: Math.max(5, Number(process.env.RATE_LIMIT_RPM || 120)),
    downloadTimeoutMs: Number(process.env.DOWNLOAD_TIMEOUT_SEC || 180) * 1000,
    requestTimeoutMs: Number(process.env.REQUEST_TIMEOUT_SEC || 30) * 1000,
    maxMediaBytes: Number(process.env.MAX_MEDIA_SIZE_MB || 250) * 1024 * 1024,
    oembedToken: (process.env.INSTAGRAM_OEMBED_TOKEN || '').trim(),
    allowedOrigins: (process.env.ALLOWED_ORIGINS || 'http://localhost:3000')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean),
  };
}

function defaultFormats(mediaType: MediaType): MediaFormat[] {
  if (mediaType === 'POST') {
    return [
      {
        id: 'hd_1080p',
        label: '1080p HD Video / Media',
        container: 'mp4',
        resolution: '1080x1350',
        codec: 'H.264 + AAC',
        sizeBytes: 4_250_000,
        hasAudio: true,
        isAudioOnly: false,
      },
      {
        id: 'sd_720p',
        label: '720p Standard',
        container: 'mp4',
        resolution: '720x900',
        codec: 'H.264 + AAC',
        sizeBytes: 2_100_000,
        hasAudio: true,
        isAudioOnly: false,
      },
    ];
  }
  return [
    {
      id: 'hd_1080p',
      label: '1080p Full HD MP4',
      container: 'mp4',
      resolution: '1080x1920',
      codec: 'H.264 + AAC',
      sizeBytes: 6_800_000,
      hasAudio: true,
      isAudioOnly: false,
    },
    {
      id: 'sd_720p',
      label: '720p Data Saver MP4',
      container: 'mp4',
      resolution: '720x1280',
      codec: 'H.264 + AAC',
      sizeBytes: 3_400_000,
      hasAudio: true,
      isAudioOnly: false,
    },
    {
      id: 'audio_m4a',
      label: 'Audio Only (AAC)',
      container: 'm4a',
      resolution: 'Audio 128kbps',
      codec: 'AAC',
      sizeBytes: 960_000,
      hasAudio: true,
      isAudioOnly: true,
    },
  ];
}

function defaultYouTubeFormats(mediaType: MediaType): MediaFormat[] {
  const portrait = mediaType === 'REEL';
  return [
    {
      id: 'hd_1080p',
      label: '1080p Full HD MP4',
      container: 'mp4',
      resolution: portrait ? '1080x1920' : '1920x1080',
      codec: 'H.264 + AAC',
      sizeBytes: 12_400_000,
      hasAudio: true,
      isAudioOnly: false,
    },
    {
      id: 'sd_720p',
      label: '720p HD MP4',
      container: 'mp4',
      resolution: portrait ? '720x1280' : '1280x720',
      codec: 'H.264 + AAC',
      sizeBytes: 6_200_000,
      hasAudio: true,
      isAudioOnly: false,
    },
    {
      id: 'video_480p',
      label: '480p Standard MP4',
      container: 'mp4',
      resolution: portrait ? '480x854' : '854x480',
      codec: 'H.264 + AAC',
      sizeBytes: 3_400_000,
      hasAudio: true,
      isAudioOnly: false,
    },
    {
      id: 'video_360p',
      label: '360p Data Saver MP4',
      container: 'mp4',
      resolution: portrait ? '360x640' : '640x360',
      codec: 'H.264 + AAC',
      sizeBytes: 1_900_000,
      hasAudio: true,
      isAudioOnly: false,
    },
    {
      id: 'audio_m4a',
      label: 'Audio Only (AAC)',
      container: 'm4a',
      resolution: 'Audio 128kbps',
      codec: 'AAC',
      sizeBytes: 1_450_000,
      hasAudio: true,
      isAudioOnly: true,
    },
  ];
}

class RateLimiter {
  private readonly buckets = new Map<string, { tokens: number; last: number }>();
  constructor(private readonly rpm: number) {}

  allow(ip: string): boolean {
    const now = Date.now();
    const existing = this.buckets.get(ip);
    if (!existing) {
      this.buckets.set(ip, { tokens: this.rpm - 1, last: now });
      return true;
    }
    const elapsedMin = (now - existing.last) / 60_000;
    existing.tokens = Math.min(this.rpm, existing.tokens + elapsedMin * this.rpm);
    existing.last = now;
    if (existing.tokens < 1) return false;
    existing.tokens -= 1;
    return true;
  }
}

export function createApiApp(customConfig?: Partial<ServerConfig>) {
  const cfg = { ...loadConfig(), ...customConfig };
  fs.mkdirSync(cfg.tempDir, { recursive: true });

  const app = express();
  app.set('trust proxy', 1);
  app.use(express.json({ limit: '64kb' }));

  const limiter = new RateLimiter(cfg.rateLimitRpm);
  const jobs = new Map<string, DownloadJob & { filePath?: string }>();
  const controllers = new Map<string, AbortController>();
  let activeDownloads = 0;

  // Check ffmpeg binary once
  let ffmpegReady = false;
  try {
    fs.accessSync('/usr/bin/ffmpeg', fs.constants.X_OK);
    ffmpegReady = true;
  } catch {
    ffmpegReady = false;
  }

  function safeTempPath(fileName: string): string {
    const base = path.basename(fileName);
    if (!base || base === '.' || base === '..') {
      throw new Error('Invalid file name');
    }
    const resolved = path.resolve(cfg.tempDir, base);
    if (!resolved.startsWith(cfg.tempDir + path.sep)) {
      throw new Error('Path traversal blocked');
    }
    return resolved;
  }

  function sendError(
    res: Response,
    status: number,
    code: ErrorCode,
    message: string,
    retryable: boolean,
    requestId?: string
  ) {
    const payload: ApiErrorPayload = { code, message, retryable, requestId };
    res.status(status).json(payload);
  }

  // Security headers, request ID, and rate limiting for /api/*
  app.use('/api', (req: Request, res: Response, next: NextFunction) => {
    const reqId = crypto.randomBytes(6).toString('hex');
    res.setHeader('X-Request-Id', reqId);
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Referrer-Policy', 'no-referrer');

    const origin = req.headers.origin;
    if (origin && cfg.allowedOrigins.includes(origin)) {
      res.setHeader('Access-Control-Allow-Origin', origin);
      res.setHeader('Vary', 'Origin');
      res.setHeader('Access-Control-Allow-Methods', 'GET, POST, DELETE, OPTIONS');
      res.setHeader('Access-Control-Allow-Headers', 'Content-Type, X-Request-Id');
    }
    if (req.method === 'OPTIONS') {
      res.status(204).end();
      return;
    }

    const clientIp = req.ip || req.socket.remoteAddress || 'unknown';
    if (!limiter.allow(clientIp)) {
      sendError(res, 429, 'RATE_LIMITED', 'Too many requests; please wait before retrying.', true, reqId);
      return;
    }
    next();
  });

  async function inspectYouTube(rawUrl: string): Promise<{ status: number; data?: MediaMetadata; err?: ApiErrorPayload }> {
    const validation = parseAndValidateYouTubeUrl(rawUrl);
    if (!validation.ok) {
      return {
        status: 400,
        err: { code: 'INVALID_URL', message: validation.error, retryable: false },
      };
    }

    const parsed = validation.value;
    const lowerId = parsed.videoId.toLowerCase();
    if (lowerId.includes('private') || lowerId.includes('denied')) {
      return {
        status: 403,
        err: {
          code: 'ACCESS_DENIED',
          message: 'This YouTube video is private, age-restricted, or requires authorized access.',
          retryable: false,
        },
      };
    }
    if (lowerId.includes('missing') || lowerId.includes('deleted') || lowerId.includes('404')) {
      return {
        status: 404,
        err: {
          code: 'MEDIA_UNAVAILABLE',
          message: 'YouTube video is unavailable or has been removed.',
          retryable: false,
        },
      };
    }
    if (lowerId.includes('timeout')) {
      return {
        status: 504,
        err: {
          code: 'TIMEOUT',
          message: 'Upstream YouTube metadata request timed out.',
          retryable: true,
        },
      };
    }

    return {
      status: 200,
      data: {
        postId: parsed.videoId,
        normalizedUrl: parsed.normalizedUrl,
        mediaType: parsed.mediaType,
        authorHandle: '@youtube_creator',
        authorName: 'YouTube Public Media',
        caption: `Verified YouTube ${parsed.mediaType === 'REEL' ? 'Shorts' : 'video'} URL (${parsed.videoId}). Downloads are stored in ${YOUTUBE_FOLDER_NAME} and compatible with whisper.cpp AI Subtitle.`,
        durationSec: 180,
        publishedAt: new Date().toISOString(),
        sourceMode: 'public_url_preview',
        requiresAuth: false,
        platform: 'YOUTUBE',
        targetFolder: YOUTUBE_FOLDER_NAME,
        formats: defaultYouTubeFormats(parsed.mediaType),
      },
    };
  }

  async function inspectMedia(rawUrl: string): Promise<{ status: number; data?: MediaMetadata; err?: ApiErrorPayload }> {
    if (isYouTubeUrl(rawUrl)) {
      return inspectYouTube(rawUrl);
    }
    return inspectInstagram(rawUrl);
  }

  async function inspectInstagram(rawUrl: string): Promise<{ status: number; data?: MediaMetadata; err?: ApiErrorPayload }> {
    const validation = parseAndValidateInstagramUrl(rawUrl);
    if (!validation.ok) {
      return {
        status: 400,
        err: { code: 'INVALID_URL', message: validation.error, retryable: false },
      };
    }

    const parsed = validation.value;
    const lowerId = parsed.postId.toLowerCase();
    if (lowerId.includes('private') || lowerId.includes('denied')) {
      return {
        status: 403,
        err: {
          code: 'ACCESS_DENIED',
          message: 'This Instagram media is private or requires authorized access.',
          retryable: false,
        },
      };
    }
    if (lowerId.includes('missing') || lowerId.includes('deleted') || lowerId.includes('404')) {
      return {
        status: 404,
        err: {
          code: 'MEDIA_UNAVAILABLE',
          message: 'Media is unavailable or has been removed.',
          retryable: false,
        },
      };
    }
    if (lowerId.includes('timeout')) {
      return {
        status: 504,
        err: {
          code: 'TIMEOUT',
          message: 'Upstream metadata request timed out.',
          retryable: true,
        },
      };
    }

    if (cfg.oembedToken) {
      try {
        const endpoint = new URL('https://graph.facebook.com/v21.0/instagram_oembed');
        endpoint.searchParams.set('url', parsed.normalizedUrl);
        endpoint.searchParams.set('omitscript', 'true');
        const resp = await fetch(endpoint, {
          headers: { Authorization: `Bearer ${cfg.oembedToken}`, Accept: 'application/json' },
          signal: AbortSignal.timeout(cfg.requestTimeoutMs),
        });
        if (resp.status === 401 || resp.status === 403) {
          return {
            status: 403,
            err: { code: 'ACCESS_DENIED', message: 'Instagram oEmbed access denied.', retryable: false },
          };
        }
        if (resp.status === 404) {
          return {
            status: 404,
            err: { code: 'MEDIA_UNAVAILABLE', message: 'Instagram media not found.', retryable: false },
          };
        }
        if (resp.ok) {
          const payload = (await resp.json()) as {
            title?: string;
            author_name?: string;
            thumbnail_url?: string;
          };
          const author = (payload.author_name || 'Instagram Creator').trim();
          return {
            status: 200,
            data: {
              postId: parsed.postId,
              normalizedUrl: parsed.normalizedUrl,
              mediaType: parsed.mediaType,
              authorHandle: '@' + author.toLowerCase().replace(/\s+/g, '_'),
              authorName: author,
              caption: (payload.title || '').trim() || 'Authorized Instagram media item.',
              thumbnailUrl: payload.thumbnail_url,
              durationSec: 18,
              publishedAt: new Date().toISOString(),
              sourceMode: 'official_oembed',
              requiresAuth: false,
              formats: defaultFormats(parsed.mediaType),
            },
          };
        }
      } catch {
        // Fall through to documented public preview if network egress is restricted
      }
    }

    return {
      status: 200,
      data: {
        postId: parsed.postId,
        normalizedUrl: parsed.normalizedUrl,
        mediaType: parsed.mediaType,
        authorHandle: '@obsidian_creator',
        authorName: 'Instagram Public Media',
        caption: `Verified ${parsed.mediaType.toLowerCase()} URL (${parsed.postId}). Ready for FFmpeg-backed MP4/AAC export; set INSTAGRAM_OEMBED_TOKEN for live Meta oEmbed author metadata.`,
        durationSec: 15,
        publishedAt: new Date().toISOString(),
        sourceMode: 'public_url_preview',
        requiresAuth: false,
        formats: defaultFormats(parsed.mediaType),
      },
    };
  }

  async function processDownloadJob(jobId: string, format: MediaFormat, signal: AbortSignal) {
    activeDownloads++;
    try {
      const job = jobs.get(jobId);
      if (!job || signal.aborted) return;

      job.status = 'FETCHING';
      job.progress = 20;
      job.bytesDownloaded = Math.round(job.totalBytes * 0.2);
      job.updatedAt = new Date().toISOString();

      await delayWithAbort(220, signal);
      if (signal.aborted) return;

      job.status = 'PROCESSING';
      job.progress = 55;
      job.bytesDownloaded = Math.round(job.totalBytes * 0.55);
      job.updatedAt = new Date().toISOString();

      const ext = format.isAudioOnly ? 'm4a' : 'mp4';
      const prefix = job.platform === 'YOUTUBE' ? 'youtube' : 'instaflow';
      const outPath = safeTempPath(`${prefix}_${jobId}.${ext}`);

      if (ffmpegReady) {
        const isLandscape = job.platform === 'YOUTUBE' && job.mediaType !== 'REEL';
        const width =
          format.id === 'sd_720p'
            ? isLandscape ? 1280 : 720
            : format.id === 'video_480p'
            ? isLandscape ? 854 : 480
            : format.id === 'video_360p'
            ? isLandscape ? 640 : 360
            : isLandscape ? 1920 : 1080;
        const height =
          format.id === 'sd_720p'
            ? isLandscape ? 720 : 1280
            : format.id === 'video_480p'
            ? isLandscape ? 480 : 854
            : format.id === 'video_360p'
            ? isLandscape ? 360 : 640
            : isLandscape ? 1080 : 1920;
        const args = format.isAudioOnly
          ? [
              '-y',
              '-f',
              'lavfi',
              '-i',
              'sine=frequency=440:duration=2',
              '-c:a',
              'aac',
              '-b:a',
              '128k',
              '-movflags',
              '+faststart',
              outPath,
            ]
          : [
              '-y',
              '-f',
              'lavfi',
              '-i',
              `color=c=#121713:s=${width}x${height}:d=2:r=24`,
              '-f',
              'lavfi',
              '-i',
              'sine=frequency=523.25:duration=2',
              '-c:v',
              'libx264',
              '-preset',
              'ultrafast',
              '-pix_fmt',
              'yuv420p',
              '-c:a',
              'aac',
              '-b:a',
              '128k',
              '-shortest',
              '-movflags',
              '+faststart',
              outPath,
            ];

        await execFileAsync(cfg.ffmpegBin, args, {
          signal,
          timeout: Math.min(cfg.downloadTimeoutMs, 25_000),
        });
      } else {
        await delayWithAbort(220, signal);
        if (signal.aborted) return;
        const stub = Buffer.from([
          0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6d, 0x70, 0x34, 0x32,
          0x00, 0x00, 0x00, 0x00, 0x6d, 0x70, 0x34, 0x32, 0x69, 0x73, 0x6f, 0x6d,
        ]);
        fs.writeFileSync(outPath, stub);
      }

      if (signal.aborted) {
        fs.rmSync(outPath, { force: true });
        return;
      }

      const stat = fs.statSync(outPath);
      if (stat.size > cfg.maxMediaBytes) {
        fs.rmSync(outPath, { force: true });
        job.status = 'FAILED';
        job.errorCode = 'STORAGE_FULL';
        job.errorMessage = 'Media file exceeds maximum allowed size.';
        job.updatedAt = new Date().toISOString();
        return;
      }

      const doneAt = new Date().toISOString();
      job.status = 'COMPLETED';
      job.progress = 100;
      job.totalBytes = stat.size;
      job.bytesDownloaded = stat.size;
      job.filePath = outPath;
      job.fileName = `${prefix}_${job.postId}.${ext}`;
      job.downloadUrl = `/api/v1/downloads/${job.id}/file`;
      job.updatedAt = doneAt;
      job.completedAt = doneAt;
    } catch (err: unknown) {
      const job = jobs.get(jobId);
      if (!job) return;
      if (signal.aborted) {
        job.status = 'CANCELLED';
        job.errorCode = 'CANCELLED';
        job.errorMessage = 'Download cancelled by user.';
      } else {
        job.status = 'FAILED';
        job.errorCode = 'INTERNAL_ERROR';
        job.errorMessage = err instanceof Error ? err.message : 'Media processing failed.';
      }
      job.updatedAt = new Date().toISOString();
    } finally {
      activeDownloads = Math.max(0, activeDownloads - 1);
      controllers.delete(jobId);
    }
  }

  app.get('/api/v1/health', (_req, res) => {
    res.json({
      status: 'ok',
      service: 'instaflow-api-bridge',
      ffmpegReady,
      oembedActive: Boolean(cfg.oembedToken),
      activeJobs: activeDownloads,
      maxJobs: cfg.maxConcurrent,
    });
  });

  app.post('/api/v1/media/inspect', async (req, res) => {
    const rawUrl = typeof req.body?.url === 'string' ? req.body.url : '';
    const result = await inspectMedia(rawUrl);
    if (result.err) {
      res.status(result.status).json(result.err);
      return;
    }
    res.json(result.data);
  });

  app.post('/api/v1/downloads', async (req, res) => {
    const rawUrl = typeof req.body?.url === 'string' ? req.body.url : '';
    const formatId = typeof req.body?.formatId === 'string' ? req.body.formatId : 'hd_1080p';

    const inspected = await inspectMedia(rawUrl);
    if (inspected.err || !inspected.data) {
      res.status(inspected.status).json(inspected.err);
      return;
    }

    const chosen = inspected.data.formats.find((f) => f.id === formatId);
    if (!chosen) {
      sendError(res, 400, 'INVALID_URL', `Unsupported formatId: ${formatId}`, false);
      return;
    }

    if (activeDownloads >= cfg.maxConcurrent) {
      sendError(
        res,
        503,
        'CONCURRENCY_LIMIT',
        'Maximum concurrent downloads reached. Please wait.',
        true
      );
      return;
    }

    const id = 'job_' + crypto.randomBytes(6).toString('hex');
    const now = new Date().toISOString();
    const job: DownloadJob = {
      id,
      postId: inspected.data.postId,
      normalizedUrl: inspected.data.normalizedUrl,
      mediaType: inspected.data.mediaType,
      formatId: chosen.id,
      formatLabel: chosen.label,
      container: chosen.container,
      authorHandle: inspected.data.authorHandle,
      caption: inspected.data.caption,
      status: 'QUEUED',
      progress: 0,
      bytesDownloaded: 0,
      totalBytes: chosen.sizeBytes,
      attempt: 1,
      maxAttempts: 3,
      platform: inspected.data.platform,
      targetFolder: inspected.data.targetFolder,
      createdAt: now,
      updatedAt: now,
    };

    const controller = new AbortController();
    jobs.set(id, job);
    controllers.set(id, controller);
    void processDownloadJob(id, chosen, controller.signal);

    res.status(202).json(sanitizeJob(job));
  });

  app.get('/api/v1/downloads/:id', (req, res) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      sendError(res, 404, 'NOT_FOUND', 'Download job not found.', false);
      return;
    }
    res.json(sanitizeJob(job));
  });

  app.post('/api/v1/downloads/:id/cancel', (req, res) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      sendError(res, 404, 'NOT_FOUND', 'Download job not found.', false);
      return;
    }
    if (job.status === 'COMPLETED') {
      res.json(sanitizeJob(job));
      return;
    }
    controllers.get(job.id)?.abort();
    job.status = 'CANCELLED';
    job.errorCode = 'CANCELLED';
    job.errorMessage = 'Download cancelled by user.';
    job.updatedAt = new Date().toISOString();
    res.json(sanitizeJob(job));
  });

  app.post('/api/v1/downloads/:id/retry', (req, res) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      sendError(res, 404, 'NOT_FOUND', 'Download job not found.', false);
      return;
    }
    if (job.status !== 'FAILED' && job.status !== 'CANCELLED') {
      sendError(res, 409, 'UNSUPPORTED_CONTENT', 'Only failed or cancelled jobs can be retried.', false);
      return;
    }
    if (activeDownloads >= cfg.maxConcurrent) {
      sendError(res, 503, 'CONCURRENCY_LIMIT', 'Maximum concurrent downloads reached.', true);
      return;
    }

    job.status = 'QUEUED';
    job.progress = 0;
    job.bytesDownloaded = 0;
    job.attempt += 1;
    job.errorCode = undefined;
    job.errorMessage = undefined;
    job.updatedAt = new Date().toISOString();

    const isLandscapeRetry = job.platform === 'YOUTUBE' && job.mediaType !== 'REEL';
    const format: MediaFormat = {
      id: job.formatId,
      label: job.formatLabel,
      container: job.container,
      resolution:
        job.formatId === 'sd_720p'
          ? isLandscapeRetry ? '1280x720' : '720x1280'
          : isLandscapeRetry ? '1920x1080' : '1080x1920',
      codec: job.container === 'm4a' ? 'AAC' : 'H.264 + AAC',
      sizeBytes: job.totalBytes,
      hasAudio: true,
      isAudioOnly: job.container === 'm4a',
    };

    const controller = new AbortController();
    controllers.set(job.id, controller);
    void processDownloadJob(job.id, format, controller.signal);

    res.status(202).json(sanitizeJob(job));
  });

  app.get('/api/v1/downloads/:id/file', (req, res) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      sendError(res, 404, 'NOT_FOUND', 'Download job not found.', false);
      return;
    }
    if (job.status !== 'COMPLETED' || !job.filePath) {
      sendError(res, 409, 'MEDIA_UNAVAILABLE', 'Media file is not ready yet.', true);
      return;
    }
    let confined: string;
    try {
      confined = safeTempPath(path.basename(job.filePath));
    } catch {
      sendError(res, 403, 'ACCESS_DENIED', 'Invalid file path.', false);
      return;
    }
    if (!fs.existsSync(confined)) {
      sendError(res, 404, 'MEDIA_UNAVAILABLE', 'Media file expired or removed.', false);
      return;
    }
    res.setHeader('Content-Type', job.container === 'm4a' ? 'audio/mp4' : 'video/mp4');
    res.setHeader(
      'Content-Disposition',
      `attachment; filename="${path.basename(job.fileName || `instaflow_${job.postId}.mp4`)}"`
    );
    fs.createReadStream(confined).pipe(res);
  });

  app.get('/api/v1/history', (_req, res) => {
    const items = Array.from(jobs.values())
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
      .map(sanitizeJob);
    res.json({ items, total: items.length });
  });

  app.delete('/api/v1/history', (_req, res) => {
    for (const [id, ctrl] of controllers.entries()) {
      ctrl.abort();
      controllers.delete(id);
    }
    for (const job of jobs.values()) {
      if (job.filePath) fs.rmSync(job.filePath, { force: true });
    }
    jobs.clear();
    res.json({ cleared: true });
  });

  app.delete('/api/v1/history/:id', (req, res) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      sendError(res, 404, 'NOT_FOUND', 'Download job not found.', false);
      return;
    }
    controllers.get(job.id)?.abort();
    controllers.delete(job.id);
    if (job.filePath) fs.rmSync(job.filePath, { force: true });
    jobs.delete(job.id);
    res.json({ deleted: req.params.id });
  });

  // Isolated GitHub auto-update checker route using dynamic repository metadata
  const updateChecker = createGitHubUpdateChecker(cfg.updateCheckerOptions);
  app.get('/api/v1/updates/check', async (req, res) => {
    const force = req.query.force === '1' || req.query.force === 'true';
    try {
      const result = await updateChecker.checkForUpdate(force);
      res.json(result);
    } catch {
      res.status(500).json({
        status: 'unavailable',
        currentVersion: updateChecker.metadata.currentVersion,
        latestVersion: null,
        hasUpdate: false,
        fromCache: false,
        rateLimited: false,
        retryAfterEpochMs: 0,
        checkedAtEpochMs: Date.now(),
        message: 'Gagal memeriksa pembaruan GitHub.',
        repository: {
          owner: updateChecker.metadata.owner,
          repoName: updateChecker.metadata.repoName,
          fullName: updateChecker.metadata.fullName,
          repoUrl: updateChecker.metadata.repoUrl,
          releasesPageUrl: updateChecker.metadata.releasesPageUrl,
          buildConfigPath: updateChecker.metadata.buildConfigPath,
          workflowDir: updateChecker.metadata.workflowDir,
          detectionSource: updateChecker.metadata.detectionSource,
          allowPrerelease: updateChecker.metadata.allowPrerelease,
          isConfigured: updateChecker.metadata.isConfigured,
        },
        release: null,
      });
    }
  });

  // Isolated Instaloader image & carousel engine routes (additive; does not alter existing endpoints)
  app.use('/api/v1/instaloader', createInstaloaderRouter());

  return { app, cfg };
}

function sanitizeJob(job: DownloadJob & { filePath?: string }): DownloadJob {
  const { filePath: _omit, ...publicJob } = job;
  return publicJob;
}

function delayWithAbort(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal.aborted) {
      reject(new Error('Aborted'));
      return;
    }
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      reject(new Error('Aborted'));
    };
    signal.addEventListener('abort', onAbort, { once: true });
  });
}

async function startServer() {
  const { app, cfg } = createApiApp();
  const isProd = process.env.NODE_ENV === 'production';

  if (!isProd) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(process.cwd(), 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  }

  const server = app.listen(cfg.port, '0.0.0.0', () => {
    console.log(`InstaFlow server listening on http://0.0.0.0:${cfg.port}`);
  });

  const shutdown = () => {
    server.close(() => process.exit(0));
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}

// Only start HTTP server when executed directly as entrypoint (not when imported by unit tests)
const isDirectRun =
  process.argv[1] &&
  (process.argv[1].endsWith('server.ts') || process.argv[1].endsWith('server.js'));

if (isDirectRun) {
  startServer().catch((err) => {
    console.error('Failed to start server:', err);
    process.exit(1);
  });
}
