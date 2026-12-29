import { useState } from 'react';
import { Check, ExternalLink, RefreshCw } from 'lucide-react';
import type { WebUpdateReleaseInfo } from './UpdateBanner';
import type { ThemeSurface, UserSettings } from '../types/media';
import type {
  Hasyim56EngineInfo,
  Hasyim56EnvironmentValidation,
} from '../plugins/hasyim56YtDlp';
import {
  DEFAULT_SUBTITLE_SETTINGS,
  type SubtitleFormat,
  type SubtitleLanguage,
  type SubtitleMode,
  type SubtitleOutputType,
  type SubtitleSettingsPayload,
  type WhisperModelId,
  type WhisperModelStatus,
} from '../plugins/hasyim56Subtitle';
import {
  TINYASR_SPEC,
  formatBytesShort,
  formatTinyAsrProgressSummary,
} from '../utils/tinyAsrCompat';

interface SettingsViewProps {
  settings: UserSettings;
  onUpdate: (patch: Partial<UserSettings>) => void;
  nativeActive?: boolean;
  engineInfo?: Hasyim56EngineInfo | null;
  envValidation?: Hasyim56EnvironmentValidation | null;
  isValidatingEngine?: boolean;
  engineError?: string | null;
  onValidateEngine?: () => void;
  onPickSafFolder?: () => void;
  onClearSafFolder?: () => void;
  subtitleNativeAvailable?: boolean;
  subtitleModels?: WhisperModelStatus[];
  subtitleStorageBytes?: number;
  subtitleModelError?: string | null;
  onUpdateSubtitleSettings?: (patch: Partial<SubtitleSettingsPayload>) => void;
  onDownloadWhisperModel?: (modelId: WhisperModelId) => void;
  onDeleteWhisperModel?: (modelId: WhisperModelId) => void;
  instaloaderStatusSlot?: import('react').ReactNode;
  updateState?: {
    isChecking: boolean;
    currentVersion: string;
    repositoryFullName: string;
    statusMessage: string | null;
    isUpToDate: boolean;
    isRateLimited: boolean;
    release: WebUpdateReleaseInfo | null;
  };
  onCheckForUpdates?: () => void;
}

const THEME_OPTIONS: Array<{
  id: ThemeSurface;
  label: string;
  badge: string;
  description: string;
  bgHex: string;
  cardHex: string;
  accentHex: string;
  secondaryDotHex: string;
  borderHex: string;
}> = [
  {
    id: 'pitch',
    label: 'Pitch Black',
    badge: 'OLED',
    description: 'Ultra-deep obsidian canvas with crisp white accents',
    bgHex: '#080808',
    cardHex: '#151518',
    accentHex: '#ffffff',
    secondaryDotHex: '#7fd193',
    borderHex: 'rgba(255,255,255,0.16)',
  },
  {
    id: 'charcoal',
    label: 'Soft Charcoal',
    badge: 'Charcoal',
    description: 'Cozy layered charcoal surfaces with balanced contrast',
    bgHex: '#121215',
    cardHex: '#1e1e23',
    accentHex: '#ffffff',
    secondaryDotHex: '#7fd193',
    borderHex: 'rgba(255,255,255,0.20)',
  },
  {
    id: 'light',
    label: 'Minimal White',
    badge: 'Light',
    description: 'Clean porcelain surfaces with deep ink highlights',
    bgHex: '#fafafb',
    cardHex: '#ffffff',
    accentHex: '#09090b',
    secondaryDotHex: '#247a4b',
    borderHex: 'rgba(9,9,11,0.15)',
  },
  {
    id: 'dark_silver',
    label: 'Dark Silver',
    badge: 'Cartoon',
    description: 'Modern cartoon dark silver surfaces with soft pastel accents',
    bgHex: '#0d0d10',
    cardHex: '#141418',
    accentHex: '#e6e8ed',
    secondaryDotHex: '#a8e6cf',
    borderHex: 'rgba(220,226,240,0.22)',
  },
  {
    id: 'veloris',
    label: 'Veloris',
    badge: 'Obsidian Gold',
    description: 'Obsidian glass & pale-gold accents with Sora, Manrope & IBM Plex Mono',
    bgHex: '#070709',
    cardHex: '#121218',
    accentHex: '#f4e4a6',
    secondaryDotHex: '#fff8e1',
    borderHex: 'rgba(244,228,166,0.28)',
  },
];

export function SettingsView({
  settings,
  onUpdate,
  nativeActive = false,
  envValidation = null,
  onPickSafFolder,
  onClearSafFolder,
  subtitleNativeAvailable = false,
  subtitleModels = [],
  subtitleStorageBytes = 0,
  subtitleModelError = null,
  onUpdateSubtitleSettings,
  onDownloadWhisperModel,
  onDeleteWhisperModel,
  instaloaderStatusSlot,
  updateState,
  onCheckForUpdates,
}: SettingsViewProps) {
  const [fallbackChecked, setFallbackChecked] = useState(false);
  const currentTheme: ThemeSurface =
    settings.themeId ?? (settings.darkMode ? 'pitch' : 'light');
  const aiSub = settings.aiSubtitle ?? DEFAULT_SUBTITLE_SETTINGS;
  const activeOption = THEME_OPTIONS.find((opt) => opt.id === currentTheme) ?? THEME_OPTIONS[0];

  return (
    <div className="space-y-6">
      <div className="space-y-1">
        <p className="text-xs font-medium tracking-wide text-[var(--text-secondary)]">
          Preferences
        </p>
        <h1 className="font-display text-3xl font-semibold tracking-tight text-[var(--text-primary)]">
          Settings &amp; Security
        </h1>
        <p className="text-sm text-[var(--text-secondary)]">
          Customize your color theme, preview behavior, default export quality, and privacy lock.
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 items-start">
        <div className="space-y-6">
          {/* Theme Selector */}
          <section className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-5 sm:p-6 space-y-4">
            <div className="flex items-start justify-between gap-3">
              <div className="space-y-1">
                <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
                  Color Theme
                </h2>
                <p className="text-xs text-[var(--text-secondary)]">
                  Preview and switch themes directly. Saved automatically across sessions.
                </p>
              </div>
              <span className="px-3 py-1 rounded-full bg-[var(--surface-elevated)] border border-[var(--border-medium)] text-[11px] font-display font-semibold text-[var(--accent-sage)] whitespace-nowrap shrink-0">
                {activeOption.label}
              </span>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              {THEME_OPTIONS.map((option) => {
                const selected = currentTheme === option.id;
                const isVeloris = option.id === 'veloris';
                return (
                  <button
                    key={option.id}
                    type="button"
                    data-testid={`theme-option-${option.id}`}
                    onClick={() => onUpdate({ themeId: option.id })}
                    className={`${
                      isVeloris ? 'sm:col-span-2 rounded-[16px]' : 'rounded-[22px]'
                    } p-3 border text-left flex flex-col gap-2.5 transition cursor-pointer ${
                      selected
                        ? 'bg-[var(--surface-elevated)] border-[var(--accent-sage)] ring-1 ring-[var(--border-strong)]'
                        : isVeloris
                        ? 'bg-[#0c0c10] border-[rgba(244,228,166,0.20)] hover:border-[rgba(244,228,166,0.42)]'
                        : 'bg-[var(--bg-midnight)] border-[var(--border-sage)] hover:border-[var(--border-medium)]'
                    }`}
                  >
                    {/* Live Miniature Theme Preview */}
                    <div
                      className={`relative w-full ${
                        isVeloris ? 'h-22 rounded-[12px]' : 'h-18 rounded-[14px]'
                      } p-2.5 flex flex-col justify-between border overflow-hidden`}
                      style={{
                        background: isVeloris
                          ? 'radial-gradient(ellipse 80% 70% at 50% 0%, rgba(244,228,166,0.18), transparent 70%), #070709'
                          : option.bgHex,
                        borderColor: option.borderHex,
                      }}
                    >
                      <div className="flex items-center justify-between">
                        <div className="flex items-center gap-1">
                          <span
                            className="w-1.5 h-1.5 rounded-full"
                            style={{ backgroundColor: option.accentHex }}
                          />
                          <span
                            className="w-1.5 h-1.5 rounded-full"
                            style={{ backgroundColor: option.secondaryDotHex }}
                          />
                          {option.id === 'dark_silver' && (
                            <span
                              className="w-1.5 h-1.5 rounded-full"
                              style={{ backgroundColor: '#cbb4f5' }}
                            />
                          )}
                          {isVeloris && (
                            <span
                              className="w-1.5 h-1.5 rounded-full"
                              style={{ backgroundColor: '#d4ba6a' }}
                            />
                          )}
                        </div>
                        <span
                          className="text-[9px] font-semibold px-1.5 py-0.5 rounded-full"
                          style={{
                            fontFamily: isVeloris ? "'IBM Plex Mono', monospace" : undefined,
                            backgroundColor: isVeloris ? 'rgba(244,228,166,0.12)' : option.cardHex,
                            color: isVeloris ? '#fff8e1' : option.accentHex,
                            border: `1px solid ${option.borderHex}`,
                          }}
                        >
                          {option.badge}
                        </span>
                      </div>

                      <div
                        className="rounded-[9px] px-2.5 py-1.5 flex items-center justify-between border"
                        style={{
                          backgroundColor: isVeloris ? 'rgba(18,18,24,0.78)' : option.cardHex,
                          borderColor: isVeloris ? 'rgba(255,255,255,0.08)' : option.borderHex,
                        }}
                      >
                        {isVeloris ? (
                          <>
                            <div className="min-w-0">
                              <span
                                className="block text-[11px] font-semibold text-[#f5f5f7] leading-tight"
                                style={{ fontFamily: "'Sora', sans-serif" }}
                              >
                                Aa Sora Display
                              </span>
                              <span
                                className="block text-[9px] text-[#a1a1aa] leading-tight"
                                style={{ fontFamily: "'IBM Plex Mono', monospace" }}
                              >
                                Manrope · IBM Plex Mono
                              </span>
                            </div>
                            <span
                              className="px-2.5 py-1 rounded-[6px] text-[9px] font-semibold text-[#09090c] shrink-0"
                              style={{
                                fontFamily: "'Manrope', sans-serif",
                                background: 'linear-gradient(180deg, #fff8e1 0%, #f4e4a6 55%, #ebd382 100%)',
                              }}
                            >
                              Gold
                            </span>
                          </>
                        ) : (
                          <>
                            <div className="space-y-1">
                              <span
                                className="block w-8 h-1 rounded-full"
                                style={{ backgroundColor: option.accentHex }}
                              />
                              <span
                                className="block w-5 h-0.5 rounded-full opacity-55"
                                style={{ backgroundColor: option.accentHex }}
                              />
                            </div>
                            <span
                              className="w-5 h-2.5 rounded-full"
                              style={{ backgroundColor: option.accentHex }}
                            />
                          </>
                        )}
                      </div>

                      {selected && (
                        <span className="absolute top-1.5 right-1.5 w-5 h-5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] flex items-center justify-center shadow">
                          <Check className="w-3 h-3" />
                        </span>
                      )}
                    </div>

                    <div className="min-w-0 space-y-0.5">
                      <div className="flex items-center justify-between gap-2">
                        <span
                          className="font-display text-sm font-semibold text-[var(--text-primary)] truncate"
                          style={isVeloris ? { fontFamily: "'Sora', sans-serif" } : undefined}
                        >
                          {option.label}
                        </span>
                        {selected && (
                          <span className="text-[10px] font-semibold text-[var(--success)] shrink-0">
                            Active
                          </span>
                        )}
                      </div>
                      <span className="text-[11px] leading-snug text-[var(--text-secondary)] block line-clamp-2">
                        {option.description}
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          </section>

          {/* App Information & Check Version */}
          <section className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-5 sm:p-6 space-y-4">
            <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
              App Information &amp; Check Version
            </h2>

            <div className="flex flex-wrap items-center justify-between gap-4">
              <div className="flex items-center gap-3.5">
                <div className="w-13 h-13 rounded-[18px] bg-[var(--bg-midnight)] border border-[var(--border-medium)] flex items-center justify-center p-2 shrink-0">
                  <img
                    src={
                      currentTheme === 'light'
                        ? '/assets/branding/h56_logo_transparent.png'
                        : '/assets/branding/h56_logo_light.png'
                    }
                    alt="InstaFlow Icon"
                    className="w-full h-full object-contain"
                  />
                </div>
                <div>
                  <p className="font-display text-base font-semibold text-[var(--text-primary)]">
                    InstaFlow
                  </p>
                  <p className="text-xs text-[var(--text-secondary)] font-mono-tabular">
                    Version {updateState?.currentVersion || '1.2.0'}
                    {updateState?.repositoryFullName ? ` · ${updateState.repositoryFullName}` : ''}
                  </p>
                </div>
              </div>

              <button
                type="button"
                disabled={Boolean(updateState?.isChecking)}
                onClick={() => {
                  if (onCheckForUpdates) {
                    onCheckForUpdates();
                  } else {
                    setFallbackChecked(true);
                  }
                }}
                className="min-h-[38px] px-4 py-1.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] font-display text-xs font-semibold inline-flex items-center gap-1.5 hover:opacity-90 disabled:opacity-60 whitespace-nowrap cursor-pointer"
              >
                <RefreshCw className={`w-3.5 h-3.5 ${updateState?.isChecking ? 'animate-spin' : ''}`} />
                {updateState?.isChecking ? 'Checking…' : 'Check Version'}
              </button>
            </div>

            {updateState && (updateState.statusMessage || updateState.release) ? (
              <div className="bg-[var(--bg-midnight)] border border-[var(--border-sage)] rounded-2xl px-3.5 py-2.5 space-y-2">
                {updateState.statusMessage && (
                  <p
                    className={`text-xs ${
                      updateState.release
                        ? 'text-[var(--text-primary)] font-semibold'
                        : updateState.isUpToDate
                        ? 'text-[var(--success)]'
                        : 'text-[var(--text-secondary)]'
                    }`}
                  >
                    {updateState.statusMessage}
                  </p>
                )}
                {updateState.release && (
                  <>
                    <p className="text-xs text-[var(--text-secondary)]">
                      {updateState.release.description}
                    </p>
                    <a
                      href={updateState.release.htmlUrl}
                      target="_blank"
                      rel="noreferrer"
                      className="min-h-[32px] px-3 py-1 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] font-display text-xs font-semibold inline-flex items-center gap-1.5 hover:opacity-90"
                    >
                      <span>Lihat Pembaruan</span>
                      <ExternalLink className="w-3 h-3" />
                    </a>
                  </>
                )}
              </div>
            ) : fallbackChecked ? (
              <p className="text-xs text-[var(--text-secondary)] bg-[var(--bg-midnight)] border border-[var(--border-sage)] rounded-2xl px-3.5 py-2.5">
                Pemeriksaan versi belum tersedia di mode offline.
              </p>
            ) : null}

            <a
              href="https://www.instagram.com/hasyim56_modder/"
              target="_blank"
              rel="noreferrer"
              className="flex items-center justify-between gap-3 rounded-2xl bg-[var(--bg-midnight)] border border-[var(--border-sage)] px-4 py-3 hover:border-[var(--border-medium)] transition"
            >
              <div>
                <p className="text-xs text-[var(--text-secondary)]">Creator &amp; Author</p>
                <p className="text-sm font-semibold text-[var(--text-primary)]">
                  Instagram Author: @hasyim56_modder
                </p>
              </div>
              <ExternalLink className="w-4 h-4 text-[var(--text-secondary)] shrink-0" />
            </a>

            <p className="text-xs text-[var(--text-muted)]">
              Respect creator copyright and platform terms.
            </p>
          </section>
        </div>

        {/* Download, Preview & Privacy Preferences */}
        <div className="space-y-6">
          <section className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-5 sm:p-6 space-y-4">
            <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
              Download Preferences
            </h2>
            <ToggleRow
              id="setting-auto-preview"
              title="Auto Preview"
              description="Show media details and format selector immediately after inspection"
              checked={settings.autoPreview}
              onChange={(autoPreview) => onUpdate({ autoPreview })}
            />
            <div className="border-t border-[var(--border-sage)] pt-4">
              <ToggleRow
                id="setting-haptic"
                title="Haptic Feedback"
                description="Trigger subtle tactile vibration on supported mobile devices"
                checked={settings.hapticFeedback}
                onChange={(hapticFeedback) => onUpdate({ hapticFeedback })}
              />
            </div>
            <div className="border-t border-[var(--border-sage)] pt-4">
              <ToggleRow
                id="setting-biometric"
                title="Biometric App Lock"
                description="Protect app access with your device fingerprint or screen lock"
                checked={settings.biometricLock}
                onChange={(biometricLock) => onUpdate({ biometricLock })}
              />
            </div>
            <div className="border-t border-[var(--border-sage)] pt-4 flex flex-wrap items-center justify-between gap-4">
              <div>
                <label
                  htmlFor="default-format-select"
                  className="text-sm font-medium text-[var(--text-primary)] block"
                >
                  Default Export Quality
                </label>
                <p className="text-xs text-[var(--text-secondary)]">
                  Pre-selected quality when inspecting links
                </p>
              </div>
              <select
                id="default-format-select"
                value={settings.defaultFormatId}
                onChange={(e) => onUpdate({ defaultFormatId: e.target.value })}
                className="min-h-[42px] px-4 py-2 rounded-full bg-[var(--bg-midnight)] border border-[var(--border-sage)] text-sm text-[var(--text-primary)] focus:outline-none focus:border-[var(--border-strong)]"
              >
                <option value="hd_1080p">1080p Full HD MP4</option>
                <option value="sd_720p">720p HD MP4</option>
                <option value="video_480p">480p Standard MP4</option>
                <option value="video_360p">360p Compact MP4</option>
                <option value="video_240p">240p Low Data MP4</option>
                <option value="video_lowest">Lowest Available Video</option>
                <option value="audio_320k">Audio up to 320 kbps</option>
                <option value="audio_192k">Audio up to 192 kbps</option>
                <option value="audio_128k">Audio up to 128 kbps</option>
                <option value="audio_m4a">Source Audio (M4A)</option>
              </select>
            </div>
          </section>

          {nativeActive && onPickSafFolder && (
            <section className="rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-5 sm:p-6 space-y-3">
              <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
                Save Location
              </h2>
              <p className="text-xs text-[var(--text-secondary)]">
                {envValidation?.safTreeUri
                  ? `Custom Folder: ${envValidation.safTreeUri}`
                  : 'Default: Device Gallery & Music (InstaFlow folder)'}
              </p>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={onPickSafFolder}
                  className="min-h-[40px] px-4 py-2 rounded-full bg-[var(--surface-elevated)] border border-[var(--border-sage)] text-xs font-display font-semibold text-[var(--text-primary)] cursor-pointer"
                >
                  Choose Folder
                </button>
                {envValidation?.safTreeUri && onClearSafFolder && (
                  <button
                    type="button"
                    onClick={onClearSafFolder}
                    className="min-h-[40px] px-4 py-2 rounded-full bg-[var(--bg-midnight)] border border-[var(--border-sage)] text-xs font-display font-semibold text-[var(--text-secondary)] cursor-pointer"
                  >
                    Reset
                  </button>
                )}
              </div>
            </section>
          )}

          {/* Isolated AI Subtitle Section (Default OFF) */}
          <section className="veloris-spotlight rounded-[28px] bg-[var(--surface-charcoal)] border border-[var(--border-sage)] p-5 sm:p-6 space-y-4">
            <div className="flex items-center justify-between gap-2">
              <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
                AI Subtitle (Whisper.cpp)
              </h2>
              <span
                className={`text-xs font-semibold ${
                  aiSub.enabled ? 'text-[var(--accent-sage)]' : 'text-[var(--text-muted)]'
                }`}
              >
                {aiSub.enabled ? 'ON' : 'OFF'}
              </span>
            </div>

            <ToggleRow
              id="setting-ai-subtitle"
              title="Aktifkan AI Subtitle"
              description={
                aiSub.enabled
                  ? 'Transkripsi lokal Whisper.cpp & ekspor SRT/VTT aktif.'
                  : 'Nonaktif — downloader berjalan normal tanpa proses Whisper.'
              }
              checked={aiSub.enabled}
              onChange={(enabled) => {
                if (onUpdateSubtitleSettings) {
                  onUpdateSubtitleSettings({ enabled });
                } else {
                  onUpdate({ aiSubtitle: { ...aiSub, enabled } });
                }
              }}
            />

            {aiSub.enabled && (
              <div className="border-t border-[var(--border-sage)] pt-4 space-y-4">
                <div className="space-y-1.5">
                  <label
                    htmlFor="subtitle-mode-select"
                    className="text-xs font-medium text-[var(--text-secondary)] block"
                  >
                    Mode Transkripsi &amp; Terjemahan
                  </label>
                  <select
                    id="subtitle-mode-select"
                    value={aiSub.mode}
                    onChange={(e) => {
                      const mode = e.target.value as SubtitleMode;
                      const patch: Partial<SubtitleSettingsPayload> = { mode };
                      if (mode === 'en_to_id') {
                        patch.sourceLanguage = 'en';
                        patch.targetLanguage = 'id';
                      } else if (mode === 'id_to_en') {
                        patch.sourceLanguage = 'id';
                        patch.targetLanguage = 'en';
                      } else if (mode === 'auto_detect') {
                        patch.sourceLanguage = 'auto';
                      }
                      onUpdateSubtitleSettings
                        ? onUpdateSubtitleSettings(patch)
                        : onUpdate({ aiSubtitle: { ...aiSub, ...patch } });
                    }}
                    className="w-full min-h-[40px] px-3.5 py-2 rounded-full bg-[var(--bg-midnight)] border border-[var(--border-sage)] text-xs text-[var(--text-primary)] focus:outline-none focus:border-[var(--border-strong)]"
                  >
                    <option value="auto_detect">Deteksi Bahasa Otomatis</option>
                    <option value="en_to_id">Inggris ke Indonesia</option>
                    <option value="id_to_en">Indonesia ke Inggris</option>
                    <option value="original_only">Bahasa Asli / Tanpa Terjemahan</option>
                    <option value="manual">Pengaturan Bahasa Manual</option>
                  </select>
                </div>

                {aiSub.mode === 'auto_detect' && (
                  <ToggleRow
                    id="setting-ai-subtitle-auto-translate"
                    title="Terjemahkan Hasil Auto-Detect"
                    description="Terjemahkan hasil deteksi bahasa otomatis ke bahasa target"
                    checked={aiSub.translateOutputInAutoMode}
                    onChange={(translateOutputInAutoMode) =>
                      onUpdateSubtitleSettings
                        ? onUpdateSubtitleSettings({ translateOutputInAutoMode })
                        : onUpdate({ aiSubtitle: { ...aiSub, translateOutputInAutoMode } })
                    }
                  />
                )}

                {(aiSub.mode === 'original_only' || aiSub.mode === 'manual') && (
                  <div className="space-y-1.5">
                    <label
                      htmlFor="subtitle-source-lang"
                      className="text-xs font-medium text-[var(--text-secondary)] block"
                    >
                      Bahasa Sumber
                    </label>
                    <select
                      id="subtitle-source-lang"
                      value={aiSub.sourceLanguage}
                      onChange={(e) => {
                        const sourceLanguage = e.target.value as SubtitleLanguage;
                        onUpdateSubtitleSettings
                          ? onUpdateSubtitleSettings({ sourceLanguage })
                          : onUpdate({ aiSubtitle: { ...aiSub, sourceLanguage } });
                      }}
                      className="w-full min-h-[40px] px-3.5 py-2 rounded-full bg-[var(--bg-midnight)] border border-[var(--border-sage)] text-xs text-[var(--text-primary)]"
                    >
                      <option value="auto">Auto Detect</option>
                      <option value="id">Indonesian (id)</option>
                      <option value="en">English (en)</option>
                    </select>
                  </div>
                )}

                {(aiSub.mode === 'manual' ||
                  (aiSub.mode === 'auto_detect' && aiSub.translateOutputInAutoMode)) && (
                  <div className="space-y-1.5">
                    <label
                      htmlFor="subtitle-target-lang"
                      className="text-xs font-medium text-[var(--text-secondary)] block"
                    >
                      Bahasa Target Terjemahan
                    </label>
                    <select
                      id="subtitle-target-lang"
                      value={aiSub.targetLanguage === 'auto' ? 'id' : aiSub.targetLanguage}
                      onChange={(e) => {
                        const targetLanguage = e.target.value as SubtitleLanguage;
                        onUpdateSubtitleSettings
                          ? onUpdateSubtitleSettings({ targetLanguage })
                          : onUpdate({ aiSubtitle: { ...aiSub, targetLanguage } });
                      }}
                      className="w-full min-h-[40px] px-3.5 py-2 rounded-full bg-[var(--bg-midnight)] border border-[var(--border-sage)] text-xs text-[var(--text-primary)]"
                    >
                      <option value="id">Indonesian (id)</option>
                      <option value="en">English (en)</option>
                    </select>
                  </div>
                )}

                <div className="space-y-1.5">
                  <span className="text-xs font-medium text-[var(--text-secondary)] block">
                    Jenis Output Video &amp; Subtitle
                  </span>
                  <div className="grid grid-cols-3 gap-2">
                    {(
                      [
                        { id: 'hard_subtitle', label: 'Hard Sub' },
                        { id: 'soft_subtitle', label: 'Soft Sub' },
                        { id: 'subtitle_only', label: 'SRT/VTT' },
                      ] as Array<{ id: SubtitleOutputType; label: string }>
                    ).map((opt) => {
                      const active = (aiSub.outputType ?? 'hard_subtitle') === opt.id;
                      return (
                        <button
                          key={opt.id}
                          type="button"
                          onClick={() =>
                            onUpdateSubtitleSettings
                              ? onUpdateSubtitleSettings({ outputType: opt.id })
                              : onUpdate({ aiSubtitle: { ...aiSub, outputType: opt.id } })
                          }
                          className={`min-h-[38px] px-2.5 py-1.5 rounded-full border text-xs font-semibold transition cursor-pointer ${
                            active
                              ? 'bg-[var(--accent-sage)] text-[var(--accent-fg)] border-[var(--accent-sage)]'
                              : 'bg-[var(--bg-midnight)] text-[var(--text-secondary)] border-[var(--border-sage)]'
                          }`}
                        >
                          {opt.label}
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className="grid grid-cols-2 gap-2">
                  {(['srt', 'vtt'] as SubtitleFormat[]).map((fmt) => {
                    const selected = aiSub.format === fmt;
                    return (
                      <button
                        key={fmt}
                        type="button"
                        onClick={() =>
                          onUpdateSubtitleSettings
                            ? onUpdateSubtitleSettings({ format: fmt })
                            : onUpdate({ aiSubtitle: { ...aiSub, format: fmt } })
                        }
                        className={`min-h-[38px] px-3 py-1.5 rounded-full border text-xs font-semibold transition cursor-pointer ${
                          selected
                            ? 'bg-[var(--accent-sage)] text-[var(--accent-fg)] border-[var(--accent-sage)]'
                            : 'bg-[var(--bg-midnight)] text-[var(--text-secondary)] border-[var(--border-sage)]'
                        }`}
                      >
                        {fmt.toUpperCase()} (.{fmt})
                      </button>
                    );
                  })}
                </div>

                {subtitleModelError && (
                  <p className="text-xs text-red-400 bg-[var(--bg-midnight)] border border-[var(--border-sage)] rounded-2xl px-3 py-2">
                    {subtitleModelError}
                  </p>
                )}

                <div className="space-y-2">
                  <div className="flex items-center justify-between text-xs text-[var(--text-secondary)]">
                    <span>Model Whisper On-Demand</span>
                    <span>
                      {(subtitleStorageBytes / (1024 * 1024)).toFixed(1)} MB terpakai
                    </span>
                  </div>

                  {!subtitleNativeAvailable && (
                    <p className="text-xs text-[var(--text-secondary)]">
                      Eksekusi Whisper.cpp C++/JNI berjalan di APK Android native.
                    </p>
                  )}

                  {subtitleModels.map((model) => {
                    const isTinyAsr = model.engine === 'tinyasr' || model.modelId === TINYASR_SPEC.modelId;
                    const statusText =
                      model.state === 'READY'
                        ? `Siap (${formatBytesShort(model.totalBytes)})`
                        : model.state === 'DOWNLOADING'
                        ? formatTinyAsrProgressSummary({
                            progressPercent: model.progressPercent,
                            downloadedBytes: model.downloadedBytes,
                            totalBytes: model.totalBytes,
                            speedBytesPerSec: model.speedBytesPerSec,
                            etaSeconds: model.etaSeconds,
                            isResumed: model.isResumed,
                            retryAttempt: model.retryAttempt,
                            maxRetries: model.maxRetries,
                            statusMessage: model.statusMessage,
                          })
                        : model.state === 'VERIFYING'
                        ? model.statusMessage ?? 'Memverifikasi integritas model...'
                        : model.state === 'ERROR'
                        ? model.errorMessage ?? 'Gagal mengunduh model'
                        : model.state === 'CORRUPTED'
                        ? 'File rusak · Unduh ulang'
                        : `Belum diunduh (${formatBytesShort(model.totalBytes)})`;
                    return (
                    <div
                      key={model.modelId}
                      className="rounded-2xl bg-[var(--bg-midnight)] border border-[var(--border-sage)] px-3.5 py-2.5 flex items-center justify-between gap-3"
                    >
                      <div className="min-w-0">
                        <p className="text-xs font-semibold text-[var(--text-primary)] truncate">
                          {model.displayName}
                        </p>
                        <p className="text-[11px] text-[var(--text-secondary)]">
                          {statusText}
                        </p>
                        {isTinyAsr && (
                          <p className="text-[10px] text-[var(--text-muted)] mt-0.5">
                            Bahasa: id, en ·{' '}
                            <a
                              href={model.licenseUrl ?? TINYASR_SPEC.licenseUrl}
                              target="_blank"
                              rel="noreferrer"
                              className="underline hover:text-[var(--text-secondary)]"
                            >
                              {model.license ?? TINYASR_SPEC.licenseSummary}
                            </a>{' '}
                            ·{' '}
                            <a
                              href={TINYASR_SPEC.repoUrl}
                              target="_blank"
                              rel="noreferrer"
                              className="underline hover:text-[var(--text-secondary)]"
                            >
                              TinyASR Source
                            </a>
                          </p>
                        )}
                      </div>
                      <div className="flex items-center gap-1.5 shrink-0">
                        <button
                          type="button"
                          onClick={() =>
                            onUpdateSubtitleSettings
                              ? onUpdateSubtitleSettings({ modelId: model.modelId })
                              : onUpdate({ aiSubtitle: { ...aiSub, modelId: model.modelId } })
                          }
                          className={`px-2.5 py-1 rounded-full text-[11px] font-semibold cursor-pointer ${
                            aiSub.modelId === model.modelId
                              ? 'bg-[var(--accent-sage)] text-[var(--accent-fg)]'
                              : 'bg-[var(--surface-elevated)] text-[var(--text-secondary)]'
                          }`}
                        >
                          {aiSub.modelId === model.modelId ? 'Dipilih' : 'Pilih'}
                        </button>
                        {subtitleNativeAvailable && model.state !== 'READY' && onDownloadWhisperModel && (
                          <button
                            type="button"
                            onClick={() => onDownloadWhisperModel(model.modelId)}
                            className="px-2.5 py-1 rounded-full text-[11px] font-semibold bg-[var(--surface-elevated)] border border-[var(--border-sage)] text-[var(--text-primary)] cursor-pointer"
                          >
                            Unduh
                          </button>
                        )}
                        {subtitleNativeAvailable && model.state === 'READY' && onDeleteWhisperModel && (
                          <button
                            type="button"
                            onClick={() => onDeleteWhisperModel(model.modelId)}
                            className="px-2.5 py-1 rounded-full text-[11px] font-semibold text-red-400 cursor-pointer"
                          >
                            Hapus
                          </button>
                        )}
                      </div>
                    </div>
                    );
                  })}
                </div>
              </div>
            )}
          </section>
          {instaloaderStatusSlot}
        </div>
      </div>
    </div>
  );
}

function ToggleRow({
  id,
  title,
  description,
  checked,
  onChange,
}: {
  id: string;
  title: string;
  description: string;
  checked: boolean;
  onChange: (value: boolean) => void;
}) {
  return (
    <div className="flex items-center justify-between gap-4">
      <div className="space-y-0.5">
        <label htmlFor={id} className="text-sm font-medium text-[var(--text-primary)] block cursor-pointer">
          {title}
        </label>
        <p className="text-xs text-[var(--text-secondary)]">{description}</p>
      </div>
      <button
        id={id}
        type="button"
        role="switch"
        aria-checked={checked}
        onClick={() => onChange(!checked)}
        className={`relative inline-flex h-7 w-12 shrink-0 cursor-pointer items-center rounded-full border transition-colors ${
          checked
            ? 'bg-[var(--accent-sage)] border-[var(--accent-sage)]'
            : 'bg-[var(--surface-elevated)] border-[var(--border-medium)]'
        }`}
      >
        <span
          className={`inline-block h-5 w-5 rounded-full transition-transform duration-150 ${
            checked
              ? 'translate-x-6 bg-[var(--accent-fg)]'
              : 'translate-x-1 bg-[var(--text-secondary)]'
          }`}
        />
      </button>
    </div>
  );
}
