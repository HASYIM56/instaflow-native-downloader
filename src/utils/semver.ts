export interface SemanticVersion {
  major: number;
  minor: number;
  patch: number;
  preRelease: string[];
  buildMetadata: string | null;
}

const SEMVER_RE =
  /^[vV]?(\d+)\.(\d+)(?:\.(\d+)(?:\.([A-Za-z][0-9A-Za-z-]*))?)?(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?(?:\+([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?$/;

export function normalizeVersionTag(raw: string | null | undefined): string {
  if (!raw) return '';
  const trimmed = raw.trim();
  if (/^[vV]\d/.test(trimmed)) {
    return trimmed.slice(1);
  }
  return trimmed;
}

export function parseSemanticVersion(raw: string | null | undefined): SemanticVersion | null {
  if (!raw) return null;
  const match = SEMVER_RE.exec(raw.trim());
  if (!match) return null;
  const major = Number.parseInt(match[1], 10);
  const minor = Number.parseInt(match[2], 10);
  const patch = match[3] ? Number.parseInt(match[3], 10) : 0;
  if (!Number.isSafeInteger(major) || !Number.isSafeInteger(minor) || !Number.isSafeInteger(patch)) {
    return null;
  }
  const vendorSuffix = match[4] || null;
  const preRelease = match[5] ? match[5].split('.') : [];
  if (preRelease.some((part) => !part)) return null;
  const metaSuffix = match[6] || null;
  const buildMetadata = [vendorSuffix, metaSuffix].filter(Boolean).join('.') || null;
  return {
    major,
    minor,
    patch,
    preRelease,
    buildMetadata,
  };
}

export function formatCanonicalVersion(ver: SemanticVersion): string {
  const core = `${ver.major}.${ver.minor}.${ver.patch}`;
  const pre = ver.preRelease.length > 0 ? `-${ver.preRelease.join('.')}` : '';
  const build = ver.buildMetadata ? `+${ver.buildMetadata}` : '';
  return `${core}${pre}${build}`;
}

export function formatDisplayTag(rawOrVer: string | SemanticVersion | null | undefined): string | null {
  const parsed = typeof rawOrVer === 'string' || !rawOrVer ? parseSemanticVersion(rawOrVer) : rawOrVer;
  if (!parsed) return null;
  const core = `${parsed.major}.${parsed.minor}.${parsed.patch}`;
  const pre = parsed.preRelease.length > 0 ? `-${parsed.preRelease.join('.')}` : '';
  return `v${core}${pre}`;
}

export function compareSemanticVersions(a: SemanticVersion, b: SemanticVersion): number {
  if (a.major !== b.major) return a.major - b.major;
  if (a.minor !== b.minor) return a.minor - b.minor;
  if (a.patch !== b.patch) return a.patch - b.patch;

  const aPre = a.preRelease.length > 0;
  const bPre = b.preRelease.length > 0;
  if (!aPre && !bPre) return 0;
  if (!aPre) return 1;
  if (!bPre) return -1;

  const len = Math.min(a.preRelease.length, b.preRelease.length);
  for (let i = 0; i < len; i++) {
    const left = a.preRelease[i];
    const right = b.preRelease[i];
    if (left === right) continue;
    const leftIsNum = /^\d+$/.test(left);
    const rightIsNum = /^\d+$/.test(right);
    if (leftIsNum && rightIsNum) {
      const normL = left.replace(/^0+/, '') || '0';
      const normR = right.replace(/^0+/, '') || '0';
      if (normL.length !== normR.length) return normL.length - normR.length;
      if (normL !== normR) return normL < normR ? -1 : 1;
      continue;
    }
    if (leftIsNum) return -1;
    if (rightIsNum) return 1;
    return left < right ? -1 : 1;
  }
  return a.preRelease.length - b.preRelease.length;
}

export function isNewerVersion(
  remoteTag: string | null | undefined,
  localVersion: string | null | undefined,
  allowPrerelease = false
): boolean {
  const remote = parseSemanticVersion(remoteTag);
  const local = parseSemanticVersion(localVersion);
  if (!remote || !local) return false;
  if (remote.preRelease.length > 0 && !allowPrerelease) return false;
  return compareSemanticVersions(remote, local) > 0;
}
