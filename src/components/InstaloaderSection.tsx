import { useCallback, useEffect, useState } from 'react';
import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Download,
  FileJson,
  FileText,
  Image as ImageIcon,
  Images,
  Loader2,
  RotateCcw,
} from 'lucide-react';
import {
  Hasyim56InstaloaderNative,
  isHasyim56InstaloaderNativeAvailable,
  type InstaloaderDownloadJob,
  type InstaloaderMetadata,
  type InstaloaderStatus,
} from '../plugins/hasyim56Instaloader';
import {
  cancelInstaloaderJob,
  fetchInstaloaderJob,
  fetchInstaloaderStatus,
  inspectInstaloaderImages,
  retryInstaloaderJob,
  startInstaloaderWebJob,
} from '../plugins/hasyim56Instaloader.web';
import { formatBytes, parseAndValidateInstagramUrl } from '../utils/instagramUrl';

interface InstaloaderSectionProps {
  urlInput: string;
  onToast?: (msg: string) => void;
}

export function InstaloaderSection({ urlInput, onToast }: InstaloaderSectionProps) {
  const nativeAvailable = isHasyim56InstaloaderNativeAvailable();
  const [expanded, setExpanded] = useState(true);
  const [status, setStatus] = useState<InstaloaderStatus | null>(null);
  const [isInspecting, setIsInspecting] = useState(false);
  const [isDownloading, setIsDownloading] = useState(false);
  const [meta, setMeta] = useState<InstaloaderMetadata | null>(null);
  const [selectedIndices, setSelectedIndices] = useState<number[]>([]);
  const [saveCaption, setSaveCaption] = useState(true);
  const [saveMetadata, setSaveMetadata] = useState(true);
  const [skipDuplicates, setSkipDuplicates] = useState(true);
  const [job, setJob] = useState<InstaloaderDownloadJob | null>(null);
  const [error, setError] = useState<string | null>(null);

  // Prevent sending slide indices from a previous post after the user edits or pastes a new URL
  useEffect(() => {
    setMeta(null);
    setSelectedIndices([]);
    setError(null);
  }, [urlInput]);

  const loadStatus = useCallback(async () => {
    try {
      const info = nativeAvailable
        ? await Hasyim56InstaloaderNative.getEngineInfo()
        : await fetchInstaloaderStatus();
      setStatus(info);
    } catch {
      // Non-fatal in disconnected previews
    }
  }, [nativeAvailable]);

  useEffect(() => {
    if (expanded) {
      void loadStatus();
    }
  }, [expanded, loadStatus]);

  useEffect(() => {
    if (
      nativeAvailable ||
      !job ||
      (job.status !== 'QUEUED' && job.status !== 'FETCHING' && job.status !== 'DOWNLOADING')
    ) {
      return;
    }
    const timer = setInterval(async () => {
      try {
        const updated = await fetchInstaloaderJob(job.id);
        setJob(updated);
      } catch {
        // Ignore transient poll errors
      }
    }, 450);
    return () => clearInterval(timer);
  }, [job, nativeAvailable]);

  const handleInspect = async () => {
    const check = parseAndValidateInstagramUrl(urlInput);
    if (!check.ok) {
      setError(check.error);
      return;
    }
    setError(null);
    setIsInspecting(true);
    try {
      const result = nativeAvailable
        ? await Hasyim56InstaloaderNative.inspectImages({ url: check.value.normalizedUrl })
        : await inspectInstaloaderImages(check.value.normalizedUrl);
      setMeta(result);
      setSelectedIndices(result.items.filter((i) => !i.isVideo).map((i) => i.index));
      onToast?.(`Found ${result.imageCount} image(s)`);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to inspect images.');
    } finally {
      setIsInspecting(false);
    }
  };

  const handleDownload = async () => {
    const check = parseAndValidateInstagramUrl(urlInput);
    if (!check.ok) {
      setError(check.error);
      return;
    }
    setError(null);
    setIsDownloading(true);
    try {
      const indices =
        meta && meta.normalizedUrl === check.value.normalizedUrl && selectedIndices.length > 0
          ? selectedIndices
          : undefined;
      if (nativeAvailable) {
        const res = await Hasyim56InstaloaderNative.downloadImages({
          url: check.value.normalizedUrl,
          options: {
            indices,
            saveCaption,
            saveMetadata,
            skipDuplicates,
            skipVideos: true,
          },
        });
        const files = Array.isArray(res.files) ? (res.files as InstaloaderDownloadJob['files']) : [];
        const now = new Date().toISOString();
        setJob({
          id: String(res.jobId || `native_${Date.now()}`),
          shortcode: String(res.shortcode || check.value.postId),
          normalizedUrl: check.value.normalizedUrl,
          mediaType: (res.mediaType as InstaloaderDownloadJob['mediaType']) || 'POST',
          isCarousel: Boolean(res.isCarousel),
          authorHandle: String(res.authorHandle || '@instagram'),
          ownerUsername: String(res.ownerUsername || 'instagram'),
          caption: String(res.caption || ''),
          targetFolder: String(res.targetFolder || 'InstaFlow_Images'),
          status: 'COMPLETED',
          progress: 100,
          completedItems: Number(res.imageCount || files.filter((f) => f.kind === 'image').length),
          totalItems: Number(res.imageCount || files.filter((f) => f.kind === 'image').length),
          skippedDuplicates: Number(res.skippedDuplicates || 0),
          bytesDownloaded: Number(res.totalBytes || 0),
          selectedIndices: indices,
          saveCaption,
          saveMetadata,
          skipDuplicates,
          skipVideos: true,
          files,
          createdAt: now,
          updatedAt: now,
          completedAt: now,
        });
        onToast?.('Images saved with Instaloader');
        return;
      }

      const created = await startInstaloaderWebJob({
        url: check.value.normalizedUrl,
        indices,
        saveCaption,
        saveMetadata,
        skipDuplicates,
        skipVideos: true,
      });
      setJob(created);
      onToast?.('Image download queued');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to start image download.');
    } finally {
      setIsDownloading(false);
    }
  };

  const toggleIndex = (idx: number) => {
    setSelectedIndices((prev) =>
      prev.includes(idx) ? prev.filter((item) => item !== idx) : [...prev, idx].sort((a, b) => a - b)
    );
  };

  const isActive =
    job?.status === 'QUEUED' || job?.status === 'FETCHING' || job?.status === 'DOWNLOADING';

  return (
    <section
      data-testid="instaloader-section"
      className="rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] overflow-hidden"
      style={{ boxShadow: 'var(--shadow-card)' }}
    >
      <button
        type="button"
        onClick={() => setExpanded((v) => !v)}
        aria-expanded={expanded}
        className="w-full px-5 sm:px-6 py-4 flex items-center justify-between gap-4 text-left hover:bg-[var(--surface-hover)] transition cursor-pointer"
      >
        <div className="flex items-center gap-3 min-w-0">
          <div className="w-10 h-10 rounded-[14px] bg-[var(--surface-elevated)] border border-[var(--border-sage)] flex items-center justify-center text-[var(--accent-sage)] shrink-0">
            <Images className="w-5 h-5" />
          </div>
          <div className="min-w-0">
            <h2 className="font-display text-sm sm:text-base font-semibold text-[var(--text-primary)] truncate">
              Image &amp; Carousel Downloader (Instaloader)
            </h2>
            <p className="text-xs text-[var(--text-secondary)] truncate">
              Download original-quality single images, selected slides, or full carousels with captions &amp; metadata.
            </p>
          </div>
        </div>
        {expanded ? (
          <ChevronUp className="w-4 h-4 text-[var(--text-secondary)] shrink-0" />
        ) : (
          <ChevronDown className="w-4 h-4 text-[var(--text-secondary)] shrink-0" />
        )}
      </button>

      {expanded && (
        <div className="border-t border-[var(--border-sage)] p-5 sm:p-6 space-y-4">
          {status && !status.available && (
            <div className="rounded-2xl bg-[var(--bg-midnight)] border border-[var(--border-medium)] p-4 text-xs text-[var(--text-secondary)] space-y-1.5">
              <p className="font-display font-semibold text-[var(--text-primary)]">
                Instaloader engine not installed
              </p>
              <p>{status.message}</p>
              <p className="font-mono-tabular text-[var(--text-primary)]">
                bash {status.installScript}
              </p>
            </div>
          )}

          <div className="flex flex-wrap items-center gap-3">
            <button
              type="button"
              onClick={handleInspect}
              disabled={isInspecting || isDownloading}
              className="min-h-[42px] px-4 py-2 rounded-full bg-[var(--surface-elevated)] border border-[var(--border-sage)] text-xs font-display font-semibold text-[var(--text-primary)] inline-flex items-center gap-2 hover:border-[var(--border-medium)] disabled:opacity-60 cursor-pointer"
            >
              {isInspecting ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <ImageIcon className="w-3.5 h-3.5" />}
              Inspect Images / Carousel
            </button>

            <button
              type="button"
              onClick={handleDownload}
              disabled={isDownloading || isInspecting || (meta !== null && selectedIndices.length === 0)}
              className="min-h-[42px] px-4 py-2 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] text-xs font-display font-semibold inline-flex items-center gap-2 hover:opacity-90 disabled:opacity-60 cursor-pointer"
            >
              {isDownloading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Download className="w-3.5 h-3.5" />}
              {meta && meta.isCarousel
                ? `Download ${selectedIndices.length} Image${selectedIndices.length === 1 ? '' : 's'}`
                : 'Download Images'}
            </button>
          </div>

          <div className="flex flex-wrap items-center gap-4 text-xs text-[var(--text-secondary)]">
            <label className="inline-flex items-center gap-2 cursor-pointer">
              <input
                type="checkbox"
                checked={saveCaption}
                onChange={(e) => setSaveCaption(e.target.checked)}
                className="accent-[var(--accent-sage)]"
              />
              Save caption (.txt)
            </label>
            <label className="inline-flex items-center gap-2 cursor-pointer">
              <input
                type="checkbox"
                checked={saveMetadata}
                onChange={(e) => setSaveMetadata(e.target.checked)}
                className="accent-[var(--accent-sage)]"
              />
              Save metadata (.json)
            </label>
            <label className="inline-flex items-center gap-2 cursor-pointer">
              <input
                type="checkbox"
                checked={skipDuplicates}
                onChange={(e) => setSkipDuplicates(e.target.checked)}
                className="accent-[var(--accent-sage)]"
              />
              Skip duplicates
            </label>
          </div>

          {error && (
            <div
              role="alert"
              className="flex items-start gap-2.5 rounded-2xl bg-[var(--bg-midnight)] border border-[var(--danger)]/40 px-4 py-3 text-xs text-[var(--danger)]"
            >
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
              <span>{error}</span>
            </div>
          )}

          {meta && (
            <div className="rounded-2xl bg-[var(--bg-midnight)] border border-[var(--border-sage)] p-4 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <span className="font-display font-semibold text-[var(--text-primary)]">
                  {meta.authorHandle} · {meta.isCarousel ? `Carousel (${meta.imageCount} photos)` : 'Single Image'}
                </span>
                <span className="font-mono-tabular text-[var(--text-secondary)]">
                  {meta.shortcode}
                </span>
              </div>

              {meta.caption && (
                <p className="text-xs leading-relaxed text-[var(--text-secondary)] line-clamp-3">
                  {meta.caption}
                </p>
              )}

              <div className="flex flex-wrap gap-2">
                {meta.items.map((item) => {
                  const selected = selectedIndices.includes(item.index);
                  return (
                    <button
                      key={item.index}
                      type="button"
                      disabled={item.isVideo}
                      onClick={() => toggleIndex(item.index)}
                      className={`px-3 py-1.5 rounded-full text-xs font-mono-tabular border transition cursor-pointer disabled:opacity-40 ${
                        selected
                          ? 'bg-[var(--accent-sage)] text-[var(--accent-fg)] border-[var(--accent-sage)] font-semibold'
                          : 'bg-[var(--surface-charcoal)] text-[var(--text-secondary)] border-[var(--border-sage)]'
                      }`}
                    >
                      Slide {item.index} {item.isVideo ? '(video)' : `(${item.extension.toUpperCase()})`}
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {job && (
            <div className="rounded-2xl bg-[var(--bg-midnight)] border border-[var(--border-sage)] p-4 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="min-w-0">
                  <p className="text-xs font-semibold text-[var(--text-primary)]">
                    {job.shortcode} · {job.status} ({job.progress}%)
                  </p>
                  <p className="text-[11px] font-mono-tabular text-[var(--text-secondary)]">
                    {job.completedItems}/{job.totalItems || job.completedItems} image(s) · {formatBytes(job.bytesDownloaded)}
                    {job.skippedDuplicates > 0 ? ` · ${job.skippedDuplicates} skipped` : ''}
                  </p>
                </div>

                <div className="flex items-center gap-2">
                  {isActive && (
                    <button
                      type="button"
                      onClick={async () => {
                        try {
                          if (nativeAvailable) {
                            await Hasyim56InstaloaderNative.cancelDownload({ jobId: job.id });
                            setJob((prev) =>
                              prev ? { ...prev, status: 'CANCELLED', errorCode: 'CANCELLED', errorMessage: 'Image download cancelled by user.' } : prev
                            );
                          } else {
                            setJob(await cancelInstaloaderJob(job.id));
                          }
                        } catch (err) {
                          setError(err instanceof Error ? err.message : 'Unable to cancel image download.');
                        }
                      }}
                      className="px-3 py-1.5 rounded-full bg-[var(--surface-elevated)] text-xs font-display font-semibold text-[var(--text-primary)] cursor-pointer"
                    >
                      Cancel
                    </button>
                  )}
                  {(job.status === 'FAILED' || job.status === 'CANCELLED') && !nativeAvailable && (
                    <button
                      type="button"
                      onClick={async () => {
                        try {
                          setError(null);
                          setJob(await retryInstaloaderJob(job.id));
                        } catch (err) {
                          setError(err instanceof Error ? err.message : 'Unable to retry image download.');
                        }
                      }}
                      className="px-3 py-1.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] text-xs font-display font-semibold inline-flex items-center gap-1 cursor-pointer"
                    >
                      <RotateCcw className="w-3 h-3" />
                      Retry
                    </button>
                  )}
                </div>
              </div>

              {isActive && (
                <div className="w-full h-1.5 rounded-full bg-[var(--surface-charcoal)] overflow-hidden">
                  <div
                    className="h-full bg-[var(--accent-sage)] transition-all duration-200 rounded-full"
                    style={{ width: `${Math.min(100, Math.max(0, job.progress))}%` }}
                  />
                </div>
              )}

              {job.errorMessage && (
                <p className="text-xs text-[var(--danger)]">{job.errorMessage}</p>
              )}

              {job.status === 'COMPLETED' && job.files.length > 0 && (
                <div className="flex flex-wrap gap-2">
                  {job.files.map((file) => (
                    <a
                      key={file.fileName}
                      href={file.downloadUrl}
                      download={file.fileName}
                      className="px-3 py-1.5 rounded-full bg-[var(--surface-elevated)] border border-[var(--border-sage)] text-xs font-mono-tabular text-[var(--text-primary)] inline-flex items-center gap-1.5 hover:border-[var(--border-strong)]"
                    >
                      {file.kind === 'caption' ? (
                        <FileText className="w-3.5 h-3.5" />
                      ) : file.kind === 'metadata' ? (
                        <FileJson className="w-3.5 h-3.5" />
                      ) : (
                        <CheckCircle2 className="w-3.5 h-3.5 text-[var(--success)]" />
                      )}
                      {file.fileName}
                    </a>
                  ))}
                </div>
              )}
            </div>
          )}
        </div>
      )}
    </section>
  );
}

export function InstaloaderSettingsCard() {
  const [status, setStatus] = useState<InstaloaderStatus | null>(null);
  const [checking, setChecking] = useState(false);

  const check = useCallback(async () => {
    setChecking(true);
    try {
      setStatus(await fetchInstaloaderStatus());
    } catch {
      setStatus(null);
    } finally {
      setChecking(false);
    }
  }, []);

  useEffect(() => {
    void check();
  }, [check]);

  return (
    <section className="rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-5 sm:p-6 space-y-3">
      <div className="flex items-center justify-between gap-3">
        <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
          Image Engine (Instaloader)
        </h2>
        <span
          className={`text-xs font-semibold ${
            status?.available ? 'text-[var(--success)]' : 'text-[var(--text-muted)]'
          }`}
        >
          {status?.available ? `Ready (${status.instaloaderVersion})` : 'Not Installed'}
        </span>
      </div>
      <p className="text-xs text-[var(--text-secondary)]">
        {status?.message || 'Isolated engine for Instagram single images, multi-photo selection, and full carousels.'}
      </p>
      <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
        <code className="text-[11px] font-mono-tabular text-[var(--text-primary)] bg-[var(--bg-midnight)] border border-[var(--border-sage)] rounded-full px-3 py-1">
          bash tools/install_instaloader.sh
        </code>
        <button
          type="button"
          onClick={() => void check()}
          disabled={checking}
          className="min-h-[36px] px-3.5 py-1.5 rounded-full bg-[var(--surface-elevated)] border border-[var(--border-sage)] text-xs font-display font-semibold text-[var(--text-primary)] cursor-pointer disabled:opacity-60"
        >
          {checking ? 'Checking...' : 'Check Status'}
        </button>
      </div>
    </section>
  );
}
