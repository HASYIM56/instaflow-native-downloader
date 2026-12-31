import { ArrowDownToLine, ExternalLink, X } from 'lucide-react';

export interface WebUpdateReleaseInfo {
  tagName: string;
  normalizedVersion: string;
  displayTag: string;
  title: string;
  description: string;
  publishedAt: string | null;
  htmlUrl: string;
  isPrerelease: boolean;
  assets: Array<{
    name: string;
    downloadUrl: string;
    sizeBytes: number;
    contentType: string;
  }>;
  source: 'release' | 'tag';
}

interface UpdateBannerProps {
  release: WebUpdateReleaseInfo;
  onDismiss: () => void;
}

function formatBytes(bytes: number): string {
  if (bytes <= 0) return '0 B';
  const mb = bytes / (1024 * 1024);
  return mb >= 1 ? `${mb.toFixed(1)} MB` : `${Math.round(bytes / 1024)} KB`;
}

export function UpdateBanner({ release, onDismiss }: UpdateBannerProps) {
  const primaryAsset =
    release.assets.find((a) => a.name.toLowerCase() === 'instaflow_universal_release.apk') ??
    release.assets.find((a) => a.name.toLowerCase() === 'instaflow_release.apk') ??
    release.assets.find((a) => a.name.toLowerCase() === 'debug.apk') ??
    release.assets.find((a) => a.name.toLowerCase().endsWith('.apk')) ??
    release.assets[0];
  const showTitle =
    release.title.trim() &&
    release.title.trim().toLowerCase() !== release.displayTag.toLowerCase() &&
    release.title.trim().toLowerCase() !== `rilis ${release.displayTag}`.toLowerCase();

  return (
    <div
      role="status"
      data-testid="update-notification-banner"
      className="veloris-spotlight max-w-5xl mx-auto mt-4 rounded-[22px] bg-[var(--surface-charcoal)] border border-[var(--border-medium)] p-4 shadow-sm"
    >
      <div className="flex items-start gap-3">
        <div className="w-9 h-9 rounded-xl bg-[var(--surface-elevated)] border border-[var(--border-sage)] flex items-center justify-center shrink-0 text-[var(--accent-sage)]">
          <ArrowDownToLine className="w-4 h-4" />
        </div>

        <div className="min-w-0 flex-1 space-y-1">
          <p className="font-display text-sm font-semibold text-[var(--text-primary)] leading-snug">
            Versi update baru tersedia: {release.displayTag}
          </p>
          {(showTitle || (primaryAsset && primaryAsset.sizeBytes > 0)) && (
            <p className="text-[11px] font-mono-tabular text-[var(--text-secondary)] truncate">
              {showTitle ? release.title : ''}
              {showTitle && primaryAsset && primaryAsset.sizeBytes > 0 ? ' · ' : ''}
              {primaryAsset && primaryAsset.sizeBytes > 0
                ? `${primaryAsset.name} (${formatBytes(primaryAsset.sizeBytes)})`
                : ''}
            </p>
          )}
          {release.description && (
            <p className="text-xs text-[var(--text-secondary)] line-clamp-2">
              {release.description}
            </p>
          )}

          <div className="pt-1.5 flex flex-wrap items-center gap-3">
            <a
              href={release.htmlUrl}
              target="_blank"
              rel="noreferrer"
              className="min-h-[34px] px-3.5 py-1.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] font-display text-xs font-semibold inline-flex items-center gap-1.5 hover:opacity-90 whitespace-nowrap"
            >
              <span>Lihat Pembaruan</span>
              <ExternalLink className="w-3.5 h-3.5" />
            </a>
            {release.publishedAt && (
              <span className="text-[11px] font-mono-tabular text-[var(--text-muted)]">
                {release.publishedAt.slice(0, 10)}
              </span>
            )}
          </div>
        </div>

        <button
          type="button"
          onClick={onDismiss}
          aria-label="Tutup notifikasi pembaruan"
          className="w-8 h-8 rounded-full inline-flex items-center justify-center text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--surface-elevated)] transition shrink-0 cursor-pointer"
        >
          <X className="w-4 h-4" />
        </button>
      </div>
    </div>
  );
}
