import { ArrowRight, ShieldCheck } from 'lucide-react';
import { BrandHeadingBanner } from './BrandHeading';

interface OnboardingViewProps {
  onComplete: () => void;
}

export function OnboardingView({ onComplete }: OnboardingViewProps) {
  return (
    <div className="min-h-screen flex items-center justify-center px-6 py-12 bg-[var(--bg-obsidian)] text-[var(--text-primary)]">
      <div className="w-full max-w-4xl grid grid-cols-1 lg:grid-cols-12 gap-10 items-center">
        <div className="lg:col-span-6 space-y-4">
          <BrandHeadingBanner variant="hero" subtext="Native Downloader" />
          <div className="grid grid-cols-2 gap-3 text-xs">
            <div className="rounded-2xl bg-[var(--surface-charcoal)] border border-[var(--border-sage)] px-4 py-3 flex items-center justify-between">
              <span className="text-[var(--text-secondary)]">Video</span>
              <span className="font-display font-semibold px-2.5 py-0.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)]">
                1080p
              </span>
            </div>
            <div className="rounded-2xl bg-[var(--surface-charcoal)] border border-[var(--border-sage)] px-4 py-3 flex items-center justify-between">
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
