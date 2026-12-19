import type { MediaPlatform } from '../types/media';

interface PlatformSwitcherProps {
  value: MediaPlatform;
  onChange: (platform: MediaPlatform) => void;
}

/**
 * Material 3 sliding platform switcher modeled directly on ui_switcher_a3e50abe.html.
 * Placed immediately after the URL paste field to toggle between Instagram and YouTube.
 */
export function PlatformSwitcher({ value, onChange }: PlatformSwitcherProps) {
  const isYouTube = value === 'YOUTUBE';

  return (
    <div
      role="tablist"
      aria-label="Choose downloader platform"
      data-platform={isYouTube ? 'youtube' : 'instagram'}
      className="relative grid grid-cols-2 w-full rounded-[28px] p-[6px] border border-[var(--border-sage)] bg-[var(--bg-midnight)] select-none"
      style={{
        boxShadow: 'inset 0 1px 0 rgba(255,255,255,0.03), 0 14px 34px rgba(0,0,0,0.22)',
      }}
    >
      {/* Sliding active pill indicator */}
      <span
        aria-hidden="true"
        className="pointer-events-none absolute top-[6px] left-[6px] h-[calc(100%-12px)] w-[calc(50%-6px)] rounded-[23px] border border-[var(--border-strong)] bg-[var(--surface-elevated)] transition-transform duration-[550ms] ease-[cubic-bezier(0.22,1,0.36,1)] motion-reduce:transition-none"
        style={{
          transform: isYouTube ? 'translateX(100%)' : 'translateX(0)',
        }}
      />

      <button
        type="button"
        role="tab"
        aria-selected={!isYouTube}
        onClick={() => onChange('INSTAGRAM')}
        className={`relative z-10 flex items-center justify-center gap-2.5 rounded-[22px] px-3 py-3.5 text-sm font-semibold tracking-[-0.01em] transition-all duration-300 active:scale-[0.95] cursor-pointer whitespace-nowrap ${
          !isYouTube
            ? 'text-[var(--text-primary)]'
            : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
        }`}
      >
        <svg
          width="22"
          height="22"
          viewBox="0 0 24 24"
          fill="none"
          aria-hidden="true"
          className="shrink-0"
        >
          <defs>
            <linearGradient id="instaflow-ig-grad" x1="3" y1="21" x2="21" y2="3" gradientUnits="userSpaceOnUse">
              <stop offset="0" stopColor="#FFB800" />
              <stop offset="0.48" stopColor="#FF3040" />
              <stop offset="1" stopColor="#C135E8" />
            </linearGradient>
          </defs>
          <g
            stroke="url(#instaflow-ig-grad)"
            strokeWidth="2"
            strokeLinecap="round"
            strokeLinejoin="round"
          >
            <rect x="3" y="3" width="18" height="18" rx="5.2" />
            <circle cx="12" cy="12" r="4.1" />
          </g>
          <circle cx="17.5" cy="6.8" r="1.1" fill="#E95BBD" />
        </svg>
        <span>Instagram</span>
      </button>

      <button
        type="button"
        role="tab"
        aria-selected={isYouTube}
        onClick={() => onChange('YOUTUBE')}
        className={`relative z-10 flex items-center justify-center gap-2.5 rounded-[22px] px-3 py-3.5 text-sm font-semibold tracking-[-0.01em] transition-all duration-300 active:scale-[0.95] cursor-pointer whitespace-nowrap ${
          isYouTube
            ? 'text-[var(--text-primary)]'
            : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
        }`}
      >
        <svg
          width="24"
          height="24"
          viewBox="0 0 24 24"
          fill="none"
          aria-hidden="true"
          className="shrink-0"
        >
          <path
            d="M23.5 6.2a3 3 0 0 0-2.1-2.1C19.5 3.6 12 3.6 12 3.6s-7.5 0-9.4.5A3 3 0 0 0 .5 6.2C0 8.1 0 12 0 12s0 3.9.5 5.8a3 3 0 0 0 2.1 2.1c1.9.5 9.4.5 9.4.5s7.5 0 9.4-.5a3 3 0 0 0 2.1-2.1c.5-1.9.5-5.8.5-5.8s0-3.9-.5-5.8Z"
            fill="#FF0033"
          />
          <path d="m9.6 15.5 6.3-3.5-6.3-3.5v7Z" fill="#FFFFFF" />
        </svg>
        <span>YouTube</span>
      </button>
    </div>
  );
}
