import {
  compareSemanticVersions,
  formatCanonicalVersion,
  parseSemanticVersion,
  type SemanticVersion,
} from '../src/utils/semver.ts';
import { resolveRepositoryMetadata, type ProjectRepositoryMetadata } from './repoMetadata.ts';

export interface UpdateAssetPayload {
  name: string;
  downloadUrl: string;
  sizeBytes: number;
  contentType: string;
}

export interface UpdateReleasePayload {
  tagName: string;
  normalizedVersion: string;
  displayTag: string;
  title: string;
  description: string;
  publishedAt: string | null;
  htmlUrl: string;
  isPrerelease: boolean;
  assets: UpdateAssetPayload[];
  source: 'release' | 'tag';
}

export interface UpdateCheckResponse {
  status: 'update_available' | 'up_to_date' | 'unavailable';
  currentVersion: string;
  latestVersion: string | null;
  hasUpdate: boolean;
  fromCache: boolean;
  rateLimited: boolean;
  retryAfterEpochMs: number;
  checkedAtEpochMs: number;
  message: string;
  repository: {
    owner: string;
    repoName: string;
    fullName: string;
    repoUrl: string;
    releasesPageUrl: string;
    buildConfigPath: string;
    workflowDir: string;
    detectionSource: ProjectRepositoryMetadata['detectionSource'];
    allowPrerelease: boolean;
    isConfigured: boolean;
  };
  release: UpdateReleasePayload | null;
}

interface RawGitHubAsset {
  name?: string;
  size?: number;
  content_type?: string;
  browser_download_url?: string;
}

interface RawGitHubRelease {
  tag_name?: string;
  name?: string | null;
  body?: string | null;
  draft?: boolean;
  prerelease?: boolean;
  published_at?: string | null;
  html_url?: string;
  assets?: RawGitHubAsset[];
}

interface RawGitHubTag {
  name?: string;
}

interface CacheEntry {
  checkedAtEpochMs: number;
  etag: string | null;
  rateLimitResetEpochMs: number;
  release: UpdateReleasePayload | null;
}

export function summarizeReleaseMarkdown(
  rawBody: string | null | undefined,
  assets: UpdateAssetPayload[] = [],
  maxLength = 180
): string {
  if (rawBody && rawBody.trim()) {
    const cleaned = rawBody
      .replace(/<!--[\s\S]*?-->/g, '')
      .split(/\r?\n/)
      .map((line) => line.trim())
      .filter(
        (line) =>
          line.length > 0 &&
          !line.startsWith('[![') &&
          !line.startsWith('![') &&
          !line.startsWith('#') &&
          !line.startsWith('---')
      )
      .map((line) =>
        line
          .replace(/^[-*]\s+/, '')
          .replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
          .replace(/[*_`]+/g, '')
          .replace(/\s+/g, ' ')
          .trim()
      )
      .filter((line) => line.length > 0 && !line.toLowerCase().startsWith('sha-256'));

    const joined = cleaned.slice(0, 2).join(' · ');
    if (joined) {
      return joined.length > maxLength ? `${joined.slice(0, maxLength - 1).trimEnd()}…` : joined;
    }
  }
  const primary = assets[0];
  return primary
    ? `Tersedia aset pembaruan ${primary.name}.`
    : 'Lihat halaman rilis GitHub untuk detail perubahan terbaru.';
}

export interface GitHubUpdateCheckerOptions {
  metadata?: ProjectRepositoryMetadata;
  apiBaseUrl?: string;
  checkIntervalMs?: number;
  timeoutMs?: number;
  fetchImpl?: typeof fetch;
  clockMs?: () => number;
  assetSuffixes?: string[];
}

const DEFAULT_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000;
const DEFAULT_RATE_LIMIT_BACKOFF_MS = 15 * 60 * 1000;
const MAX_RATE_LIMIT_BACKOFF_MS = 60 * 60 * 1000;

export function createGitHubUpdateChecker(options?: GitHubUpdateCheckerOptions) {
  const apiBase = (options?.apiBaseUrl ?? 'https://api.github.com').replace(/\/+$/, '');
  const checkIntervalMs = options?.checkIntervalMs ?? DEFAULT_CHECK_INTERVAL_MS;
  const timeoutMs = options?.timeoutMs ?? 10_000;
  const fetchFn = options?.fetchImpl ?? fetch;
  const nowFn = options?.clockMs ?? (() => Date.now());
  const assetSuffixes = options?.assetSuffixes ?? ['.apk'];
  const metadata = options?.metadata ?? resolveRepositoryMetadata();

  let cache: CacheEntry | null = null;
  let inFlight: Promise<UpdateCheckResponse> | null = null;

  function buildHeaders(etag?: string | null): Record<string, string> {
    const headers: Record<string, string> = {
      Accept: 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
      'User-Agent': `${metadata.repoName || 'App'}-UpdateChecker/${metadata.currentVersion}`,
    };
    if (etag) headers['If-None-Match'] = etag;
    return headers;
  }

  function repoSummary() {
    return {
      owner: metadata.owner,
      repoName: metadata.repoName,
      fullName: metadata.fullName,
      repoUrl: metadata.repoUrl,
      releasesPageUrl: metadata.releasesPageUrl,
      buildConfigPath: metadata.buildConfigPath,
      workflowDir: metadata.workflowDir,
      detectionSource: metadata.detectionSource,
      allowPrerelease: metadata.allowPrerelease,
      isConfigured: metadata.isConfigured,
    };
  }

  function mapRelease(dto: RawGitHubRelease): { semVer: SemanticVersion; info: UpdateReleasePayload } | null {
    if (!dto || dto.draft || typeof dto.tag_name !== 'string') return null;
    const semVer = parseSemanticVersion(dto.tag_name);
    if (!semVer) return null;
    const isPre = Boolean(dto.prerelease) || semVer.preRelease.length > 0;
    if (isPre && !metadata.allowPrerelease) return null;

    const assets: UpdateAssetPayload[] = Array.isArray(dto.assets)
      ? dto.assets
          .filter(
            (a) =>
              typeof a?.name === 'string' &&
              typeof a?.browser_download_url === 'string' &&
              a.browser_download_url.startsWith('https://') &&
              assetSuffixes.some((suffix) => a.name!.toLowerCase().endsWith(suffix.toLowerCase()))
          )
          .map((a) => ({
            name: a.name!,
            downloadUrl: a.browser_download_url!,
            sizeBytes: typeof a.size === 'number' && a.size > 0 ? a.size : 0,
            contentType: a.content_type || '',
          }))
      : [];

    const displayTag = `v${semVer.major}.${semVer.minor}.${semVer.patch}${
      semVer.preRelease.length > 0 ? `-${semVer.preRelease.join('.')}` : ''
    }`;
    const safeUrl =
      typeof dto.html_url === 'string' && dto.html_url.startsWith('https://github.com/')
        ? dto.html_url
        : `${metadata.releasesPageUrl}/tag/${dto.tag_name.trim()}`;

    return {
      semVer,
      info: {
        tagName: dto.tag_name.trim(),
        normalizedVersion: formatCanonicalVersion(semVer),
        displayTag,
        title: (dto.name || '').trim() || `Rilis ${displayTag}`,
        description: summarizeReleaseMarkdown(dto.body, assets),
        publishedAt: typeof dto.published_at === 'string' && dto.published_at.trim() ? dto.published_at.trim() : null,
        htmlUrl: safeUrl,
        isPrerelease: isPre,
        assets,
        source: 'release',
      },
    };
  }

  function parseRetryAfterMs(resp: Response, now: number): number {
    const retryHeader = resp.headers.get('retry-after');
    if (retryHeader) {
      const sec = Number(retryHeader);
      if (Number.isFinite(sec) && sec > 0) {
        return now + Math.min(MAX_RATE_LIMIT_BACKOFF_MS, sec * 1000);
      }
    }
    const resetHeader = resp.headers.get('x-ratelimit-reset');
    if (resetHeader) {
      const epochSec = Number(resetHeader);
      if (Number.isFinite(epochSec) && epochSec * 1000 > now) {
        return Math.min(now + MAX_RATE_LIMIT_BACKOFF_MS, epochSec * 1000);
      }
    }
    return now + DEFAULT_RATE_LIMIT_BACKOFF_MS;
  }

  function isRateLimited(resp: Response): boolean {
    if (resp.status === 429) return true;
    return resp.status === 403 && resp.headers.get('x-ratelimit-remaining') === '0';
  }

  function evaluate(release: UpdateReleasePayload | null, fromCache: boolean, checkedAtEpochMs: number): UpdateCheckResponse {
    const current = parseSemanticVersion(metadata.currentVersion);
    if (!current) {
      return {
        status: 'unavailable',
        currentVersion: metadata.currentVersion,
        latestVersion: null,
        hasUpdate: false,
        fromCache,
        rateLimited: false,
        retryAfterEpochMs: 0,
        checkedAtEpochMs,
        message: `Versi aplikasi lokal tidak valid: ${metadata.currentVersion}`,
        repository: repoSummary(),
        release: null,
      };
    }

    if (!release) {
      return {
        status: 'up_to_date',
        currentVersion: metadata.currentVersion,
        latestVersion: null,
        hasUpdate: false,
        fromCache,
        rateLimited: false,
        retryAfterEpochMs: 0,
        checkedAtEpochMs,
        message: `Aplikasi sudah versi terbaru (v${metadata.currentVersion}).`,
        repository: repoSummary(),
        release: null,
      };
    }

    const remote = parseSemanticVersion(release.tagName);
    if (!remote || (remote.preRelease.length > 0 && !metadata.allowPrerelease)) {
      return {
        status: 'up_to_date',
        currentVersion: metadata.currentVersion,
        latestVersion: null,
        hasUpdate: false,
        fromCache,
        rateLimited: false,
        retryAfterEpochMs: 0,
        checkedAtEpochMs,
        message: `Aplikasi sudah versi terbaru (v${metadata.currentVersion}).`,
        repository: repoSummary(),
        release: null,
      };
    }

    const hasUpdate = compareSemanticVersions(remote, current) > 0;
    return {
      status: hasUpdate ? 'update_available' : 'up_to_date',
      currentVersion: metadata.currentVersion,
      latestVersion: release.displayTag,
      hasUpdate,
      fromCache,
      rateLimited: false,
      retryAfterEpochMs: 0,
      checkedAtEpochMs,
      message: hasUpdate
        ? `Versi update baru tersedia: ${release.displayTag}`
        : `Aplikasi sudah versi terbaru (v${metadata.currentVersion}).`,
      repository: repoSummary(),
      release: hasUpdate ? release : null,
    };
  }

  async function fetchBestFromNetwork(existingEtag: string | null): Promise<
    | { kind: 'not_modified' }
    | { kind: 'ok'; release: UpdateReleasePayload | null; etag: string | null }
    | { kind: 'rate_limited'; retryAfterEpochMs: number }
    | { kind: 'error'; reason: string }
  > {
    const baseRepo = `${apiBase}/repos/${metadata.owner}/${metadata.repoName}`;
    try {
      const resp = await fetchFn(`${baseRepo}/releases/latest`, {
        headers: buildHeaders(existingEtag),
        signal: AbortSignal.timeout(timeoutMs),
      });
      if (resp.status === 304) return { kind: 'not_modified' };
      if (isRateLimited(resp)) {
        return { kind: 'rate_limited', retryAfterEpochMs: parseRetryAfterMs(resp, nowFn()) };
      }
      if (resp.ok) {
        const dto = (await resp.json()) as RawGitHubRelease;
        const mapped = mapRelease(dto);
        if (mapped) {
          return { kind: 'ok', release: mapped.info, etag: resp.headers.get('etag') };
        }
      } else if (resp.status !== 404) {
        return { kind: 'error', reason: `Gagal memeriksa rilis GitHub (HTTP ${resp.status}).` };
      }
    } catch {
      return { kind: 'error', reason: 'Tidak dapat terhubung ke GitHub API. Periksa koneksi internet Anda.' };
    }

    // Fallback 1: Scan /releases
    try {
      const resp = await fetchFn(`${baseRepo}/releases?per_page=20`, {
        headers: buildHeaders(null),
        signal: AbortSignal.timeout(timeoutMs),
      });
      if (isRateLimited(resp)) {
        return { kind: 'rate_limited', retryAfterEpochMs: parseRetryAfterMs(resp, nowFn()) };
      }
      if (resp.ok) {
        const list = (await resp.json()) as RawGitHubRelease[];
        if (Array.isArray(list)) {
          let best: { semVer: SemanticVersion; info: UpdateReleasePayload } | null = null;
          for (const item of list) {
            const mapped = mapRelease(item);
            if (!mapped) continue;
            if (!best || compareSemanticVersions(mapped.semVer, best.semVer) > 0) {
              best = mapped;
            }
          }
          if (best) {
            return { kind: 'ok', release: best.info, etag: resp.headers.get('etag') };
          }
        }
      }
    } catch {
      // Proceed to tags fallback
    }

    // Fallback 2: Scan /tags
    try {
      const resp = await fetchFn(`${baseRepo}/tags?per_page=30`, {
        headers: buildHeaders(null),
        signal: AbortSignal.timeout(timeoutMs),
      });
      if (isRateLimited(resp)) {
        return { kind: 'rate_limited', retryAfterEpochMs: parseRetryAfterMs(resp, nowFn()) };
      }
      if (!resp.ok) {
        return { kind: 'error', reason: `Tag versi tidak tersedia (HTTP ${resp.status}).` };
      }
      const tags = (await resp.json()) as RawGitHubTag[];
      if (!Array.isArray(tags)) {
        return { kind: 'error', reason: 'Format daftar tag GitHub tidak valid.' };
      }
      let best: { semVer: SemanticVersion; rawTag: string } | null = null;
      for (const tag of tags) {
        if (!tag?.name) continue;
        const semVer = parseSemanticVersion(tag.name);
        if (!semVer) continue;
        if (semVer.preRelease.length > 0 && !metadata.allowPrerelease) continue;
        if (!best || compareSemanticVersions(semVer, best.semVer) > 0) {
          best = { semVer, rawTag: tag.name.trim() };
        }
      }
      if (!best) {
        return { kind: 'ok', release: null, etag: resp.headers.get('etag') };
      }
      const displayTag = `v${best.semVer.major}.${best.semVer.minor}.${best.semVer.patch}${
        best.semVer.preRelease.length > 0 ? `-${best.semVer.preRelease.join('.')}` : ''
      }`;
      return {
        kind: 'ok',
        etag: resp.headers.get('etag'),
        release: {
          tagName: best.rawTag,
          normalizedVersion: formatCanonicalVersion(best.semVer),
          displayTag,
          title: `Rilis ${displayTag}`,
          description: 'Tag versi terbaru terdeteksi dari repositori GitHub.',
          publishedAt: null,
          htmlUrl: `${metadata.releasesPageUrl}/tag/${best.rawTag}`,
          isPrerelease: best.semVer.preRelease.length > 0,
          assets: [],
          source: 'tag',
        },
      };
    } catch {
      return { kind: 'error', reason: 'Koneksi ke daftar tag GitHub gagal.' };
    }
  }

  async function runCheck(force: boolean): Promise<UpdateCheckResponse> {
    const now = nowFn();
    if (!metadata.isConfigured) {
      return {
        status: 'unavailable',
        currentVersion: metadata.currentVersion,
        latestVersion: null,
        hasUpdate: false,
        fromCache: false,
        rateLimited: false,
        retryAfterEpochMs: 0,
        checkedAtEpochMs: now,
        message: 'Metadata repositori GitHub belum tersedia pada lingkungan ini.',
        repository: repoSummary(),
        release: null,
      };
    }

    if (cache && cache.rateLimitResetEpochMs > now) {
      const evaluated = evaluate(cache.release, true, cache.checkedAtEpochMs);
      if (evaluated.hasUpdate) return evaluated;
      return {
        ...evaluated,
        status: 'unavailable',
        rateLimited: true,
        retryAfterEpochMs: cache.rateLimitResetEpochMs,
        message: 'Batas permintaan GitHub API tercapai. Silakan coba lagi nanti.',
      };
    }

    if (!force && cache && now - cache.checkedAtEpochMs < checkIntervalMs) {
      return evaluate(cache.release, true, cache.checkedAtEpochMs);
    }

    const outcome = await fetchBestFromNetwork(cache?.etag ?? null);
    if (outcome.kind === 'not_modified') {
      cache = {
        checkedAtEpochMs: now,
        etag: cache?.etag ?? null,
        rateLimitResetEpochMs: 0,
        release: cache?.release ?? null,
      };
      return evaluate(cache.release, true, now);
    }
    if (outcome.kind === 'ok') {
      cache = {
        checkedAtEpochMs: now,
        etag: outcome.etag ?? cache?.etag ?? null,
        rateLimitResetEpochMs: 0,
        release: outcome.release,
      };
      return evaluate(outcome.release, false, now);
    }
    if (outcome.kind === 'rate_limited') {
      cache = {
        checkedAtEpochMs: cache?.checkedAtEpochMs ?? now,
        etag: cache?.etag ?? null,
        rateLimitResetEpochMs: outcome.retryAfterEpochMs,
        release: cache?.release ?? null,
      };
      const evaluated = evaluate(cache.release, true, cache.checkedAtEpochMs);
      if (evaluated.hasUpdate) return evaluated;
      return {
        ...evaluated,
        status: 'unavailable',
        rateLimited: true,
        retryAfterEpochMs: outcome.retryAfterEpochMs,
        message: 'Batas permintaan GitHub API tercapai. Silakan coba lagi nanti.',
      };
    }

    if (cache?.release) {
      const evaluated = evaluate(cache.release, true, cache.checkedAtEpochMs);
      if (evaluated.hasUpdate) return evaluated;
    }
    return {
      status: 'unavailable',
      currentVersion: metadata.currentVersion,
      latestVersion: null,
      hasUpdate: false,
      fromCache: Boolean(cache?.release),
      rateLimited: false,
      retryAfterEpochMs: 0,
      checkedAtEpochMs: cache?.checkedAtEpochMs ?? now,
      message: outcome.reason,
      repository: repoSummary(),
      release: null,
    };
  }

  return {
    metadata,
    async checkForUpdate(force = false): Promise<UpdateCheckResponse> {
      if (inFlight && !force) return inFlight;
      const promise = runCheck(force).finally(() => {
        if (inFlight === promise) inFlight = null;
      });
      inFlight = promise;
      return promise;
    },
    getSnapshot() {
      return cache;
    },
    resetCache() {
      cache = null;
    },
  };
}
