import crypto from 'node:crypto';
import { execFile, spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { promisify } from 'node:util';
import express, { type Request, type Response, type Router } from 'express';
import { parseAndValidateInstagramUrl } from '../src/utils/instagramUrl.ts';

const execFileAsync = promisify(execFile);

export interface InstaloaderPostItem {
  index: number;
  isVideo: boolean;
  displayUrl: string;
  videoUrl?: string | null;
  extension: string;
  mimeType: string;
}

export interface InstaloaderPostMetadata {
  ok?: boolean;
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
  items: InstaloaderPostItem[];
}

export interface InstaloaderSavedFile {
  index?: number;
  fileName: string;
  filePath?: string;
  kind: 'image' | 'caption' | 'metadata';
  mimeType: string;
  sizeBytes: number;
  sha256?: string;
  skippedDuplicate?: boolean;
  downloadUrl?: string;
}

export interface InstaloaderJobRecord {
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
  files: InstaloaderSavedFile[];
  errorCode?: string;
  errorMessage?: string;
  retryable?: boolean;
  createdAt: string;
  updatedAt: string;
  completedAt?: string;
}

export interface InstaloaderStatusInfo {
  available: boolean;
  engineId: string;
  pythonPath: string | null;
  venvDir: string;
  instaloaderVersion: string | null;
  installScript: string;
  message: string;
}

export interface InstaloaderBridgeResponse {
  ok: boolean;
  errorCode?: string;
  message?: string;
  retryable?: boolean;
  [key: string]: unknown;
}

export interface InstaloaderBridgeRunner {
  getStatus(): Promise<InstaloaderStatusInfo>;
  inspect(url: string, maxItems: number): Promise<InstaloaderBridgeResponse>;
  download(params: {
    jobId: string;
    url: string;
    workDir: string;
    options: {
      indices?: number[];
      saveCaption: boolean;
      saveMetadata: boolean;
      skipDuplicates: boolean;
      skipVideos: boolean;
      maxItems: number;
    };
    signal: AbortSignal;
    onProgress: (event: Record<string, unknown>) => void;
  }): Promise<InstaloaderBridgeResponse>;
}

export interface InstaloaderEngineConfig {
  repoRoot?: string;
  workDir?: string;
  pythonOverride?: string;
  maxItems?: number;
  maxConcurrent?: number;
  timeoutMs?: number;
  bridgeRunner?: InstaloaderBridgeRunner;
}

export function resolveInstaloaderPython(repoRoot: string, pythonOverride?: string): {
  pythonPath: string | null;
  venvDir: string;
} {
  const venvDir = path.resolve(process.env.INSTALOADER_VENV_DIR || path.join(repoRoot, '.venv-instaloader'));
  if (pythonOverride?.trim()) {
    const explicit = pythonOverride.trim();
    return { pythonPath: fs.existsSync(explicit) ? explicit : null, venvDir };
  }

  const candidates = [
    process.env.INSTALOADER_PYTHON?.trim(),
    path.join(venvDir, 'bin', 'python'),
    path.join(venvDir, 'Scripts', 'python.exe'),
  ].filter((c): c is string => Boolean(c));

  for (const candidate of candidates) {
    if (fs.existsSync(candidate)) {
      return { pythonPath: candidate, venvDir };
    }
  }
  return { pythonPath: null, venvDir };
}

function createSubprocessBridgeRunner(
  repoRoot: string,
  workDir: string,
  timeoutMs: number,
  pythonOverride?: string
): InstaloaderBridgeRunner {
  const bridgeScript = path.join(repoRoot, 'tools', 'instaloader_bridge.py');
  const installScript = 'tools/install_instaloader.sh';

  async function probeStatus(): Promise<InstaloaderStatusInfo> {
    const resolved = resolveInstaloaderPython(repoRoot, pythonOverride);
    const probes: string[] = [];
    if (resolved.pythonPath) {
      probes.push(resolved.pythonPath);
    } else if (!pythonOverride?.trim()) {
      probes.push('python3', 'python');
    }

    if (probes.length === 0) {
      return {
        available: false,
        engineId: 'hasyim56-instaloader-v1',
        pythonPath: null,
        venvDir: resolved.venvDir,
        instaloaderVersion: null,
        installScript,
        message: `Isolated Instaloader virtualenv not found. Run 'bash ${installScript}' to install Instaloader.`,
      };
    }

    let lastDetail = '';
    for (const candidate of probes) {
      try {
        const { stdout } = await execFileAsync(
          candidate,
          ['-c', 'import json, instaloader; print(json.dumps({"version": instaloader.__version__}))'],
          { timeout: 10_000 }
        );
        const parsed = JSON.parse(stdout.trim()) as { version?: string };
        return {
          available: true,
          engineId: 'hasyim56-instaloader-v1',
          pythonPath: candidate,
          venvDir: resolved.venvDir,
          instaloaderVersion: parsed.version || 'installed',
          installScript,
          message: `Instaloader ${parsed.version || ''} is ready (${candidate}).`,
        };
      } catch (err) {
        lastDetail = err instanceof Error ? err.message : 'import instaloader failed';
      }
    }

    return {
      available: false,
      engineId: 'hasyim56-instaloader-v1',
      pythonPath: resolved.pythonPath,
      venvDir: resolved.venvDir,
      instaloaderVersion: null,
      installScript,
      message: resolved.pythonPath
        ? `Instaloader is unavailable in ${resolved.pythonPath}: ${lastDetail}. Run 'bash ${installScript}'.`
        : `Isolated Instaloader virtualenv not found and system Python has no instaloader module. Run 'bash ${installScript}'.`,
    };
  }

  return {
    getStatus: probeStatus,

    async inspect(url: string, maxItems: number): Promise<InstaloaderBridgeResponse> {
      const status = await probeStatus();
      if (!status.available || !status.pythonPath) {
        return {
          ok: false,
          errorCode: 'INSTALOADER_UNAVAILABLE',
          message: status.message,
          retryable: false,
        };
      }

      return new Promise<InstaloaderBridgeResponse>((resolve) => {
        const child = spawn(status.pythonPath!, [bridgeScript], {
          stdio: ['pipe', 'pipe', 'pipe'],
        });
        let stdout = '';
        let stderr = '';
        const timer = setTimeout(() => {
          child.kill('SIGTERM');
          resolve({
            ok: false,
            errorCode: 'TIMEOUT',
            message: 'Instaloader metadata inspection timed out.',
            retryable: true,
          });
        }, timeoutMs);

        child.stdout.on('data', (chunk) => {
          stdout += chunk.toString();
        });
        child.stderr.on('data', (chunk) => {
          stderr += chunk.toString();
        });
        child.on('error', (err) => {
          clearTimeout(timer);
          resolve({
            ok: false,
            errorCode: 'INSTALOADER_UNAVAILABLE',
            message: err.message,
            retryable: false,
          });
        });
        child.on('close', () => {
          clearTimeout(timer);
          const lastLine = stdout
            .split('\n')
            .map((l) => l.trim())
            .filter(Boolean)
            .pop();
          if (!lastLine) {
            resolve({
              ok: false,
              errorCode: 'INTERNAL_ERROR',
              message: stderr.trim() || 'Empty response from Instaloader bridge.',
              retryable: true,
            });
            return;
          }
          try {
            resolve(JSON.parse(lastLine) as InstaloaderBridgeResponse);
          } catch {
            resolve({
              ok: false,
              errorCode: 'INTERNAL_ERROR',
              message: 'Invalid JSON returned by Instaloader bridge.',
              retryable: true,
            });
          }
        });

        child.stdin.write(
          JSON.stringify({
            action: 'inspect',
            url,
            workDir,
            maxItems,
          })
        );
        child.stdin.end();
      });
    },

    async download({ jobId, url, workDir: targetWorkDir, options, signal, onProgress }) {
      const status = await probeStatus();
      if (!status.available || !status.pythonPath) {
        return {
          ok: false,
          errorCode: 'INSTALOADER_UNAVAILABLE',
          message: status.message,
          retryable: false,
        };
      }

      return new Promise<InstaloaderBridgeResponse>((resolve) => {
        if (signal.aborted) {
          resolve({ ok: false, errorCode: 'CANCELLED', message: 'Image download cancelled.', retryable: false });
          return;
        }

        const child = spawn(status.pythonPath!, [bridgeScript], {
          stdio: ['pipe', 'pipe', 'pipe'],
        });
        let buffer = '';
        let stderr = '';
        let resultObj: InstaloaderBridgeResponse | null = null;
        let settled = false;

        const finish = (payload: InstaloaderBridgeResponse) => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          signal.removeEventListener('abort', onAbort);
          resolve(payload);
        };

        const onAbort = () => {
          child.kill('SIGTERM');
          finish({ ok: false, errorCode: 'CANCELLED', message: 'Image download cancelled by user.', retryable: false });
        };
        signal.addEventListener('abort', onAbort, { once: true });

        const timer = setTimeout(() => {
          child.kill('SIGTERM');
          finish({
            ok: false,
            errorCode: 'TIMEOUT',
            message: 'Instaloader image download timed out.',
            retryable: true,
          });
        }, timeoutMs);

        child.stdout.on('data', (chunk) => {
          buffer += chunk.toString();
          const lines = buffer.split('\n');
          buffer = lines.pop() ?? '';
          for (const rawLine of lines) {
            const line = rawLine.trim();
            if (!line) continue;
            try {
              const parsed = JSON.parse(line) as { event?: string; data?: Record<string, unknown> };
              if (parsed.event === 'progress' && parsed.data) {
                onProgress(parsed.data);
              } else if (parsed.event === 'result' && parsed.data) {
                resultObj = parsed.data as InstaloaderBridgeResponse;
              } else {
                resultObj = parsed as unknown as InstaloaderBridgeResponse;
              }
            } catch {
              // Ignore non-JSON stderr-like chatter on stdout
            }
          }
        });

        child.stderr.on('data', (chunk) => {
          stderr += chunk.toString();
        });

        child.on('error', (err) => {
          finish({
            ok: false,
            errorCode: 'INSTALOADER_UNAVAILABLE',
            message: err.message,
            retryable: false,
          });
        });

        child.on('close', () => {
          if (resultObj) {
            finish(resultObj);
            return;
          }
          finish({
            ok: false,
            errorCode: signal.aborted ? 'CANCELLED' : 'INTERNAL_ERROR',
            message: stderr.trim() || 'Instaloader bridge exited without a result.',
            retryable: !signal.aborted,
          });
        });

        child.stdin.write(
          JSON.stringify({
            action: 'download',
            jobId,
            url,
            workDir: targetWorkDir,
            options,
          })
        );
        child.stdin.end();
      });
    },
  };
}

function errorStatusCode(code?: string): number {
  switch (code) {
    case 'INVALID_URL':
    case 'INVALID_ARGUMENT':
      return 400;
    case 'ACCESS_DENIED':
      return 403;
    case 'MEDIA_UNAVAILABLE':
    case 'NOT_FOUND':
      return 404;
    case 'RATE_LIMITED':
      return 429;
    case 'INSTALOADER_UNAVAILABLE':
    case 'CONCURRENCY_LIMIT':
      return 503;
    case 'TIMEOUT':
      return 504;
    default:
      return 502;
  }
}

export function createInstaloaderRouter(config: InstaloaderEngineConfig = {}): Router {
  const repoRoot = path.resolve(config.repoRoot || process.cwd());
  const workDir = path.resolve(
    config.workDir || process.env.INSTALOADER_WORK_DIR || path.join('/tmp', 'instaflow-instaloader')
  );
  const maxItems = Math.max(1, Math.min(100, Number(config.maxItems || process.env.INSTALOADER_MAX_ITEMS || 25)));
  const maxConcurrent = Math.max(1, Math.min(8, Number(config.maxConcurrent || 2)));
  const timeoutMs = Math.max(5_000, Number(config.timeoutMs || 120_000));

  fs.mkdirSync(workDir, { recursive: true });

  const runner =
    config.bridgeRunner || createSubprocessBridgeRunner(repoRoot, workDir, timeoutMs, config.pythonOverride);

  const router = express.Router();
  const jobs = new Map<string, InstaloaderJobRecord>();
  const jobFilePaths = new Map<string, Map<string, { filePath: string; mimeType: string }>>();
  const controllers = new Map<string, AbortController>();
  let activeCount = 0;

  function sanitizeIndices(raw: unknown): number[] | undefined {
    if (!Array.isArray(raw)) return undefined;
    const nums = raw
      .map((v) => Number(v))
      .filter((n) => Number.isInteger(n) && n >= 1 && n <= maxItems);
    return nums.length > 0 ? Array.from(new Set(nums)).sort((a, b) => a - b) : undefined;
  }

  function safeMimeFromName(fileName: string, fallback?: string): string {
    const ext = path.extname(fileName).toLowerCase();
    if (ext === '.png') return 'image/png';
    if (ext === '.webp') return 'image/webp';
    if (ext === '.jpg' || ext === '.jpeg') return 'image/jpeg';
    if (ext === '.txt') return 'text/plain; charset=utf-8';
    if (ext === '.json') return 'application/json; charset=utf-8';
    return fallback || 'application/octet-stream';
  }

  function safeFileInsideWorkDir(candidate: string): string | null {
    if (!candidate) return null;
    const resolved = path.resolve(candidate);
    if (!resolved.startsWith(workDir + path.sep)) return null;
    return resolved;
  }

  async function runDownloadJob(jobId: string, signal: AbortSignal) {
    activeCount += 1;
    try {
      const job = jobs.get(jobId);
      if (!job || signal.aborted) return;

      job.status = 'FETCHING';
      job.progress = 5;
      job.updatedAt = new Date().toISOString();

      const res = await runner.download({
        jobId,
        url: job.normalizedUrl,
        workDir,
        options: {
          indices: job.selectedIndices,
          saveCaption: job.saveCaption,
          saveMetadata: job.saveMetadata,
          skipDuplicates: job.skipDuplicates,
          skipVideos: job.skipVideos,
          maxItems,
        },
        signal,
        onProgress: (ev) => {
          const current = jobs.get(jobId);
          if (!current || signal.aborted) return;
          const stage = String(ev.stage || '').toUpperCase();
          if (stage === 'DOWNLOADING') current.status = 'DOWNLOADING';
          else if (stage === 'FETCHING') current.status = 'FETCHING';
          if (typeof ev.progress === 'number') {
            current.progress = Math.max(current.progress, Math.min(99, ev.progress));
          }
          if (typeof ev.completedItems === 'number') current.completedItems = ev.completedItems;
          if (typeof ev.totalItems === 'number') current.totalItems = ev.totalItems;
          if (typeof ev.bytesDownloaded === 'number') current.bytesDownloaded = ev.bytesDownloaded;
          current.updatedAt = new Date().toISOString();
        },
      });

      const current = jobs.get(jobId);
      if (!current) return;

      if (signal.aborted || res.errorCode === 'CANCELLED') {
        current.status = 'CANCELLED';
        current.errorCode = 'CANCELLED';
        current.errorMessage = String(res.message || 'Image download cancelled by user.');
        current.retryable = true;
        current.updatedAt = new Date().toISOString();
        return;
      }

      if (!res.ok) {
        current.status = 'FAILED';
        current.errorCode = String(res.errorCode || 'INTERNAL_ERROR');
        current.errorMessage = String(res.message || 'Instaloader download failed.');
        current.retryable = Boolean(res.retryable ?? true);
        current.updatedAt = new Date().toISOString();
        return;
      }

      const rawFiles = Array.isArray(res.files) ? (res.files as Array<Record<string, unknown>>) : [];
      const fileMap = new Map<string, { filePath: string; mimeType: string }>();
      const publicFiles: InstaloaderSavedFile[] = [];

      for (const f of rawFiles) {
        const baseName = path.basename(String(f.fileName || ''));
        const filePath = safeFileInsideWorkDir(String(f.filePath || ''));
        if (!baseName || !filePath) continue;
        let actualSize = 0;
        try {
          const stat = fs.statSync(filePath);
          if (!stat.isFile() || stat.size <= 0) continue;
          actualSize = stat.size;
        } catch {
          continue;
        }
        const mimeType = safeMimeFromName(baseName, typeof f.mimeType === 'string' ? f.mimeType : undefined);
        fileMap.set(baseName, { filePath, mimeType });
        publicFiles.push({
          index: typeof f.index === 'number' ? f.index : undefined,
          fileName: baseName,
          kind: (f.kind === 'caption' || f.kind === 'metadata' ? f.kind : 'image'),
          mimeType,
          sizeBytes: actualSize,
          sha256: typeof f.sha256 === 'string' ? f.sha256 : undefined,
          skippedDuplicate: Boolean(f.skippedDuplicate),
          downloadUrl: `/api/v1/instaloader/downloads/${encodeURIComponent(jobId)}/files/${encodeURIComponent(baseName)}`,
        });
      }

      const verifiedImageFiles = publicFiles.filter((p) => p.kind === 'image');
      if (verifiedImageFiles.length === 0) {
        current.status = 'FAILED';
        current.errorCode = 'OUTPUT_INVALID';
        current.errorMessage = 'Instaloader completed without producing any valid image files on disk.';
        current.retryable = true;
        current.updatedAt = new Date().toISOString();
        return;
      }

      jobFilePaths.set(jobId, fileMap);
      const doneAt = new Date().toISOString();
      current.status = 'COMPLETED';
      current.progress = 100;
      current.mediaType =
        res.mediaType === 'CAROUSEL' || res.mediaType === 'REEL' || res.mediaType === 'VIDEO'
          ? res.mediaType
          : 'POST';
      current.isCarousel = Boolean(res.isCarousel);
      current.authorHandle = String(res.authorHandle || current.authorHandle);
      current.ownerUsername = String(res.ownerUsername || current.ownerUsername);
      current.caption = String(res.caption || current.caption);
      current.completedItems = verifiedImageFiles.length;
      current.totalItems = verifiedImageFiles.length;
      current.skippedDuplicates = Number(res.skippedDuplicates || 0);
      current.bytesDownloaded = Number(res.totalBytes || 0);
      current.files = publicFiles;
      current.errorCode = undefined;
      current.errorMessage = undefined;
      current.retryable = false;
      current.updatedAt = doneAt;
      current.completedAt = doneAt;
    } catch (err) {
      const current = jobs.get(jobId);
      if (current) {
        current.status = signal.aborted ? 'CANCELLED' : 'FAILED';
        current.errorCode = signal.aborted ? 'CANCELLED' : 'INTERNAL_ERROR';
        current.errorMessage = err instanceof Error ? err.message : 'Unexpected Instaloader error.';
        current.retryable = true;
        current.updatedAt = new Date().toISOString();
      }
    } finally {
      activeCount = Math.max(0, activeCount - 1);
      controllers.delete(jobId);
    }
  }

  router.get('/status', async (_req: Request, res: Response) => {
    const status = await runner.getStatus();
    res.json({
      ...status,
      activeJobs: activeCount,
      maxJobs: maxConcurrent,
      maxItems,
    });
  });

  router.post('/inspect', async (req: Request, res: Response) => {
    const rawUrl = typeof req.body?.url === 'string' ? req.body.url : '';
    const check = parseAndValidateInstagramUrl(rawUrl);
    if (!check.ok) {
      res.status(400).json({ code: 'INVALID_URL', message: check.error, retryable: false });
      return;
    }

    const result = await runner.inspect(check.value.normalizedUrl, maxItems);
    if (!result.ok) {
      res.status(errorStatusCode(String(result.errorCode || ''))).json({
        code: result.errorCode || 'INTERNAL_ERROR',
        message: result.message || 'Instaloader inspection failed.',
        retryable: Boolean(result.retryable),
      });
      return;
    }
    res.json(result);
  });

  router.post('/downloads', async (req: Request, res: Response) => {
    const rawUrl = typeof req.body?.url === 'string' ? req.body.url : '';
    const check = parseAndValidateInstagramUrl(rawUrl);
    if (!check.ok) {
      res.status(400).json({ code: 'INVALID_URL', message: check.error, retryable: false });
      return;
    }

    if (activeCount >= maxConcurrent) {
      res.status(503).json({
        code: 'CONCURRENCY_LIMIT',
        message: 'Maximum concurrent Instaloader image downloads reached. Please wait.',
        retryable: true,
      });
      return;
    }

    const id = 'igimg_' + crypto.randomBytes(6).toString('hex');
    const now = new Date().toISOString();
    const job: InstaloaderJobRecord = {
      id,
      shortcode: check.value.postId,
      normalizedUrl: check.value.normalizedUrl,
      mediaType: check.value.mediaType,
      isCarousel: false,
      authorHandle: '@instagram',
      ownerUsername: 'instagram',
      caption: '',
      targetFolder: 'InstaFlow_Images',
      status: 'QUEUED',
      progress: 0,
      completedItems: 0,
      totalItems: 0,
      skippedDuplicates: 0,
      bytesDownloaded: 0,
      selectedIndices: sanitizeIndices(req.body?.indices),
      saveCaption: req.body?.saveCaption !== false,
      saveMetadata: req.body?.saveMetadata !== false,
      skipDuplicates: req.body?.skipDuplicates !== false,
      skipVideos: req.body?.skipVideos !== false,
      files: [],
      createdAt: now,
      updatedAt: now,
    };

    const controller = new AbortController();
    jobs.set(id, job);
    controllers.set(id, controller);
    void runDownloadJob(id, controller.signal);

    res.status(202).json(job);
  });

  router.get('/downloads/:id', (req: Request, res: Response) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      res.status(404).json({ code: 'NOT_FOUND', message: 'Instaloader job not found.', retryable: false });
      return;
    }
    res.json(job);
  });

  router.post('/downloads/:id/cancel', (req: Request, res: Response) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      res.status(404).json({ code: 'NOT_FOUND', message: 'Instaloader job not found.', retryable: false });
      return;
    }
    if (job.status === 'COMPLETED') {
      res.json(job);
      return;
    }
    controllers.get(job.id)?.abort();
    job.status = 'CANCELLED';
    job.errorCode = 'CANCELLED';
    job.errorMessage = 'Image download cancelled by user.';
    job.retryable = true;
    job.updatedAt = new Date().toISOString();
    res.json(job);
  });

  router.post('/downloads/:id/retry', (req: Request, res: Response) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      res.status(404).json({ code: 'NOT_FOUND', message: 'Instaloader job not found.', retryable: false });
      return;
    }
    if (job.status !== 'FAILED' && job.status !== 'CANCELLED') {
      res.status(409).json({
        code: 'INVALID_ARGUMENT',
        message: 'Only failed or cancelled Instaloader jobs can be retried.',
        retryable: false,
      });
      return;
    }
    if (activeCount >= maxConcurrent) {
      res.status(503).json({
        code: 'CONCURRENCY_LIMIT',
        message: 'Maximum concurrent Instaloader image downloads reached.',
        retryable: true,
      });
      return;
    }

    job.status = 'QUEUED';
    job.progress = 0;
    job.completedItems = 0;
    job.errorCode = undefined;
    job.errorMessage = undefined;
    job.updatedAt = new Date().toISOString();

    const controller = new AbortController();
    controllers.set(job.id, controller);
    void runDownloadJob(job.id, controller.signal);

    res.status(202).json(job);
  });

  router.get('/downloads/:id/files/:fileName', (req: Request, res: Response) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      res.status(404).json({ code: 'NOT_FOUND', message: 'Instaloader job not found.', retryable: false });
      return;
    }
    const requestedName = path.basename(req.params.fileName);
    const fileEntry = jobFilePaths.get(job.id)?.get(requestedName);
    if (!fileEntry) {
      res.status(404).json({ code: 'MEDIA_UNAVAILABLE', message: 'File not found for this job.', retryable: false });
      return;
    }
    const confined = safeFileInsideWorkDir(fileEntry.filePath);
    if (!confined || !fs.existsSync(confined)) {
      res.status(404).json({ code: 'MEDIA_UNAVAILABLE', message: 'Stored file expired or missing.', retryable: false });
      return;
    }
    res.setHeader('Content-Type', fileEntry.mimeType);
    res.setHeader('Content-Disposition', `attachment; filename="${requestedName}"`);
    fs.createReadStream(confined).pipe(res);
  });

  router.get('/history', (_req: Request, res: Response) => {
    const items = Array.from(jobs.values()).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
    res.json({ items, total: items.length });
  });

  router.delete('/history/:id', (req: Request, res: Response) => {
    const job = jobs.get(req.params.id);
    if (!job) {
      res.status(404).json({ code: 'NOT_FOUND', message: 'Instaloader job not found.', retryable: false });
      return;
    }
    controllers.get(job.id)?.abort();
    controllers.delete(job.id);
    const fileMap = jobFilePaths.get(job.id);
    if (fileMap) {
      for (const entry of fileMap.values()) {
        const confined = safeFileInsideWorkDir(entry.filePath);
        if (confined) fs.rmSync(confined, { force: true });
      }
      jobFilePaths.delete(job.id);
    }
    jobs.delete(job.id);
    res.json({ deleted: req.params.id });
  });

  router.delete('/history', (_req: Request, res: Response) => {
    for (const [id, ctrl] of controllers.entries()) {
      ctrl.abort();
      controllers.delete(id);
    }
    for (const fileMap of jobFilePaths.values()) {
      for (const entry of fileMap.values()) {
        const confined = safeFileInsideWorkDir(entry.filePath);
        if (confined) fs.rmSync(confined, { force: true });
      }
    }
    jobFilePaths.clear();
    jobs.clear();
    res.json({ cleared: true });
  });

  return router;
}
