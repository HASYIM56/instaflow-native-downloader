import {
  AlertCircle,
  CheckCircle2,
  ClipboardPaste,
  Download,
  Film,
  History,
  Loader2,
  Shield,
  Sliders,
  Sparkles,
  X,
} from 'lucide-react';
import type { DownloadJob, MediaMetadata, MediaPlatform } from '../types/media';
import { formatBytes, formatDuration, formatMediaSize } from '../utils/instagramUrl';
import { PlatformSwitcher } from './PlatformSwitcher';
import { BrandHeadingBanner } from './BrandHeading';

interface HomeViewProps {
  urlInput: string;
  platform: MediaPlatform;
  isInspecting: boolean;
  isStartingDownload: boolean;
  metadata: MediaMetadata | null;
  selectedFormatId: string;
  activeJob: DownloadJob | null;
  errorMessage: string | null;
  autoPreview: boolean;
  onUrlChange: (value: string) => void;
  onPlatformChange: (platform: MediaPlatform) => void;
  onPaste: () => void;
  onInspect: () => void;
  onSelectFormat: (formatId: string) => void;
  onStartDownload: () => void;
  onCancelJob: (jobId: string) => void;
  onRetryJob: (jobId: string) => void;
  onNavigateHistory: () => void;
  instaloaderSlot?: import('react').ReactNode;
}

const SAMPLE_IG_URL = 'https://www.instagram.com/reel/C8xYzDemo01/';
const SAMPLE_YT_URL = 'https://www.youtube.com/watch?v=dQw4w9WgXcQ';

export function HomeView({
  urlInput,
  platform,
  isInspecting,
  isStartingDownload,
  metadata,
  selectedFormatId,
  activeJob,
  errorMessage,
  autoPreview,
  onUrlChange,
  onPlatformChange,
  onPaste,
  onInspect,
  onSelectFormat,
  onStartDownload,
  onCancelJob,
  onRetryJob,
  onNavigateHistory,
  instaloaderSlot,
}: HomeViewProps) {
  const isYouTube = platform === 'YOUTUBE';
  return (
    <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
      {/* Left column: Hero + URL Form + Highlights */}
      <div className="lg:col-span-6 space-y-6">
        <div className="space-y-4">
          <BrandHeadingBanner variant="compact" subtext="Native Downloader" />
          <div className="space-y-2 pt-1">
            <h1 className="font-display text-2xl sm:text-3xl font-semibold tracking-tight text-[var(--text-primary)] text-balance">
              Save your favorite moments.
            </h1>
            <p className="text-sm leading-relaxed text-[var(--text-secondary)] max-w-xl">
              {isYouTube
                ? 'Paste a YouTube video, Shorts, or music link to preview formats and save cleanly to Youtube.'
                : 'Paste an Instagram post, reel, or video link to preview formats and download in your preferred quality.'}
            </p>
          </div>
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            onInspect();
          }}
          className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-5 sm:p-6 space-y-4"
          style={{ boxShadow: 'var(--shadow-card)' }}
        >
          <div className="flex items-center justify-between gap-4">
            <label
              htmlFor="media-url-input"
              className="font-display text-base font-semibold text-[var(--text-primary)]"
            >
              {isYouTube ? 'YouTube Downloader' : 'Instagram Downloader'}
            </label>
            <button
              type="button"
              onClick={() => onUrlChange(isYouTube ? SAMPLE_YT_URL : SAMPLE_IG_URL)}
              className="px-3 py-1 rounded-full bg-[var(--surface-elevated)] border border-[var(--border-sage)] text-xs font-display font-medium text-[var(--text-secondary)] hover:text-[var(--text-primary)] whitespace-nowrap shrink-0 cursor-pointer"
            >
              Sample
            </button>
          </div>

          <div className="flex items-center gap-2 rounded-full bg-[var(--bg-midnight)] border border-[var(--border-sage)] px-4 py-1.5 focus-within:border-[var(--border-strong)] transition-colors">
            <input
              id="media-url-input"
              type="url"
              value={urlInput}
              onChange={(e) => onUrlChange(e.target.value)}
              placeholder={
                isYouTube
                  ? 'https://www.youtube.com/watch?v=...'
                  : 'https://www.instagram.com/reel/...'
              }
              className="min-w-0 flex-1 bg-transparent py-2 text-sm text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus:outline-none"
              autoComplete="off"
            />
            {urlInput && (
              <button
                type="button"
                onClick={() => onUrlChange('')}
                aria-label="Clear URL input"
                className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full text-[var(--text-secondary)] hover:text-[var(--text-primary)] cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            )}
            <button
              type="button"
              onClick={onPaste}
              className="min-h-[36px] px-3.5 rounded-full bg-[var(--surface-elevated)] text-[var(--text-primary)] text-xs font-display font-medium inline-flex items-center gap-1.5 hover:opacity-90 whitespace-nowrap shrink-0 cursor-pointer"
            >
              <ClipboardPaste className="w-3.5 h-3.5" />
              Paste
            </button>
          </div>

          {/* Material 3 Platform Switcher directly after the paste link input */}
          <PlatformSwitcher value={platform} onChange={onPlatformChange} />

          {errorMessage && (
            <div
              role="alert"
              className="flex items-start gap-2.5 rounded-2xl bg-[var(--bg-midnight)] border border-[var(--danger)]/40 px-4 py-3 text-xs text-[var(--danger)]"
            >
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
              <span>{errorMessage}</span>
            </div>
          )}

          <button
            type="submit"
            disabled={isInspecting}
            style={{ boxShadow: 'var(--btn-pop-shadow)' }}
            className="veloris-cta w-full min-h-[48px] px-5 py-3 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] font-display font-semibold text-sm inline-flex items-center justify-center gap-2 hover:opacity-90 active:scale-[0.99] active:translate-y-0.5 disabled:opacity-60 transition whitespace-nowrap cursor-pointer"
          >
            {isInspecting ? (
              <>
                <Loader2 className="w-4 h-4 animate-spin" />
                Inspecting Media...
              </>
            ) : (
              <>
                <Download className="w-4 h-4" />
                Get Media Information
              </>
            )}
          </button>
        </form>

        {/* Bento Feature Highlights */}
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
          <div className="veloris-spotlight rounded-[24px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-4 space-y-1.5">
            <Film className="w-4 h-4 text-[var(--accent-sage)]" />
            <h2 className="font-display text-sm font-semibold text-[var(--text-primary)]">Media Preview</h2>
            <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
              Check creator details, duration, and available resolutions before saving.
            </p>
          </div>
          <div className="veloris-spotlight rounded-[24px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-4 space-y-1.5">
            <History className="w-4 h-4 text-[var(--accent-sage)]" />
            <h2 className="font-display text-sm font-semibold text-[var(--text-primary)]">Queue &amp; History</h2>
            <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
              Follow download progress, pause active items, or retry anytime.
            </p>
          </div>
          <div className="veloris-spotlight rounded-[24px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-4 space-y-1.5">
            <Sliders className="w-4 h-4 text-[var(--accent-sage)]" />
            <h2 className="font-display text-sm font-semibold text-[var(--text-primary)]">Flexible Quality</h2>
            <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
              Pick 1080p HD video, data-saving presets, or audio-only M4A.
            </p>
          </div>
          <div className="veloris-spotlight rounded-[24px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-4 space-y-1.5">
            <Shield className="w-4 h-4 text-[var(--accent-sage)]" />
            <h2 className="font-display text-sm font-semibold text-[var(--text-primary)]">Private &amp; Safe</h2>
            <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
              Validates Instagram links directly without storing account credentials.
            </p>
          </div>
        </div>
      </div>

      {/* Right column: Metadata Preview, Format Picker & Live Job Progress */}
      <div className="lg:col-span-6 space-y-5">
        {!metadata || !autoPreview ? (
          <div
            className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-8 sm:p-10 text-center space-y-4"
            style={{ boxShadow: 'var(--shadow-card)' }}
          >
            <div className="mx-auto w-full max-w-xs h-44 rounded-[22px] bg-[var(--bg-midnight)] border border-[var(--border-sage)] flex flex-col items-center justify-center gap-2">
              <Sparkles className="w-7 h-7 text-[var(--accent-sage)]" />
              <span className="text-xs text-[var(--text-secondary)]">
                {metadata && !autoPreview
                  ? 'Preview is hidden in Settings'
                  : 'Media preview appears here'}
              </span>
            </div>
            <div className="space-y-1.5 max-w-sm mx-auto">
              <h2 className="font-display text-lg font-semibold text-[var(--text-primary)]">
                {metadata ? `${metadata.mediaType} · ${metadata.postId}` : 'Ready to inspect'}
              </h2>
              <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
                {metadata
                  ? 'Select Download Media below to save using your default quality.'
                  : 'Enter a public Instagram Reel, Post, or Video link to load formats.'}
              </p>
            </div>
            {metadata && (
              <button
                type="button"
                onClick={onStartDownload}
                disabled={isStartingDownload}
                className="veloris-cta min-h-[44px] px-6 py-2.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] font-display text-sm font-semibold inline-flex items-center gap-2 cursor-pointer"
              >
                <Download className="w-4 h-4" />
                Download Media
              </button>
            )}
          </div>
        ) : (
          <div
            data-testid="metadata-preview-card"
            className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-medium)] overflow-hidden"
            style={{ boxShadow: 'var(--shadow-card)' }}
          >
            {/* Preview Visual Header */}
            <div className="relative h-48 flex items-center justify-center overflow-hidden bg-[var(--bg-midnight)] border-b border-[var(--border-sage)]">
              {metadata.thumbnailUrl ? (
                <img
                  src={metadata.thumbnailUrl}
                  alt={`Preview for ${metadata.postId}`}
                  referrerPolicy="no-referrer"
                  className="w-full h-full object-cover"
                />
              ) : (
                <div className="flex flex-col items-center gap-2 text-[var(--text-secondary)] px-6 text-center">
                  <Film className="w-9 h-9 text-[var(--accent-sage)]" />
                  <span className="text-xs font-medium text-[var(--text-primary)]">
                    {metadata.authorName}
                  </span>
                </div>
              )}
            </div>

            <div className="p-5 sm:p-6 space-y-5">
              <div className="space-y-1">
                <div className="flex flex-wrap items-center gap-2 text-xs text-[var(--text-secondary)] font-mono-tabular">
                  <span className="text-[var(--text-primary)] font-semibold">
                    {metadata.platform === 'YOUTUBE'
                      ? `YOUTUBE · ${metadata.mediaType}`
                      : metadata.mediaType}
                  </span>
                  <span aria-hidden="true">·</span>
                  <span>{metadata.postId}</span>
                  <span aria-hidden="true">·</span>
                  <span>{formatDuration(metadata.durationSec)}</span>
                </div>
                <h2 className="font-display text-lg font-semibold text-[var(--text-primary)]">
                  {metadata.authorHandle}
                </h2>
              </div>

              <p className="text-xs sm:text-sm leading-relaxed text-[var(--text-secondary)] bg-[var(--bg-midnight)] rounded-2xl p-3.5 border border-[var(--border-sage)]">
                {metadata.caption}
              </p>

              {/* Format Options */}
              <div className="space-y-2.5">
                <p className="text-xs font-display font-semibold text-[var(--text-primary)]">
                  Select Quality
                </p>
                <div className="space-y-2" role="radiogroup" aria-label="Media quality formats">
                  {metadata.formats.map((fmt) => {
                    const selected = fmt.id === selectedFormatId;
                    return (
                      <button
                        key={fmt.id}
                        type="button"
                        role="radio"
                        aria-checked={selected}
                        onClick={() => onSelectFormat(fmt.id)}
                        className={`w-full min-h-[48px] px-4 py-3 rounded-[20px] border text-left flex items-center justify-between gap-4 transition cursor-pointer ${
                          selected
                            ? 'bg-[var(--surface-elevated)] border-[var(--border-strong)] text-[var(--text-primary)]'
                            : 'bg-[var(--bg-midnight)] border-[var(--border-sage)] text-[var(--text-secondary)] hover:border-[var(--border-medium)]'
                        }`}
                      >
                        <div className="min-w-0">
                          <div className="text-sm font-medium text-[var(--text-primary)] truncate">
                            {fmt.label}
                          </div>
                          <div className="text-xs text-[var(--text-secondary)]">
                            {fmt.resolution}
                          </div>
                        </div>
                        <span className="text-xs font-mono-tabular text-[var(--text-primary)] whitespace-nowrap shrink-0">
                          {formatMediaSize(fmt.sizeBytes, fmt.sizeEstimated)}
                        </span>
                      </button>
                    );
                  })}
                </div>
              </div>

              <button
                type="button"
                onClick={onStartDownload}
                disabled={isStartingDownload}
                style={{ boxShadow: 'var(--btn-pop-shadow)' }}
                className="veloris-cta w-full min-h-[48px] px-5 py-3 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] font-display font-semibold text-sm inline-flex items-center justify-center gap-2 hover:opacity-90 active:scale-[0.99] active:translate-y-0.5 disabled:opacity-60 transition whitespace-nowrap cursor-pointer"
              >
                {isStartingDownload ? (
                  <>
                    <Loader2 className="w-4 h-4 animate-spin" />
                    Starting Download...
                  </>
                ) : (
                  <>
                    <Download className="w-4 h-4" />
                    Download Media
                  </>
                )}
              </button>
            </div>
          </div>
        )}

        {/* Active / Recent Job Status Card */}
        {activeJob && (
          <div
            data-testid="active-job-card"
            className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-5 space-y-3.5"
          >
            <div className="flex items-center justify-between gap-3">
              <div className="min-w-0">
                <p className="text-sm font-semibold text-[var(--text-primary)] truncate">
                  {activeJob.fileName || `${activeJob.mediaType} · ${activeJob.postId}`}
                </p>
                <p className="text-xs text-[var(--text-secondary)] font-mono-tabular">
                  {activeJob.status} · {activeJob.progress}% · {formatBytes(activeJob.bytesDownloaded)} / {activeJob.totalBytes > 0 ? formatBytes(activeJob.totalBytes) : 'Size pending'}
                </p>
              </div>
              <div className="flex items-center gap-2 shrink-0">
                {(activeJob.status === 'QUEUED' ||
                  activeJob.status === 'FETCHING' ||
                  activeJob.status === 'PROCESSING') && (
                  <button
                    type="button"
                    onClick={() => onCancelJob(activeJob.id)}
                    className="min-h-[38px] px-4 py-1.5 rounded-full bg-[var(--surface-elevated)] text-xs font-display font-semibold text-[var(--text-primary)] hover:opacity-90 whitespace-nowrap cursor-pointer"
                  >
                    Cancel
                  </button>
                )}
                {(activeJob.status === 'FAILED' || activeJob.status === 'CANCELLED') && (
                  <button
                    type="button"
                    onClick={() => onRetryJob(activeJob.id)}
                    className="min-h-[38px] px-4 py-1.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] text-xs font-display font-semibold hover:opacity-90 whitespace-nowrap cursor-pointer"
                  >
                    Retry
                  </button>
                )}
                {activeJob.status === 'COMPLETED' && activeJob.downloadUrl && (
                  <a
                    href={activeJob.downloadUrl}
                    download={activeJob.fileName}
                    className="min-h-[38px] px-4 py-1.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] text-xs font-display font-semibold inline-flex items-center gap-1.5 hover:opacity-90 whitespace-nowrap"
                  >
                    <CheckCircle2 className="w-3.5 h-3.5" />
                    Save File
                  </a>
                )}
              </div>
            </div>

            <div className="w-full h-2 rounded-full bg-[var(--bg-midnight)] overflow-hidden">
              <div
                className="h-full bg-[var(--accent-sage)] transition-all duration-200 rounded-full"
                style={{ width: `${Math.min(100, Math.max(0, activeJob.progress))}%` }}
              />
            </div>

            {activeJob.errorMessage && (
              <p className="text-xs text-[var(--danger)]">{activeJob.errorMessage}</p>
            )}

            <div className="flex justify-end">
              <button
                type="button"
                onClick={onNavigateHistory}
                className="text-xs font-medium text-[var(--text-secondary)] hover:text-[var(--text-primary)] cursor-pointer"
              >
                View all in History
              </button>
            </div>
          </div>
        )}
      </div>
      {instaloaderSlot && <div className="lg:col-span-12">{instaloaderSlot}</div>}
    </div>
  );
}
