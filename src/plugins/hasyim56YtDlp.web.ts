import { WebPlugin } from '@capacitor/core';
import type { DownloadJob, MediaMetadata } from '../types/media';
import {
  HASYIM56_PLUGIN_SIGNATURE,
  type Hasyim56CancelResult,
  type Hasyim56ClearStorageResult,
  type Hasyim56EngineInfo,
  type Hasyim56EnvironmentValidation,
  type Hasyim56InitializeResult,
  type Hasyim56JobEvent,
  type Hasyim56JobStage,
  type Hasyim56StartProcessingOptions,
  type Hasyim56StorageDirectoryResult,
  type Hasyim56YtDlpPlugin,
} from './hasyim56YtDlp';

export class Hasyim56YtDlpWeb extends WebPlugin implements Hasyim56YtDlpPlugin {
  private initialized = false;
  private readonly jobs = new Map<string, Hasyim56JobEvent>();
  private readonly pollTimers = new Map<string, ReturnType<typeof setInterval>>();

  async initialize(): Promise<Hasyim56InitializeResult> {
    this.initialized = true;
    const health = await fetch('/api/v1/health')
      .then((r) => (r.ok ? r.json() : null))
      .catch(() => null);

    return {
      ok: true,
      initialized: true,
      engineId: 'hasyim56-web-bridge-v1',
      pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
      workDir: '/tmp/instaflow-media',
      pythonVersion: 'web-bridge (Android Chaquopy 3.11 on APK)',
      ytDlpVersion: 'bridge',
      ffmpegAvailable: Boolean(health?.ffmpegReady),
    };
  }

  async getEngineInfo(): Promise<Hasyim56EngineInfo> {
    const health = await fetch('/api/v1/health')
      .then((r) => (r.ok ? r.json() : null))
      .catch(() => null);

    return {
      ok: true,
      initialized: this.initialized,
      engineId: 'hasyim56-web-bridge-v1',
      pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
      executionMode: 'web_api_bridge',
      workDir: '/tmp/instaflow-media',
      pythonVersion: 'web-bridge (Android Chaquopy 3.11 on APK)',
      opensslVersion: 'Browser TLS',
      ytDlpAvailable: false,
      ytDlpVersion: null,
      ffmpegAvailable: Boolean(health?.ffmpegReady),
      activeJobs: Number(health?.activeJobs ?? 0),
      maxConcurrentJobs: Number(health?.maxJobs ?? 4),
      safTreeConfigured: false,
    };
  }

  async validateEnvironment(): Promise<Hasyim56EnvironmentValidation> {
    const health = await fetch('/api/v1/health')
      .then((r) => (r.ok ? r.json() : null))
      .catch(() => null);

    return {
      ok: Boolean(health),
      ready: Boolean(health),
      engineId: 'hasyim56-web-bridge-v1',
      pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
      pluginClass: 'Hasyim56YtDlpWeb',
      workDir: '/tmp/instaflow-media',
      storageWritable: true,
      pythonVersion: 'Browser Runtime (Native Chaquopy 3.11 on Android)',
      opensslVersion: 'WebCrypto / TLS',
      platform: 'web',
      ytDlpAvailable: false,
      ytDlpVersion: null,
      certifiAvailable: true,
      ffmpegAvailable: Boolean(health?.ffmpegReady),
      ffmpegLocation: health?.ffmpegReady ? '/usr/bin/ffmpeg' : null,
      safTreeUri: null,
      dependencies: {
        yt_dlp: {
          available: false,
          version: null,
          optional: false,
          note: 'Runs embedded inside Chaquopy Python 3.11 on Android builds; browser preview delegates to Express API bridge.',
        },
        ffmpeg: {
          available: Boolean(health?.ffmpegReady),
          version: health?.ffmpegReady ? 'system' : null,
          optional: true,
          note: 'Available on server bridge; Android APK selects progressive MP4/M4A when ffmpeg binary is not bundled.',
        },
      },
      limitations: [
        'Embedded Chaquopy Python runtime runs natively on Android APK/AAB; browser preview uses Express + FFmpeg API bridge.',
      ],
    };
  }

  async inspectMedia(options: {
    url: string;
  }): Promise<MediaMetadata & { ok: boolean; pluginSignature: string }> {
    const resp = await fetch('/api/v1/media/inspect', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: options.url }),
    });
    if (!resp.ok) {
      const err = await resp.json().catch(() => ({ message: 'Inspection failed' }));
      throw new Error(err?.message || `Inspection failed (${resp.status})`);
    }
    const meta = (await resp.json()) as MediaMetadata;
    return {
      ...meta,
      ok: true,
      pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
    };
  }

  async startProcessing(options: Hasyim56StartProcessingOptions): Promise<Hasyim56JobEvent> {
    const resp = await fetch('/api/v1/downloads', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        url: options.url,
        formatId: options.formatId || 'hd_1080p',
      }),
    });
    if (!resp.ok) {
      const err = await resp.json().catch(() => ({ message: 'Failed to start job' }));
      throw new Error(err?.message || `Failed (${resp.status})`);
    }
    const job = (await resp.json()) as DownloadJob;
    const snap = this.mapServerJob(job);
    this.jobs.set(snap.jobId, snap);
    this.notifyListeners('hasyim56_stage', snap);
    this.notifyListeners('hasyim56_status', snap);
    this.startPolling(snap.jobId);
    return snap;
  }

  async cancelProcessing(options: { jobId: string }): Promise<Hasyim56CancelResult> {
    const timer = this.pollTimers.get(options.jobId);
    if (timer) {
      clearInterval(timer);
      this.pollTimers.delete(options.jobId);
    }
    const resp = await fetch(`/api/v1/downloads/${encodeURIComponent(options.jobId)}/cancel`, {
      method: 'POST',
    });
    if (!resp.ok) {
      return {
        pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
        jobId: options.jobId,
        cancelled: false,
      };
    }
    const job = (await resp.json()) as DownloadJob;
    const snap = this.mapServerJob(job);
    this.jobs.set(snap.jobId, snap);
    this.notifyListeners('hasyim56_status', snap);
    return {
      pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
      jobId: options.jobId,
      cancelled: true,
      snapshot: snap,
    };
  }

  async getJobStatus(options?: {
    jobId?: string;
  }): Promise<Hasyim56JobEvent | { pluginSignature: string; jobs: Hasyim56JobEvent[] }> {
    if (!options?.jobId) {
      return {
        pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
        jobs: Array.from(this.jobs.values()),
      };
    }
    const existing = this.jobs.get(options.jobId);
    if (existing) return existing;
    const resp = await fetch(`/api/v1/downloads/${encodeURIComponent(options.jobId)}`);
    if (!resp.ok) throw new Error(`Job not found: ${options.jobId}`);
    const job = (await resp.json()) as DownloadJob;
    return this.mapServerJob(job);
  }

  async pickStorageDirectory(): Promise<Hasyim56StorageDirectoryResult> {
    return {
      pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
      selected: false,
      treeUri: null,
    };
  }

  async clearStorageDirectory(): Promise<Hasyim56ClearStorageResult> {
    return {
      pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
      cleared: true,
    };
  }

  private startPolling(jobId: string) {
    if (this.pollTimers.has(jobId)) return;
    const timer = setInterval(async () => {
      try {
        const resp = await fetch(`/api/v1/downloads/${encodeURIComponent(jobId)}`);
        if (!resp.ok) return;
        const job = (await resp.json()) as DownloadJob;
        const snap = this.mapServerJob(job);
        this.jobs.set(jobId, snap);
        this.notifyListeners('hasyim56_stage', snap);
        this.notifyListeners('hasyim56_progress', snap);
        if (snap.stage === 'COMPLETED') {
          this.notifyListeners('hasyim56_status', snap);
          this.notifyListeners('hasyim56_result', snap);
          clearInterval(timer);
          this.pollTimers.delete(jobId);
        } else if (snap.stage === 'FAILED') {
          this.notifyListeners('hasyim56_status', snap);
          this.notifyListeners('hasyim56_error', snap);
          clearInterval(timer);
          this.pollTimers.delete(jobId);
        } else if (snap.stage === 'CANCELLED') {
          this.notifyListeners('hasyim56_status', snap);
          clearInterval(timer);
          this.pollTimers.delete(jobId);
        }
      } catch {
        // Ignore transient network errors
      }
    }, 300);
    this.pollTimers.set(jobId, timer);
  }

  private mapServerJob(job: DownloadJob): Hasyim56JobEvent {
    const stageMap: Record<DownloadJob['status'], Hasyim56JobStage> = {
      QUEUED: 'QUEUED',
      FETCHING: 'EXTRACTING',
      PROCESSING: 'DOWNLOADING',
      COMPLETED: 'COMPLETED',
      FAILED: 'FAILED',
      CANCELLED: 'CANCELLED',
    };
    const stage = stageMap[job.status] || 'QUEUED';
    return {
      pluginSignature: HASYIM56_PLUGIN_SIGNATURE,
      jobId: job.id,
      url: job.normalizedUrl,
      formatId: job.formatId,
      stage,
      status: stage,
      progress: job.progress,
      bytesDownloaded: job.bytesDownloaded,
      totalBytes: job.totalBytes,
      message: job.errorMessage || `Stage: ${stage}`,
      outputUri: job.downloadUrl,
      storageMode: 'web_api_bridge',
      fileName: job.fileName,
      errorCode: job.errorCode,
      errorMessage: job.errorMessage,
      updatedAtMs: Date.parse(job.updatedAt) || Date.now(),
    };
  }
}
