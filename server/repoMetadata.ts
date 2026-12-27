import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';

export interface ProjectRepositoryMetadata {
  owner: string;
  repoName: string;
  fullName: string;
  repoUrl: string;
  releasesPageUrl: string;
  buildConfigPath: string;
  workflowDir: string;
  currentVersion: string;
  allowPrerelease: boolean;
  detectionSource: 'env' | 'git' | 'package_json' | 'docs_workflows' | 'unconfigured';
  isConfigured: boolean;
}

const GITHUB_URL_RE =
  /^(?:https?:\/\/github\.com\/|git@github\.com:|ssh:\/\/git@github\.com\/)([A-Za-z0-9_.-]+)\/([A-Za-z0-9_.-]+?)(?:\.git)?\/?$/i;
const BARE_SLUG_RE = /^([A-Za-z0-9_.-]+)\/([A-Za-z0-9_.-]+?)(?:\.git)?$/;
const RELEASE_URL_RE =
  /https:\/\/github\.com\/([A-Za-z0-9_.-]+)\/([A-Za-z0-9_.-]+)\/releases/gi;

export function parseGitHubRepoSpec(raw: string | null | undefined): { owner: string; repoName: string } | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  const urlMatch = GITHUB_URL_RE.exec(trimmed);
  if (urlMatch) {
    return { owner: urlMatch[1], repoName: urlMatch[2] };
  }
  const bareMatch = BARE_SLUG_RE.exec(trimmed);
  if (bareMatch) {
    return { owner: bareMatch[1], repoName: bareMatch[2] };
  }
  return null;
}

function readGitRemoteOrigin(rootDir: string): string | null {
  try {
    const out = execFileSync('git', ['-C', rootDir, 'remote', 'get-url', 'origin'], {
      encoding: 'utf8',
      timeout: 3000,
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
    return out || null;
  } catch {
    return null;
  }
}

function readPackageJsonMetadata(rootDir: string): { repoSpec: string | null; version: string | null } {
  try {
    const pkgPath = path.join(rootDir, 'package.json');
    if (!fs.existsSync(pkgPath)) return { repoSpec: null, version: null };
    const parsed = JSON.parse(fs.readFileSync(pkgPath, 'utf8')) as {
      repository?: string | { url?: string };
      version?: string;
    };
    const repoSpec =
      typeof parsed.repository === 'string'
        ? parsed.repository
        : typeof parsed.repository?.url === 'string'
        ? parsed.repository.url
        : null;
    const version =
      typeof parsed.version === 'string' && parsed.version.trim() && parsed.version.trim() !== '0.0.0'
        ? parsed.version.trim()
        : null;
    return { repoSpec, version };
  } catch {
    return { repoSpec: null, version: null };
  }
}

function detectMostFrequentReleaseRepo(rootDir: string): string | null {
  const counts = new Map<string, number>();
  const recordText = (content: string) => {
    RELEASE_URL_RE.lastIndex = 0;
    let match: RegExpExecArray | null;
    while ((match = RELEASE_URL_RE.exec(content)) !== null) {
      const slug = `${match[1]}/${match[2]}`;
      counts.set(slug, (counts.get(slug) ?? 0) + 1);
    }
  };

  try {
    const readmePath = path.join(rootDir, 'README.md');
    if (fs.existsSync(readmePath)) {
      recordText(fs.readFileSync(readmePath, 'utf8'));
    }
    const wfDir = path.join(rootDir, '.github', 'workflows');
    if (fs.existsSync(wfDir) && fs.statSync(wfDir).isDirectory()) {
      for (const name of fs.readdirSync(wfDir)) {
        if (name.endsWith('.yml') || name.endsWith('.yaml')) {
          recordText(fs.readFileSync(path.join(wfDir, name), 'utf8'));
        }
      }
    }
  } catch {
    // Non-fatal fallback
  }

  let bestSlug: string | null = null;
  let bestCount = 0;
  for (const [slug, count] of counts.entries()) {
    if (count > bestCount) {
      bestSlug = slug;
      bestCount = count;
    }
  }
  return bestSlug;
}

function detectAndroidBuildVersion(rootDir: string): { versionName: string | null; buildConfigPath: string } {
  const candidates = [
    path.join('android-app', 'app', 'build.gradle.kts'),
    path.join('app', 'build.gradle.kts'),
    path.join('android-app', 'app', 'build.gradle'),
  ];
  for (const rel of candidates) {
    const full = path.join(rootDir, rel);
    if (!fs.existsSync(full)) continue;
    try {
      const content = fs.readFileSync(full, 'utf8');
      const m = /versionName\s*=\s*"([^"]+)"/.exec(content) || /versionName\s+"([^"]+)"/.exec(content);
      return {
        versionName: m?.[1]?.trim() || null,
        buildConfigPath: rel.replace(/\\/g, '/'),
      };
    } catch {
      return { versionName: null, buildConfigPath: rel.replace(/\\/g, '/') };
    }
  }
  return { versionName: null, buildConfigPath: '' };
}

export function resolveRepositoryMetadata(options?: {
  rootDir?: string;
  env?: NodeJS.ProcessEnv;
}): ProjectRepositoryMetadata {
  const rootDir = options?.rootDir ?? process.cwd();
  const env = options?.env ?? process.env;

  const pkgMeta = readPackageJsonMetadata(rootDir);
  const androidMeta = detectAndroidBuildVersion(rootDir);
  const workflowsRel = fs.existsSync(path.join(rootDir, '.github', 'workflows'))
    ? '.github/workflows'
    : '';

  const envSpec = parseGitHubRepoSpec(env.GITHUB_REPOSITORY || env.APP_GITHUB_REPO);
  const gitSpec = !envSpec ? parseGitHubRepoSpec(readGitRemoteOrigin(rootDir)) : null;
  const pkgSpec = !envSpec && !gitSpec ? parseGitHubRepoSpec(pkgMeta.repoSpec) : null;
  const docsSpec =
    !envSpec && !gitSpec && !pkgSpec
      ? parseGitHubRepoSpec(detectMostFrequentReleaseRepo(rootDir))
      : null;

  const chosen = envSpec ?? gitSpec ?? pkgSpec ?? docsSpec;
  const detectionSource: ProjectRepositoryMetadata['detectionSource'] = envSpec
    ? 'env'
    : gitSpec
    ? 'git'
    : pkgSpec
    ? 'package_json'
    : docsSpec
    ? 'docs_workflows'
    : 'unconfigured';

  const owner = chosen?.owner ?? '';
  const repoName = chosen?.repoName ?? '';
  const fullName = owner && repoName ? `${owner}/${repoName}` : '';
  const repoUrl = fullName ? `https://github.com/${fullName}` : '';
  const releasesPageUrl = repoUrl ? `${repoUrl}/releases` : '';
  const currentVersion =
    (env.APP_VERSION || '').trim() ||
    androidMeta.versionName ||
    pkgMeta.version ||
    '0.0.0';
  const allowPrerelease = (env.ALLOW_PRERELEASE_UPDATES || '').trim().toLowerCase() === 'true';

  return {
    owner,
    repoName,
    fullName,
    repoUrl,
    releasesPageUrl,
    buildConfigPath: androidMeta.buildConfigPath,
    workflowDir: workflowsRel,
    currentVersion,
    allowPrerelease,
    detectionSource,
    isConfigured: Boolean(owner && repoName),
  };
}
