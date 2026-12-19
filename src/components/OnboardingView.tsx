import { ArrowRight, ShieldCheck } from 'lucide-react';

interface OnboardingViewProps {
  onComplete: () => void;
}

export function OnboardingView({ onComplete }: OnboardingViewProps) {
  return (
    <div className="min-h-screen flex items-center justify-center px-6 py-12 bg-[var(--bg-obsidian)] text-[var(--text-primary)]">
      <div className="w-full max-w-4xl grid grid-cols-1 lg:grid-cols-12 gap-10 items-center">
        <div
          className="lg:col-span-6 rounded-[36px] border border-[var(--border-medium)] p-8 flex flex-col justify-between min-h-[320px] bg-[var(--surface-charcoal)]"
          style={{ boxShadow: 'var(--shadow-card)' }}
        >
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-1.5" aria-hidden="true">
              <span className="w-2.5 h-2.5 rounded-full bg-[var(--pastel-mint)]" />
              <span className="w-2.5 h-2.5 rounded-full bg-[var(--pastel-lilac)]" />
              <span className="w-2.5 h-2.5 rounded-full bg-[var(--pastel-peach)]" />
            </div>
            <span className="font-display text-xs px-3 py-1 rounded-full bg-[var(--surface-elevated)] text-[var(--text-secondary)]">
              instaflow
            </span>
          </div>

          <div className="rounded-[24px] bg-[var(--bg-midnight)] border border-[var(--border-sage)] p-5 flex items-center gap-4 my-6">
            <div className="w-14 h-14 rounded-[20px] bg-[var(--accent-sage)] text-[var(--accent-fg)] flex items-center justify-center shrink-0">
              <svg width="32" height="32" viewBox="0 0 48 48" fill="none" aria-hidden="true">
                <path d="M16 14L13 6L22 12" fill="currentColor" opacity="0.9" />
                <path d="M32 14L35 6L26 12" fill="currentColor" opacity="0.9" />
                <rect x="9" y="13" width="30" height="26" rx="12" fill="currentColor" />
                <ellipse cx="18.5" cy="25" rx="3" ry="3.8" fill="var(--accent-fg)" />
                <ellipse cx="29.5" cy="25" rx="3" ry="3.8" fill="var(--accent-fg)" />
                <circle cx="19.4" cy="23.6" r="1.1" fill="currentColor" />
                <circle cx="30.4" cy="23.6" r="1.1" fill="currentColor" />
                <path
                  d="M20 32.2C22 34.2 26 34.2 28 32.2"
                  stroke="var(--accent-fg)"
                  strokeWidth="2.5"
                  strokeLinecap="round"
                />
              </svg>
            </div>
            <div className="space-y-0.5">
              <p className="font-display text-base font-semibold text-[var(--text-primary)]">
                Clean &amp; Effortless
              </p>
              <p className="text-xs text-[var(--text-secondary)]">
                Save reels, posts, and audio cleanly in your chosen quality.
              </p>
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3 text-xs">
            <div className="rounded-2xl bg-[var(--bg-midnight)] border border-[var(--border-sage)] px-3.5 py-2.5 flex items-center justify-between">
              <span className="text-[var(--text-secondary)]">Video</span>
              <span className="font-display font-semibold px-2.5 py-0.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)]">
                1080p
              </span>
            </div>
            <div className="rounded-2xl bg-[var(--bg-midnight)] border border-[var(--border-sage)] px-3.5 py-2.5 flex items-center justify-between">
              <span className="text-[var(--text-secondary)]">Audio</span>
              <span className="font-display font-semibold px-2.5 py-0.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)]">
                M4A
              </span>
            </div>
          </div>
        </div>

        <div className="lg:col-span-6 space-y-6">
          <div className="space-y-3">
            <div className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full bg-[var(--surface-elevated)] border border-[var(--border-sage)] text-xs font-display text-[var(--accent-soft)]">
              <span className="w-1.5 h-1.5 rounded-full bg-[var(--accent-sage)]" />
              Media Downloader
            </div>
            <h1 className="font-display text-4xl sm:text-5xl font-semibold tracking-tight text-[var(--text-primary)] text-balance">
              Save your favorite moments.
            </h1>
            <p className="text-base leading-relaxed text-[var(--text-secondary)]">
              Preview Instagram reels, posts, and videos, choose your preferred MP4 or M4A format, and download reliably.
            </p>
          </div>

          <div className="border-t border-[var(--border-sage)] pt-5 text-sm text-[var(--text-secondary)]">
            <div className="flex items-center gap-3">
              <ShieldCheck className="w-4 h-4 text-[var(--accent-sage)] shrink-0" />
              <span>Private link validation with clean offline storage</span>
            </div>
          </div>

          <div className="pt-2">
            <button
              type="button"
              onClick={onComplete}
              style={{ boxShadow: 'var(--btn-pop-shadow)' }}
              className="min-h-[48px] px-7 py-3 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] font-display font-semibold text-sm inline-flex items-center gap-2 hover:opacity-90 active:scale-[0.98] transition whitespace-nowrap shrink-0 cursor-pointer"
            >
              Get Started
              <ArrowRight className="w-4 h-4" />
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
