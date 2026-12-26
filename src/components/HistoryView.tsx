import { useState } from 'react';
import {
  CheckCircle2,
  Download,
  Film,
  RotateCcw,
  Trash2,
  XCircle,
} from 'lucide-react';
import type { DownloadJob } from '../types/media';
import { formatBytes, formatMediaSize } from '../utils/instagramUrl';

interface HistoryViewProps {
  jobs: DownloadJob[];
  onCancel: (jobId: string) => void;
  onRetry: (jobId: string) => void;
  onDelete: (jobId: string) => void;
  onClearAll: () => void;
}

type HistoryFilter = 'ALL' | 'ACTIVE' | 'COMPLETED' | 'FAILED';

export function HistoryView({
  jobs,
  onCancel,
  onRetry,
  onDelete,
  onClearAll,
}: HistoryViewProps) {
  const [filter, setFilter] = useState<HistoryFilter>('ALL');

  const filtered = jobs.filter((job) => {
    if (filter === 'ALL') return true;
    if (filter === 'ACTIVE') {
      return job.status === 'QUEUED' || job.status === 'FETCHING' || job.status === 'PROCESSING';
    }
    if (filter === 'COMPLETED') return job.status === 'COMPLETED';
    return job.status === 'FAILED' || job.status === 'CANCELLED';
  });

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="space-y-1">
          <p className="text-xs font-medium tracking-wide text-[var(--text-secondary)]">
            Activity
          </p>
          <h1 className="font-display text-3xl font-semibold tracking-tight text-[var(--text-primary)]">
            Download History
          </h1>
          <p className="text-sm text-[var(--text-secondary)]">
            Track active transfers, retry stopped items, or save completed files.
          </p>
        </div>

        {jobs.length > 0 && (
          <button
            type="button"
            onClick={onClearAll}
            className="min-h-[40px] px-4 py-2 rounded-full bg-[var(--surface-charcoal)] border border-[var(--border-sage)] text-xs font-display font-medium text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:border-[var(--border-medium)] whitespace-nowrap shrink-0 cursor-pointer"
          >
            Clear all
          </button>
        )}
      </div>

      {/* Category Filter Pills */}
      <div
        role="tablist"
        aria-label="Filter download history"
        className="flex flex-wrap items-center gap-2"
      >
        {(['ALL', 'ACTIVE', 'COMPLETED', 'FAILED'] as HistoryFilter[]).map((tab) => {
          const active = filter === tab;
          const label =
            tab === 'ALL'
              ? `All (${jobs.length})`
              : tab === 'ACTIVE'
              ? 'Active'
              : tab === 'COMPLETED'
              ? 'Completed'
              : 'Stopped';
          return (
            <button
              key={tab}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => setFilter(tab)}
              className={`min-h-[38px] px-4 py-1.5 rounded-full text-xs font-display font-medium border transition whitespace-nowrap shrink-0 cursor-pointer ${
                active
                  ? 'bg-[var(--accent-sage)] text-[var(--accent-fg)] border-[var(--accent-sage)] font-semibold'
                  : 'bg-[var(--surface-charcoal)] text-[var(--text-secondary)] border-[var(--border-sage)] hover:text-[var(--text-primary)]'
              }`}
            >
              {label}
            </button>
          );
        })}
      </div>

      {filtered.length === 0 ? (
        <div className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-12 text-center space-y-2">
          <Film className="w-8 h-8 mx-auto text-[var(--text-muted)]" />
          <p className="font-display text-base font-medium text-[var(--text-primary)]">
            No download activity yet
          </p>
          <p className="text-xs text-[var(--text-secondary)]">
            Downloaded media items will appear here with live status.
          </p>
        </div>
      ) : (
        <div className="space-y-3" data-testid="history-list">
          {filtered.map((job) => {
            const isActive =
              job.status === 'QUEUED' ||
              job.status === 'FETCHING' ||
              job.status === 'PROCESSING';
            const isStopped = job.status === 'FAILED' || job.status === 'CANCELLED';

            return (
              <div
                key={job.id}
                className="veloris-spotlight rounded-[24px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-4 sm:p-5 space-y-3"
              >
                <div className="flex flex-wrap items-center justify-between gap-4">
                  <div className="flex items-center gap-3.5 min-w-0">
                    <div className="w-11 h-11 rounded-[15px] bg-[var(--surface-elevated)] border border-[var(--border-sage)] flex items-center justify-center text-[var(--accent-sage)] shrink-0">
                      <Film className="w-5 h-5" />
                    </div>
                    <div className="min-w-0 space-y-0.5">
                      <p className="text-sm font-semibold text-[var(--text-primary)] truncate">
                        {job.platform === 'YOUTUBE'
                          ? `YOUTUBE · ${job.mediaType} · ${job.postId}`
                          : `${job.mediaType} · ${job.postId}`}
                      </p>
                      <p className="text-xs text-[var(--text-secondary)] font-mono-tabular truncate">
                        {job.platform === 'YOUTUBE' && job.targetFolder
                          ? `${job.formatLabel} · ${formatMediaSize(job.totalBytes)} · ${job.targetFolder}`
                          : `${job.formatLabel} · ${formatMediaSize(job.totalBytes)}`}
                      </p>
                    </div>
                  </div>

                  <div className="flex items-center gap-2 shrink-0">
                    <span
                      className={`inline-flex items-center gap-1 text-xs font-semibold mr-2 ${
                        job.status === 'COMPLETED'
                          ? 'text-[var(--success)]'
                          : isStopped
                          ? 'text-[var(--danger)]'
                          : 'text-[var(--text-primary)]'
                      }`}
                    >
                      {job.status === 'COMPLETED' && <CheckCircle2 className="w-3.5 h-3.5" />}
                      {isStopped && <XCircle className="w-3.5 h-3.5" />}
                      {job.status}
                    </span>

                    {isActive && (
                      <button
                        type="button"
                        onClick={() => onCancel(job.id)}
                        className="min-h-[38px] px-3.5 py-1.5 rounded-full bg-[var(--surface-elevated)] text-xs font-display font-semibold text-[var(--text-primary)] hover:opacity-90 whitespace-nowrap cursor-pointer"
                      >
                        Cancel
                      </button>
                    )}

                    {isStopped && (
                      <button
                        type="button"
                        onClick={() => onRetry(job.id)}
                        className="min-h-[38px] px-3.5 py-1.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] text-xs font-display font-semibold inline-flex items-center gap-1.5 hover:opacity-90 whitespace-nowrap cursor-pointer"
                      >
                        <RotateCcw className="w-3.5 h-3.5" />
                        Retry
                      </button>
                    )}

                    {job.status === 'COMPLETED' && job.downloadUrl && (
                      <a
                        href={job.downloadUrl}
                        download={job.fileName}
                        className="min-h-[38px] px-4 py-1.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] text-xs font-display font-semibold inline-flex items-center gap-1.5 hover:opacity-90 whitespace-nowrap"
                      >
                        <Download className="w-3.5 h-3.5" />
                        Save
                      </a>
                    )}

                    <button
                      type="button"
                      onClick={() => onDelete(job.id)}
                      aria-label={`Remove ${job.postId} from history`}
                      className="min-h-[38px] min-w-[38px] flex items-center justify-center rounded-full bg-[var(--bg-midnight)] border border-[var(--border-sage)] text-[var(--text-secondary)] hover:text-[var(--danger)] cursor-pointer"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </div>
                </div>

                {isActive && (
                  <div className="space-y-1">
                    <div className="w-full h-1.5 rounded-full bg-[var(--bg-midnight)] overflow-hidden">
                      <div
                        className="h-full bg-[var(--accent-sage)] transition-all duration-200 rounded-full"
                        style={{ width: `${Math.min(100, Math.max(0, job.progress))}%` }}
                      />
                    </div>
                    <p className="text-xs font-mono-tabular text-[var(--text-muted)]">
                      {job.progress}% · {formatBytes(job.bytesDownloaded)}
                    </p>
                  </div>
                )}

                {job.errorMessage && (
                  <p className="text-xs text-[var(--danger)]">{job.errorMessage}</p>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
