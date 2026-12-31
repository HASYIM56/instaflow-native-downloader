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
  etagSource: 'latest_release' | null;
  rateLimitResetEpochMs: number;
  release: UpdateReleasePayload | null;
  allowPrerelease: boolean;
  checkedVersion: string;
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
  retryDelayMs?: number;
  fetchImpl?: typeof fetch;
  clockMs?: () => number;
  assetSuffixes?: string[];
}

const DEFAULT_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000;
const DEFAULT_RATE_LIMIT_BACKOFF_MS = 15 * 60 * 1000;
const MAX_RATE_LIMIT_BACKOFF_MS = 60 * 60 * 1000;
const RELEASES_PAGE_SIZE = 100;
const TAGS_PAGE_SIZE = 30;
const MAX_RELEASE_PAGES = 10;
const MAX_TRANSIENT_RETRIES = 1;
const TRANSIENT_HTTP_STATUSES = new Set([502, 503, 504]);
const NEXT_LINK_RE = /<([^>]+)>;\s*rel="next"/i;

export function createGitHubUpdateChecker(options?: GitHubUpdateCheckerOptions) {
  const apiBase = (options?.apiBaseUrl ?? 'https://api.github.com').replace(/\/+$/, '');
  const checkIntervalMs = options?.checkIntervalMs ?? DEFAULT_CHECK_INTERVAL_MS;
  const timeoutMs = options?.timeoutMs ?? 10_000;
  const retryDelayMs = options?.retryDelayMs ?? 250;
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

  function evaluate(
    release: UpdateReleasePayload | null,
    fromCache: boolean,
    checkedAtEpochMs: number
  ): UpdateCheckResponse | null {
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

    if (!release) return null;

    const remote = parseSemanticVersion(release.tagName);
    if (!remote || ((release.isPrerelease || remote.preRelease.length > 0) && !metadata.allowPrerelease)) {
      return null;
    }

    const hasUpdate = compareSemanticVersions(remote, current) > 0;
    const normalizedCurrent = metadata.currentVersion.trim().replace(/^[vV](?=\d)/, '');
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
        : `Aplikasi sudah versi terbaru (v${normalizedCurrent}).`,
      repository: repoSummary(),
      release: hasUpdate ? release : null,
    };
  }

  async function fetchWithRetry(url: string, etag: string | null): Promise<Response> {
    let attempt = 0;
    while (true) {
      try {
        const resp = await fetchFn(url, {
          headers: buildHeaders(etag),
          signal: AbortSignal.timeout(timeoutMs),
        });
        if (TRANSIENT_HTTP_STATUSES.has(resp.status) && attempt < MAX_TRANSIENT_RETRIES) {
          attempt++;
          if (retryDelayMs > 0) {
            await new Promise((resolve) => setTimeout(resolve, retryDelayMs));
          }
          continue;
        }
        return resp;
      } catch (err) {
        if (attempt >= MAX_TRANSIENT_RETRIES) throw err;
        attempt++;
        if (retryDelayMs > 0) {
          await new Promise((resolve) => setTimeout(resolve, retryDelayMs));
        }
      }
    }
  }

  function parseNextLinkUrl(linkHeader: string | null): string | null {
    if (!linkHeader) return null;
    const match = NEXT_LINK_RE.exec(linkHeader);
    if (!match) return null;
    const candidate = match[1].trim();
    return candidate.toLowerCase().startsWith(apiBase.toLowerCase()) ? candidate : null;
  }

  function makeUnavailable(
    now: number,
    message: string,
    rateLimited = false,
    retryAfterEpochMs = 0
  ): UpdateCheckResponse {
    return {
      status: 'unavailable',
      currentVersion: metadata.currentVersion,
      latestVersion: null,
      hasUpdate: false,
      fromCache: false,
      rateLimited,
      retryAfterEpochMs,
      checkedAtEpochMs: now,
      message,
      repository: repoSummary(),
      release: null,
    };
  }

  async function fetchBestFromNetwork(existingEtag: string | null): Promise<
    | { kind: 'not_modified' }
    | { kind: 'ok'; release: UpdateReleasePayload; etag: string | null; etagSource: 'latest_release' | null }
    | { kind: 'rate_limited'; retryAfterEpochMs: number }
    | { kind: 'error'; reason: string }
  > {
    const baseRepo = `${apiBase}/repos/${metadata.owner}/${metadata.repoName}`;
    let primaryFailure: string | null = null;
    let sawPrerelease = false;

    try {
      const resp = await fetchWithRetry(`${baseRepo}/releases/latest`, existingEtag);
      if (resp.status === 304) return { kind: 'not_modified' };
      if (isRateLimited(resp)) {
        return { kind: 'rate_limited', retryAfterEpochMs: parseRetryAfterMs(resp, nowFn()) };
      }
      if (resp.ok) {
        const text = await resp.text();
        let dto: RawGitHubRelease | null = null;
        if (text.trim()) {
          try {
            dto = JSON.parse(text) as RawGitHubRelease;
          } catch {
            dto = null;
          }
        }
        if (!dto || typeof dto !== 'object' || Array.isArray(dto)) {
          primaryFailure = 'Respons metadata rilis GitHub kosong atau tidak valid.';
        } else if (!dto.draft) {
          const mapped = mapRelease(dto);
          if (mapped) {
            return {
              kind: 'ok',
              release: mapped.info,
              etag: resp.headers.get('etag'),
              etagSource: 'latest_release',
            };
          }
          const parsedTag = typeof dto.tag_name === 'string' ? parseSemanticVersion(dto.tag_name) : null;
          if (dto.prerelease || (parsedTag && parsedTag.preRelease.length > 0)) {
            sawPrerelease = true;
          } else {
            primaryFailure = 'Format tag rilis GitHub tidak valid.';
          }
        }
      } else if (resp.status !== 404) {
        return { kind: 'error', reason: `Gagal memeriksa rilis GitHub (HTTP ${resp.status}).` };
      }
    } catch {
      return { kind: 'error', reason: 'Tidak dapat terhubung ke GitHub API. Periksa koneksi internet Anda.' };
    }

    // Fallback 1: Scan /releases (up to 10 pages, per_page=100)
    let releasesFailure: string | null = null;
    let nextUrl: string | null = `${baseRepo}/releases?per_page=${RELEASES_PAGE_SIZE}`;
    const visitedUrls = new Set<string>();
    let pages = 0;
    while (nextUrl && pages < MAX_RELEASE_PAGES) {
      if (visitedUrls.has(nextUrl)) break;
      visitedUrls.add(nextUrl);
      pages++;
      try {
        const resp = await fetchWithRetry(nextUrl, null);
        if (isRateLimited(resp)) {
          return { kind: 'rate_limited', retryAfterEpochMs: parseRetryAfterMs(resp, nowFn()) };
        }
        if (!resp.ok) {
          if (resp.status !== 404) {
            releasesFailure = `Rilis tidak tersedia (HTTP ${resp.status}).`;
          }
          break;
        }
        const text = await resp.text();
        let list: unknown;
        try {
          list = text.trim() ? JSON.parse(text) : null;
        } catch {
          list = null;
        }
        if (!Array.isArray(list)) {
          releasesFailure = 'Format daftar rilis GitHub tidak valid.';
          break;
        }
        let best: { semVer: SemanticVersion; info: UpdateReleasePayload } | null = null;
        for (const item of list as RawGitHubRelease[]) {
          if (!item || item.draft) continue;
          const parsedTag = typeof item.tag_name === 'string' ? parseSemanticVersion(item.tag_name) : null;
          if ((item.prerelease || (parsedTag && parsedTag.preRelease.length > 0)) && !metadata.allowPrerelease) {
            sawPrerelease = true;
            continue;
          }
          const mapped = mapRelease(item);
          if (!mapped) continue;
          if (!best || compareSemanticVersions(mapped.semVer, best.semVer) > 0) {
            best = mapped;
          }
        }
        if (best) {
          return { kind: 'ok', release: best.info, etag: null, etagSource: null };
        }
        nextUrl = parseNextLinkUrl(resp.headers.get('link'));
      } catch {
        releasesFailure = 'Koneksi ke daftar rilis GitHub gagal.';
        break;
      }
    }

    // Fallback 2: Scan /tags
    try {
      const resp = await fetchWithRetry(`${baseRepo}/tags?per_page=${TAGS_PAGE_SIZE}`, null);
      if (isRateLimited(resp)) {
        return { kind: 'rate_limited', retryAfterEpochMs: parseRetryAfterMs(resp, nowFn()) };
      }
      if (!resp.ok) {
        return {
          kind: 'error',
          reason: releasesFailure || primaryFailure || `Tag versi tidak tersedia (HTTP ${resp.status}).`,
        };
      }
      const text = await resp.text();
      let tags: unknown;
      try {
        tags = text.trim() ? JSON.parse(text) : null;
      } catch {
        tags = null;
      }
      if (!Array.isArray(tags)) {
        return {
          kind: 'error',
          reason: releasesFailure || primaryFailure || 'Format daftar tag GitHub tidak valid.',
        };
      }
      let best: { semVer: SemanticVersion; rawTag: string } | null = null;
      for (const tag of tags as RawGitHubTag[]) {
        if (!tag?.name) continue;
        const semVer = parseSemanticVersion(tag.name);
        if (!semVer) continue;
        if (semVer.preRelease.length > 0 && !metadata.allowPrerelease) {
          sawPrerelease = true;
          continue;
        }
        if (!best || compareSemanticVersions(semVer, best.semVer) > 0) {
          best = { semVer, rawTag: tag.name.trim() };
        }
      }
      if (!best) {
        return {
          kind: 'error',
          reason:
            releasesFailure ||
            primaryFailure ||
            (sawPrerelease && !metadata.allowPrerelease
              ? 'Belum ada rilis stabil di repositori GitHub (hanya build prarilis).'
              : 'Belum ada rilis atau tag versi valid di repositori GitHub.'),
        };
      }
      const displayTag = `v${best.semVer.major}.${best.semVer.minor}.${best.semVer.patch}${
        best.semVer.preRelease.length > 0 ? `-${best.semVer.preRelease.join('.')}` : ''
      }`;
      return {
        kind: 'ok',
        etag: null,
        etagSource: null,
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
      return {
        kind: 'error',
        reason: releasesFailure || primaryFailure || 'Koneksi ke daftar tag GitHub gagal.',
      };
    }
  }

  async function runCheck(force: boolean): Promise<UpdateCheckResponse> {
    const now = nowFn();
    if (!metadata.isConfigured) {
      return makeUnavailable(now, 'Metadata repositori GitHub belum tersedia pada lingkungan ini.');
    }
    if (!parseSemanticVersion(metadata.currentVersion)) {
      return makeUnavailable(now, `Versi aplikasi lokal tidak valid: ${metadata.currentVersion}`);
    }

    const cachePolicyMatches =
      cache !== null &&
      cache.allowPrerelease === metadata.allowPrerelease &&
      cache.checkedVersion === metadata.currentVersion;

    if (cache && cache.rateLimitResetEpochMs > now) {
      const evaluated = cachePolicyMatches ? evaluate(cache.release, true, cache.checkedAtEpochMs) : null;
      if (evaluated?.hasUpdate) return evaluated;
      return makeUnavailable(
        cache.checkedAtEpochMs || now,
        'Batas permintaan GitHub API tercapai. Silakan coba lagi nanti.',
        true,
        cache.rateLimitResetEpochMs
      );
    }

    if (
      !force &&
      cachePolicyMatches &&
      cache &&
      cache.release &&
      cache.checkedAtEpochMs <= now &&
      now - cache.checkedAtEpochMs < checkIntervalMs
    ) {
      const evaluated = evaluate(cache.release, true, cache.checkedAtEpochMs);
      if (evaluated) return evaluated;
    }

    const usableEtag =
      !force &&
      cachePolicyMatches &&
      cache?.release &&
      cache.etag &&
      cache.etagSource === 'latest_release'
        ? cache.etag
        : null;

    let outcome = await fetchBestFromNetwork(usableEtag);
    if (outcome.kind === 'not_modified') {
      const evaluated = cachePolicyMatches ? evaluate(cache?.release ?? null, true, now) : null;
      if (evaluated && cache) {
        cache = {
          ...cache,
          checkedAtEpochMs: now,
          rateLimitResetEpochMs: 0,
        };
        return evaluated;
      }
      outcome = await fetchBestFromNetwork(null);
    }

    if (outcome.kind === 'ok') {
      const evaluated = evaluate(outcome.release, false, now);
      if (!evaluated) {
        return makeUnavailable(now, 'Belum ada rilis versi valid yang terverifikasi di repositori GitHub.');
      }
      const saveEtag = outcome.etagSource === 'latest_release' && outcome.etag ? outcome.etag : null;
      cache = {
        checkedAtEpochMs: now,
        etag: saveEtag,
        etagSource: saveEtag ? 'latest_release' : null,
        rateLimitResetEpochMs: 0,
        release: outcome.release,
        allowPrerelease: metadata.allowPrerelease,
        checkedVersion: metadata.currentVersion,
      };
      return evaluated;
    }
    if (outcome.kind === 'not_modified') {
      return makeUnavailable(now, 'Respons GitHub tidak memuat metadata rilis untuk diverifikasi.');
    }
    if (outcome.kind === 'rate_limited') {
      cache = {
        checkedAtEpochMs: cache?.checkedAtEpochMs ?? 0,
        etag: cache?.etag ?? null,
        etagSource: cache?.etagSource ?? null,
        rateLimitResetEpochMs: outcome.retryAfterEpochMs,
        release: cache?.release ?? null,
        allowPrerelease: cache?.allowPrerelease ?? metadata.allowPrerelease,
        checkedVersion: cache?.checkedVersion ?? metadata.currentVersion,
      };
      const evaluated = cachePolicyMatches ? evaluate(cache.release, true, cache.checkedAtEpochMs) : null;
      if (evaluated?.hasUpdate) return evaluated;
      return makeUnavailable(
        cache.checkedAtEpochMs || now,
        'Batas permintaan GitHub API tercapai. Silakan coba lagi nanti.',
        true,
        outcome.retryAfterEpochMs
      );
    }

    if (cachePolicyMatches && cache?.release) {
      const evaluated = evaluate(cache.release, true, cache.checkedAtEpochMs);
      if (evaluated?.hasUpdate) return evaluated;
    }
    return makeUnavailable(now, outcome.reason);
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
