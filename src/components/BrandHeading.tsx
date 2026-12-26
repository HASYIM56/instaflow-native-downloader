interface GlossyOrbProps {
  size?: 'xs' | 'sm' | 'md' | 'lg';
  className?: string;
}

const ORB_SIZES = {
  xs: {
    wrapper: 'w-7 h-7',
    gap: 'gap-[5px]',
    eye: 'w-[2.5px] h-[6px]',
    smallGaze: true,
    animateFloat: false,
  },
  sm: {
    wrapper: 'w-16 h-16 sm:w-[76px] sm:h-[76px]',
    gap: 'gap-[10px]',
    eye: 'w-[6px] h-[13px]',
    smallGaze: true,
    animateFloat: true,
  },
  md: {
    wrapper: 'w-24 h-24 sm:w-28 sm:h-28',
    gap: 'gap-[14px]',
    eye: 'w-[9px] h-[19px]',
    smallGaze: false,
    animateFloat: true,
  },
  lg: {
    wrapper: 'w-32 h-32 sm:w-40 sm:h-40',
    gap: 'gap-[18px] sm:gap-[22px]',
    eye: 'w-[11px] h-[24px] sm:w-[14px] sm:h-[29px]',
    smallGaze: false,
    animateFloat: true,
  },
} as const;

/**
 * Expressive glossy dark-graphite orb character with specular highlight,
 * cyan rim glow, continuous gentle floating, gaze shifting, and organic blinking.
 */
export function GlossyOrb({ size = 'md', className = '' }: GlossyOrbProps) {
  const cfg = ORB_SIZES[size];
  return (
    <div
      className={`${cfg.animateFloat ? 'brand-orb-float' : 'relative shrink-0'} ${cfg.wrapper} ${className}`}
      role="img"
      aria-label="InstaFlow expressive orb character"
    >
      <div className="brand-orb-sphere">
        <div
          className={`brand-orb-eyes-track ${cfg.smallGaze ? 'brand-orb-eyes-track--sm' : ''} ${cfg.gap}`}
        >
          <span className={`brand-orb-eye ${cfg.eye}`} />
          <span className={`brand-orb-eye ${cfg.eye}`} />
        </div>
      </div>
    </div>
  );
}

interface BrandWordmarkProps {
  className?: string;
  asHeading?: boolean;
  subtext?: string | null;
  subtextClassName?: string;
}

/**
 * Official InstaFlow dual-typeface wordmark:
 * - "Insta" in Fredoka SemiBold with white-to-silver gradient & soft stroke
 * - "Flow" in Pixelify Sans Bold with cyan gradient & glow
 * - Optional uppercase Inter subtext with wide tracking
 */
export function BrandWordmark({
  className = 'text-2xl',
  asHeading = false,
  subtext = null,
  subtextClassName = 'text-[10px] sm:text-xs mt-1.5',
}: BrandWordmarkProps) {
  const wordmark = (
    <span className={`brand-wordmark ${className}`} aria-label="InstaFlow">
      <span className="brand-wordmark-insta">Insta</span>
      <span className="brand-wordmark-flow">Flow</span>
    </span>
  );

  return (
    <div className="flex flex-col items-start select-none">
      {asHeading ? <h1 className="m-0 leading-none">{wordmark}</h1> : wordmark}
      {subtext && <p className={`brand-subtext ${subtextClassName}`}>{subtext}</p>}
    </div>
  );
}

interface BrandHeadingBannerProps {
  variant?: 'hero' | 'compact';
  subtext?: string;
  className?: string;
}

/**
 * Full visual branding lockup matching instaflow_branding_heading_a1435ecb.html.
 * Adapts across desktop and mobile while keeping ambient glow contained and conflict-free.
 */
export function BrandHeadingBanner({
  variant = 'compact',
  subtext = 'Native Downloader',
  className = '',
}: BrandHeadingBannerProps) {
  const isHero = variant === 'hero';
  return (
    <div
      className={`veloris-spotlight relative overflow-hidden rounded-[28px] border border-[var(--border-sage)] bg-[var(--surface-charcoal)] ${
        isHero ? 'px-6 py-8 sm:px-9 sm:py-10' : 'px-5 py-5 sm:px-6 sm:py-6'
      } ${className}`}
      style={{ boxShadow: 'var(--shadow-card)' }}
    >
      <div
        className="brand-ambient-glow pointer-events-none absolute top-1/2 left-1/2 w-[85%] h-[135%] rounded-full z-0"
        aria-hidden="true"
      />
      <div
        className={`relative z-10 flex items-center justify-between ${
          isHero
            ? 'flex-col-reverse sm:flex-row gap-6 sm:gap-8 text-center sm:text-left'
            : 'gap-4'
        }`}
      >
        <div
          className={`flex flex-col ${
            isHero ? 'items-center sm:items-start' : 'items-start min-w-0'
          } select-none`}
        >
          {isHero ? (
            <h1
              className="brand-wordmark text-[3.1rem] sm:text-[3.75rem] leading-none"
              aria-label="InstaFlow"
            >
              <span className="brand-wordmark-insta">Insta</span>
              <span className="brand-wordmark-flow">Flow</span>
            </h1>
          ) : (
            <div
              className="brand-wordmark text-[2.25rem] sm:text-[2.75rem] leading-none"
              aria-label="InstaFlow"
            >
              <span className="brand-wordmark-insta">Insta</span>
              <span className="brand-wordmark-flow">Flow</span>
            </div>
          )}
          <p
            className={`brand-subtext ${
              isHero
                ? 'mt-3 text-[11px] sm:text-xs pl-[0.35em] sm:pl-0.5'
                : 'mt-2 text-[10px] sm:text-[11px] pl-0.5 truncate max-w-full'
            }`}
          >
            {subtext}
          </p>
        </div>

        <GlossyOrb size={isHero ? 'md' : 'sm'} />
      </div>
    </div>
  );
}
