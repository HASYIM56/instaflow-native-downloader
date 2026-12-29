import { useCallback, useEffect, useState } from 'react';
import { Download, Home, Moon, Settings, Sun } from 'lucide-react';
import { HistoryView } from './components/HistoryView';
import { HomeView } from './components/HomeView';
import { OnboardingView } from './components/OnboardingView';
import { SettingsView } from './components/SettingsView';
import { UpdateBanner, type WebUpdateReleaseInfo } from './components/UpdateBanner';
import { InstaloaderSection, InstaloaderSettingsCard } from './components/InstaloaderSection';
import { BrandWordmark, GlossyOrb } from './components/BrandHeading';
import { useHasyim56YtDlp } from './hooks/useHasyim56YtDlp';
import { Hasyim56YtDlp, type Hasyim56JobEvent } from './plugins/hasyim56YtDlp';
import {
  DEFAULT_SUBTITLE_SETTINGS,
  Hasyim56Subtitle,
  isHasyim56SubtitleNativeAvailable,
  type SubtitleSettingsPayload,
  type WhisperModelId,
  type WhisperModelStatus,
} from './plugins/hasyim56Subtitle';
import type {
  ApiErrorPayload,
  DownloadJob,
  JobStatus,
  MediaMetadata,
  MediaPlatform,
  ThemeSurface,
  UserSettings,
} from './types/media';
import { parseAndValidateInstagramUrl } from './utils/instagramUrl';
import { isYouTubeUrl, parseAndValidateYouTubeUrl } from './utils/youtubeUrl';

type ActiveTab = 'home' | 'history' | 'settings';

const SETTINGS_KEY = 'instaflow-settings-v1';
const ONBOARDING_KEY = 'instaflow-onboarding-done-v1';
const DISMISSED_UPDATE_KEY = 'instaflow-dismissed-update-tag-v1';

const DEFAULT_SETTINGS: UserSettings = {
  darkMode: true,
  themeId: 'pitch',
  autoPreview: true,
  hapticFeedback: true,
  biometricLock: false,
  defaultFormatId: 'hd_1080p',
  aiSubtitle: { ...DEFAULT_SUBTITLE_SETTINGS },
};

function resolveTheme(settings: UserSettings): ThemeSurface {
  if (
    settings.themeId === 'pitch' ||
    settings.themeId === 'charcoal' ||
    settings.themeId === 'light' ||
    settings.themeId === 'dark_silver' ||
    settings.themeId === 'veloris'
  ) {
    return settings.themeId;
  }
  return settings.darkMode ? 'pitch' : 'light';
}

function loadInitialSettings(): UserSettings {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return DEFAULT_SETTINGS;
    const parsed = { ...DEFAULT_SETTINGS, ...JSON.parse(raw) } as UserSettings;
    const theme = resolveTheme(parsed);
    return {
      ...parsed,
      themeId: theme,
      darkMode: theme !== 'light',
    };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

function shouldSkipOnboarding(): boolean {
  try {
    const params = new URLSearchParams(window.location.search);
    if (params.get('autostart') === '1') return true;
    return localStorage.getItem(ONBOARDING_KEY) === '1';
  } catch {
    return false;
  }
}

export default function App() {
  const [onboardingDone, setOnboardingDone] = useState<boolean>(shouldSkipOnboarding);
  const [activeTab, setActiveTab] = useState<ActiveTab>('home');
  const [settings, setSettings] = useState<UserSettings>(loadInitialSettings);

  const [urlInput, setUrlInput] = useState('');
  const [platform, setPlatform] = useState<MediaPlatform>('INSTAGRAM');
  const [isInspecting, setIsInspecting] = useState(false);
  const [isStartingDownload, setIsStartingDownload] = useState(false);
  const [metadata, setMetadata] = useState<MediaMetadata | null>(null);
  const [selectedFormatId, setSelectedFormatId] = useState(settings.defaultFormatId);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [jobs, setJobs] = useState<DownloadJob[]>([]);
  const [activeJobId, setActiveJobId] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [subtitleModels, setSubtitleModels] = useState<WhisperModelStatus[]>([]);
  const [subtitleStorageBytes, setSubtitleStorageBytes] = useState(0);
  const [subtitleModelError, setSubtitleModelError] = useState<string | null>(null);
  const [updateState, setUpdateState] = useState<{
    isChecking: boolean;
    currentVersion: string;
    repositoryFullName: string;
    statusMessage: string | null;
    isUpToDate: boolean;
    isRateLimited: boolean;
    release: WebUpdateReleaseInfo | null;
  }>({
    isChecking: false,
    currentVersion: '',
    repositoryFullName: '',
    statusMessage: null,
    isUpToDate: false,
    isRateLimited: false,
    release: null,
  });
  const [dismissedUpdateTag, setDismissedUpdateTag] = useState<string | null>(() => {
    try {
      return localStorage.getItem(DISMISSED_UPDATE_KEY);
    } catch {
      return null;
    }
  });
  const subtitleNativeAvailable = isHasyim56SubtitleNativeAvailable();

  const handleNativeJobEvent = useCallback((event: Hasyim56JobEvent) => {
    const statusMap: Record<Hasyim56JobEvent['stage'], JobStatus> = {
      QUEUED: 'QUEUED',
      INITIALIZING: 'QUEUED',
      VALIDATING: 'FETCHING',
      EXTRACTING: 'FETCHING',
      DOWNLOADING: 'PROCESSING',
      SAVING: 'PROCESSING',
      COMPLETED: 'COMPLETED',
      FAILED: 'FAILED',
      CANCELLED: 'CANCELLED',
    };
    setJobs((prev) =>
      prev.map((j) =>
        j.id === event.jobId
          ? {
              ...j,
              status: statusMap[event.stage] ?? j.status,
              progress: Math.max(j.progress, event.progress),
              bytesDownloaded: event.bytesDownloaded || j.bytesDownloaded,
              totalBytes: event.totalBytes || j.totalBytes,
              fileName: event.fileName || j.fileName,
              downloadUrl: event.outputUri || j.downloadUrl,
              errorCode: (event.errorCode as DownloadJob['errorCode']) ?? j.errorCode,
              errorMessage: event.errorMessage ?? j.errorMessage,
              updatedAt: new Date(event.updatedAtMs || Date.now()).toISOString(),
            }
          : j
      )
    );
  }, []);

  const {
    nativeActive,
    engineInfo,
    envValidation,
    isValidating: isValidatingEngine,
    engineError,
    runInitializeAndValidate,
    pickSafFolder,
    clearSafFolder,
  } = useHasyim56YtDlp(handleNativeJobEvent);

  const activeTheme = resolveTheme(settings);

  // Sync theme attribute and class on <html> + persist
  useEffect(() => {
    const root = document.documentElement;
    root.setAttribute('data-surface', activeTheme);
    if (activeTheme !== 'light') {
      root.classList.remove('light');
      root.classList.add('dark');
    } else {
      root.classList.remove('dark');
      root.classList.add('light');
    }
    const metaTheme = document.querySelector('meta[name="theme-color"]');
    if (metaTheme) {
      metaTheme.setAttribute(
        'content',
        activeTheme === 'pitch'
          ? '#080808'
          : activeTheme === 'charcoal'
          ? '#121215'
          : activeTheme === 'dark_silver'
          ? '#0d0d10'
          : activeTheme === 'veloris'
          ? '#070709'
          : '#fafafb'
      );
    }
    try {
      localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
    } catch {
      // Ignore storage quota errors
    }
  }, [activeTheme, settings]);

  // Cursor-tracking spotlight border highlight strictly when Veloris theme is active
  useEffect(() => {
    if (activeTheme !== 'veloris') return;
    if (typeof window !== 'undefined' && window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      return;
    }
    const handleMove = (e: PointerEvent) => {
      const target = (e.target as HTMLElement | null)?.closest('.veloris-spotlight') as HTMLElement | null;
      if (!target) return;
      const rect = target.getBoundingClientRect();
      target.style.setProperty('--mouse-x', `${e.clientX - rect.left}px`);
      target.style.setProperty('--mouse-y', `${e.clientY - rect.top}px`);
    };
    window.addEventListener('pointermove', handleMove, { passive: true });
    return () => window.removeEventListener('pointermove', handleMove);
  }, [activeTheme]);

  const showToast = useCallback((msg: string) => {
    setToast(msg);
  }, []);

  useEffect(() => {
    if (!toast) return;
    const t = setTimeout(() => setToast(null), 2600);
    return () => clearTimeout(t);
  }, [toast]);

  const refreshHistory = useCallback(async () => {
    try {
      const resp = await fetch('/api/v1/history');
      if (!resp.ok) return;
      const data = (await resp.json()) as { items?: DownloadJob[] };
      if (Array.isArray(data.items)) {
        setJobs(data.items);
      }
    } catch {
      // Ignore transient network errors during poll
    }
  }, []);

  useEffect(() => {
    if (!nativeActive) {
      void refreshHistory();
    }
  }, [nativeActive, refreshHistory]);

  const checkForAppUpdates = useCallback(async (force = false) => {
    setUpdateState((prev) => ({
      ...prev,
      isChecking: true,
      isUpToDate: force ? false : prev.isUpToDate,
      isRateLimited: force ? false : prev.isRateLimited,
      statusMessage: force ? 'Memeriksa pembaruan di GitHub…' : prev.statusMessage,
    }));
    if (force) {
      setDismissedUpdateTag(null);
      try {
        localStorage.removeItem(DISMISSED_UPDATE_KEY);
      } catch {
        // ignore storage errors
      }
    }
    try {
      const resp = await fetch(`/api/v1/updates/check${force ? '?force=1' : ''}`);
      if (!resp.ok) {
        setUpdateState((prev) => ({
          ...prev,
          isChecking: false,
          isUpToDate: false,
          isRateLimited: false,
          release: force ? null : prev.release,
          statusMessage: force ? 'Gagal memeriksa pembaruan GitHub.' : prev.statusMessage,
        }));
        return;
      }
      const data = (await resp.json()) as {
        status: 'update_available' | 'up_to_date' | 'unavailable';
        currentVersion: string;
        hasUpdate: boolean;
        rateLimited: boolean;
        message: string;
        repository: { fullName: string };
        release: WebUpdateReleaseInfo | null;
      };
      setUpdateState({
        isChecking: false,
        currentVersion: data.currentVersion,
        repositoryFullName: data.repository?.fullName || '',
        statusMessage: data.message,
        isUpToDate: data.status === 'up_to_date',
        isRateLimited: Boolean(data.rateLimited),
        release: data.hasUpdate && data.release ? data.release : null,
      });
    } catch {
      setUpdateState((prev) => ({
        ...prev,
        isChecking: false,
        isUpToDate: false,
        isRateLimited: false,
        release: force ? null : prev.release,
        statusMessage: force ? 'Tidak dapat terhubung ke layanan pembaruan.' : prev.statusMessage,
      }));
    }
  }, []);

  useEffect(() => {
    if (!onboardingDone) return;
    const timer = window.setTimeout(() => {
      void checkForAppUpdates(false);
    }, 600);
    return () => window.clearTimeout(timer);
  }, [onboardingDone, checkForAppUpdates]);

  const refreshSubtitleState = useCallback(async () => {
    try {
      const [statusResp, remoteSettings] = await Promise.all([
        Hasyim56Subtitle.getModelStatus(),
        Hasyim56Subtitle.getSubtitleSettings(),
      ]);
      if ('models' in statusResp) {
        setSubtitleModels(statusResp.models);
        setSubtitleStorageBytes(statusResp.storageUsageBytes);
      }
      setSettings((prev) => ({
        ...prev,
        aiSubtitle: remoteSettings,
      }));
    } catch {
      // Non-fatal in web preview
    }
  }, []);

  useEffect(() => {
    void refreshSubtitleState();
    let handlePromise: ReturnType<typeof Hasyim56Subtitle.addListener> | null = null;
    if (subtitleNativeAvailable) {
      handlePromise = Hasyim56Subtitle.addListener('modelDownloadProgress', (updated) => {
        setSubtitleModels((prev) =>
          prev.some((m) => m.modelId === updated.modelId)
            ? prev.map((m) => (m.modelId === updated.modelId ? updated : m))
            : [...prev, updated]
        );
      });
    }
    return () => {
      void handlePromise?.then((h) => h.remove());
    };
  }, [refreshSubtitleState, subtitleNativeAvailable]);

  const hasActiveJobs =
    !nativeActive &&
    jobs.some(
      (j) => j.status === 'QUEUED' || j.status === 'FETCHING' || j.status === 'PROCESSING'
    );

  useEffect(() => {
    if (!hasActiveJobs) return;
    const timer = setInterval(() => {
      void refreshHistory();
    }, 350);
    return () => clearInterval(timer);
  }, [hasActiveJobs, refreshHistory]);

  const triggerHaptic = useCallback(() => {
    if (settings.hapticFeedback && typeof navigator !== 'undefined' && navigator.vibrate) {
      navigator.vibrate(12);
    }
  }, [settings.hapticFeedback]);

  const handlePaste = useCallback(async () => {
    if (!navigator.clipboard?.readText) {
      showToast('Clipboard access unavailable in this browser');
      return;
    }
    try {
      const text = await navigator.clipboard.readText();
      if (text.trim()) {
        const pasted = text.trim();
        setUrlInput(pasted);
        if (isYouTubeUrl(pasted)) {
          setPlatform('YOUTUBE');
        } else if (
          pasted.toLowerCase().includes('instagram.com') ||
          pasted.toLowerCase().includes('instagr.am')
        ) {
          setPlatform('INSTAGRAM');
        }
        setErrorMessage(null);
        showToast('Link pasted');
      }
    } catch {
      showToast('Allow clipboard permission to paste');
    }
  }, [showToast]);

  const handleInspect = useCallback(async () => {
    const useYouTube = isYouTubeUrl(urlInput) || (platform === 'YOUTUBE' && !urlInput.toLowerCase().includes('instagram.com') && !urlInput.toLowerCase().includes('instagr.am'));
    const normalizedUrl = (() => {
      if (useYouTube) {
        const ytCheck = parseAndValidateYouTubeUrl(urlInput);
        if (!ytCheck.ok) {
          setErrorMessage(ytCheck.error);
          return null;
        }
        setPlatform('YOUTUBE');
        return ytCheck.value.normalizedUrl;
      }
      const igCheck = parseAndValidateInstagramUrl(urlInput);
      if (!igCheck.ok) {
        setErrorMessage(igCheck.error);
        return null;
      }
      setPlatform('INSTAGRAM');
      return igCheck.value.normalizedUrl;
    })();
    if (!normalizedUrl) return;

    setIsInspecting(true);
    setErrorMessage(null);
    triggerHaptic();

    try {
      if (nativeActive) {
        const data = await Hasyim56YtDlp.inspectMedia({ url: normalizedUrl });
        setMetadata(data);
        const preferred =
          data.formats.find((f) => f.id === settings.defaultFormatId)?.id ||
          data.formats[0]?.id ||
          'hd_1080p';
        setSelectedFormatId(preferred);
        showToast('Media details loaded');
        return;
      }

      const resp = await fetch('/api/v1/media/inspect', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ url: normalizedUrl }),
      });
      if (!resp.ok) {
        const err = (await resp.json().catch(() => null)) as ApiErrorPayload | null;
        setErrorMessage(err?.message || `Inspection failed (${resp.status})`);
        return;
      }
      const data = (await resp.json()) as MediaMetadata;
      setMetadata(data);
      const preferred =
        data.formats.find((f) => f.id === settings.defaultFormatId)?.id ||
        data.formats[0]?.id ||
        'hd_1080p';
      setSelectedFormatId(preferred);
      showToast('Media details loaded');
    } catch (err) {
      setErrorMessage(
        err instanceof Error ? err.message : 'Network unavailable. Please try again.'
      );
    } finally {
      setIsInspecting(false);
    }
  }, [nativeActive, platform, urlInput, settings.defaultFormatId, showToast, triggerHaptic]);

  const handleStartDownload = useCallback(async () => {
    if (!metadata) return;
    setIsStartingDownload(true);
    setErrorMessage(null);
    triggerHaptic();

    try {
      if (nativeActive) {
        const snap = await Hasyim56YtDlp.startProcessing({
          url: metadata.normalizedUrl,
          formatId: selectedFormatId,
        });
        const fmt = metadata.formats.find((f) => f.id === selectedFormatId) ?? metadata.formats[0];
        const nativeJob: DownloadJob = {
          id: snap.jobId,
          postId: metadata.postId,
          normalizedUrl: metadata.normalizedUrl,
          mediaType: metadata.mediaType,
          formatId: selectedFormatId,
          formatLabel: fmt?.label ?? selectedFormatId,
          container: fmt?.container ?? 'mp4',
          authorHandle: metadata.authorHandle,
          caption: metadata.caption,
          status: 'QUEUED',
          progress: snap.progress,
          bytesDownloaded: snap.bytesDownloaded,
          totalBytes: fmt?.sizeBytes ?? snap.totalBytes,
          attempt: 1,
          maxAttempts: 3,
          platform: metadata.platform,
          targetFolder: metadata.targetFolder,
          createdAt: new Date().toISOString(),
          updatedAt: new Date().toISOString(),
        };
        setActiveJobId(nativeJob.id);
        setJobs((prev) => [nativeJob, ...prev.filter((p) => p.id !== nativeJob.id)]);
        showToast('Download started');
        return;
      }

      const resp = await fetch('/api/v1/downloads', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          url: metadata.normalizedUrl,
          formatId: selectedFormatId,
        }),
      });
      if (!resp.ok) {
        const err = (await resp.json().catch(() => null)) as ApiErrorPayload | null;
        setErrorMessage(err?.message || `Download failed (${resp.status})`);
        return;
      }
      const job = (await resp.json()) as DownloadJob;
      setActiveJobId(job.id);
      setJobs((prev) => [job, ...prev.filter((p) => p.id !== job.id)]);
      showToast('Download queued');
    } catch (err) {
      setErrorMessage(
        err instanceof Error ? err.message : 'Network unavailable. Unable to start download.'
      );
    } finally {
      setIsStartingDownload(false);
    }
  }, [nativeActive, metadata, selectedFormatId, showToast, triggerHaptic]);

  const handleCancelJob = useCallback(
    async (jobId: string) => {
      if (nativeActive) {
        await Hasyim56YtDlp.cancelProcessing({ jobId });
        setJobs((prev) =>
          prev.map((j) => (j.id === jobId ? { ...j, status: 'CANCELLED' } : j))
        );
        showToast('Download cancelled');
        return;
      }
      await fetch(`/api/v1/downloads/${encodeURIComponent(jobId)}/cancel`, { method: 'POST' });
      await refreshHistory();
      showToast('Download cancelled');
    },
    [nativeActive, refreshHistory, showToast]
  );

  const handleRetryJob = useCallback(
    async (jobId: string) => {
      if (nativeActive) {
        const existing = jobs.find((j) => j.id === jobId);
        if (!existing) return;
        try {
          const snap = await Hasyim56YtDlp.startProcessing({
            url: existing.normalizedUrl,
            formatId: existing.formatId,
          });
          setActiveJobId(snap.jobId);
          setJobs((prev) =>
            prev.map((j) =>
              j.id === jobId
                ? {
                    ...j,
                    id: snap.jobId,
                    status: 'QUEUED',
                    progress: snap.progress,
                    bytesDownloaded: snap.bytesDownloaded,
                    totalBytes: j.totalBytes || snap.totalBytes,
                    attempt: j.attempt + 1,
                    errorCode: undefined,
                    errorMessage: undefined,
                    updatedAt: new Date().toISOString(),
                  }
                : j
            )
          );
          showToast('Retrying download');
        } catch (err) {
          showToast(err instanceof Error ? err.message : 'Unable to retry download');
        }
        return;
      }
      await fetch(`/api/v1/downloads/${encodeURIComponent(jobId)}/retry`, { method: 'POST' });
      await refreshHistory();
      showToast('Retrying download');
    },
    [jobs, nativeActive, refreshHistory, showToast]
  );

  const handleDeleteJob = useCallback(
    async (jobId: string) => {
      if (!nativeActive) {
        await fetch(`/api/v1/history/${encodeURIComponent(jobId)}`, { method: 'DELETE' });
      }
      setJobs((prev) => prev.filter((j) => j.id !== jobId));
      if (activeJobId === jobId) setActiveJobId(null);
      showToast('Removed from history');
    },
    [activeJobId, nativeActive, showToast]
  );

  const handleClearHistory = useCallback(async () => {
    if (!nativeActive) {
      await fetch('/api/v1/history', { method: 'DELETE' });
    }
    setJobs([]);
    setActiveJobId(null);
    showToast('History cleared');
  }, [nativeActive, showToast]);

  const updateSettings = useCallback((patch: Partial<UserSettings>) => {
    setSettings((prev) => {
      const next = { ...prev, ...patch };
      if (patch.themeId) {
        next.darkMode = patch.themeId !== 'light';
      } else if (typeof patch.darkMode === 'boolean') {
        next.themeId = patch.darkMode ? 'pitch' : 'light';
      }
      return next;
    });
  }, []);

  const handleUpdateSubtitleSettings = useCallback(
    async (patch: Partial<SubtitleSettingsPayload>) => {
      setSubtitleModelError(null);
      try {
        const updated = await Hasyim56Subtitle.updateSubtitleSettings(patch);
        updateSettings({ aiSubtitle: updated });
      } catch (err) {
        setSubtitleModelError(
          err instanceof Error ? err.message : 'Gagal memperbarui pengaturan AI Subtitle.'
        );
      }
    },
    [updateSettings]
  );

  const handleDownloadWhisperModel = useCallback(
    async (modelId: WhisperModelId) => {
      setSubtitleModelError(null);
      try {
        await Hasyim56Subtitle.downloadModel({ modelId });
        await refreshSubtitleState();
        showToast(`Model ${modelId} siap digunakan`);
      } catch (err) {
        setSubtitleModelError(err instanceof Error ? err.message : 'Gagal mengunduh model');
      }
    },
    [refreshSubtitleState, showToast]
  );

  const handleDeleteWhisperModel = useCallback(
    async (modelId: WhisperModelId) => {
      setSubtitleModelError(null);
      try {
        await Hasyim56Subtitle.deleteModel({ modelId });
        await refreshSubtitleState();
        showToast(`Model ${modelId} dihapus`);
      } catch (err) {
        setSubtitleModelError(err instanceof Error ? err.message : 'Gagal menghapus model');
      }
    },
    [refreshSubtitleState, showToast]
  );

  if (!onboardingDone) {
    return (
      <OnboardingView
        onComplete={() => {
          try {
            localStorage.setItem(ONBOARDING_KEY, '1');
          } catch {
            // ignore
          }
          setOnboardingDone(true);
        }}
      />
    );
  }

  const activeJob = jobs.find((j) => j.id === activeJobId) || jobs[0] || null;
  const activeCount = jobs.filter(
    (j) => j.status === 'QUEUED' || j.status === 'FETCHING' || j.status === 'PROCESSING'
  ).length;

  return (
    <div className="relative min-h-screen bg-[var(--bg-obsidian)] text-[var(--text-primary)] pb-24 md:pb-12 overflow-x-hidden">
      {/* Ambient background glow (Obsidian + pale-gold mesh & grid in Veloris, soft blobs in legacy themes) */}
      {activeTheme === 'veloris' ? (
        <div className="veloris-ambient-layer" aria-hidden="true">
          <div className="veloris-ambient-mesh" />
          <div className="veloris-ambient-grid" />
          <div className="veloris-film-grain" />
        </div>
      ) : (
        <div className="pointer-events-none fixed inset-0 overflow-hidden z-0" aria-hidden="true">
          <div
            className="absolute -top-24 -left-24 w-96 h-96 rounded-full blur-3xl"
            style={{ backgroundColor: 'var(--blob-tint)' }}
          />
          <div
            className="absolute -bottom-24 -right-20 w-80 h-80 rounded-full blur-3xl"
            style={{ backgroundColor: 'var(--blob-tint)' }}
          />
        </div>
      )}

      {/* Floating Pill Navbar matching mochi.ui */}
      <header className="sticky top-4 z-30 px-4 sm:px-6">
        <div
          className="max-w-5xl mx-auto h-16 px-4 sm:px-5 rounded-full border border-[var(--border-sage)] flex items-center justify-between gap-4 backdrop-blur-xl"
          style={{
            backgroundColor: 'var(--bg-glass)',
            boxShadow: 'var(--shadow-card)',
          }}
        >
          <button
            type="button"
            onClick={() => setActiveTab('home')}
            className="whitespace-nowrap shrink-0 inline-flex items-center gap-2.5 cursor-pointer"
          >
            <GlossyOrb size="xs" />
            <BrandWordmark className="text-[1.2rem]" />
          </button>

          <nav className="hidden md:flex items-center gap-1.5" aria-label="Primary navigation">
            {(
              [
                { id: 'home', label: 'Downloader' },
                { id: 'history', label: 'History' },
                { id: 'settings', label: 'Settings' },
              ] as const
            ).map((item) => {
              const active = activeTab === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => setActiveTab(item.id)}
                  className={`px-4 py-2 rounded-full text-sm font-medium transition-all whitespace-nowrap shrink-0 cursor-pointer ${
                    active
                      ? activeTheme === 'veloris'
                        ? 'veloris-nav-active font-semibold'
                        : 'bg-[var(--accent-sage)] text-[var(--accent-fg)] font-semibold'
                      : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--surface-elevated)]'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          <button
            type="button"
            onClick={() => {
              const next: ThemeSurface =
                activeTheme === 'pitch'
                  ? 'charcoal'
                  : activeTheme === 'charcoal'
                  ? 'light'
                  : activeTheme === 'light'
                  ? 'dark_silver'
                  : activeTheme === 'dark_silver'
                  ? 'veloris'
                  : 'pitch';
              updateSettings({ themeId: next });
              showToast(
                `Theme: ${
                  next === 'pitch'
                    ? 'Pitch Black'
                    : next === 'charcoal'
                    ? 'Soft Charcoal'
                    : next === 'dark_silver'
                    ? 'Dark Silver'
                    : next === 'veloris'
                    ? 'Veloris'
                    : 'Minimal White'
                }`
              );
            }}
            aria-label="Switch color theme"
            className="min-h-[40px] px-3.5 rounded-full bg-[var(--surface-elevated)] border border-[var(--border-sage)] text-[var(--text-primary)] inline-flex items-center justify-center gap-2 text-xs font-medium hover:border-[var(--border-medium)] whitespace-nowrap shrink-0 cursor-pointer transition"
          >
            {activeTheme === 'light' ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
            <span className="hidden sm:inline font-display">
              {activeTheme === 'pitch'
                ? 'Pitch'
                : activeTheme === 'charcoal'
                ? 'Charcoal'
                : activeTheme === 'dark_silver'
                ? 'Dark Silver'
                : activeTheme === 'veloris'
                ? 'Veloris'
                : 'Light'}
            </span>
          </button>
        </div>
      </header>

      {updateState.release && updateState.release.displayTag !== dismissedUpdateTag && (
        <div className="relative z-20 px-4 sm:px-6">
          <UpdateBanner
            release={updateState.release}
            onDismiss={() => {
              const tag = updateState.release?.displayTag ?? null;
              setDismissedUpdateTag(tag);
              if (tag) {
                try {
                  localStorage.setItem(DISMISSED_UPDATE_KEY, tag);
                } catch {
                  // ignore storage errors
                }
              }
            }}
          />
        </div>
      )}

      <main className="relative z-10 max-w-5xl mx-auto px-5 sm:px-8 pt-10 pb-8">
        {activeTab === 'home' && (
          <HomeView
            urlInput={urlInput}
            platform={platform}
            isInspecting={isInspecting}
            isStartingDownload={isStartingDownload}
            metadata={metadata}
            selectedFormatId={selectedFormatId}
            activeJob={activeJob}
            errorMessage={errorMessage}
            autoPreview={settings.autoPreview}
            onUrlChange={(val) => {
              setUrlInput(val);
              if (isYouTubeUrl(val)) {
                setPlatform('YOUTUBE');
              } else if (
                val.toLowerCase().includes('instagram.com') ||
                val.toLowerCase().includes('instagr.am')
              ) {
                setPlatform('INSTAGRAM');
              }
              setErrorMessage(null);
            }}
            onPlatformChange={(nextPlatform) => {
              setPlatform(nextPlatform);
              setErrorMessage(null);
            }}
            onPaste={handlePaste}
            onInspect={handleInspect}
            onSelectFormat={setSelectedFormatId}
            onStartDownload={handleStartDownload}
            onCancelJob={handleCancelJob}
            onRetryJob={handleRetryJob}
            onNavigateHistory={() => setActiveTab('history')}
            instaloaderSlot={
              platform === 'INSTAGRAM' ? (
                <InstaloaderSection urlInput={urlInput} onToast={showToast} />
              ) : undefined
            }
          />
        )}

        {activeTab === 'history' && (
          <HistoryView
            jobs={jobs}
            onCancel={handleCancelJob}
            onRetry={handleRetryJob}
            onDelete={handleDeleteJob}
            onClearAll={handleClearHistory}
          />
        )}

        {activeTab === 'settings' && (
          <SettingsView
            settings={{ ...settings, themeId: activeTheme }}
            onUpdate={updateSettings}
            nativeActive={nativeActive}
            engineInfo={engineInfo}
            envValidation={envValidation}
            isValidatingEngine={isValidatingEngine}
            engineError={engineError}
            onValidateEngine={() => void runInitializeAndValidate()}
            onPickSafFolder={() => void pickSafFolder()}
            onClearSafFolder={() => void clearSafFolder()}
            subtitleNativeAvailable={subtitleNativeAvailable}
            subtitleModels={subtitleModels}
            subtitleStorageBytes={subtitleStorageBytes}
            subtitleModelError={subtitleModelError}
            onUpdateSubtitleSettings={(patch) => void handleUpdateSubtitleSettings(patch)}
            onDownloadWhisperModel={(modelId) => void handleDownloadWhisperModel(modelId)}
            onDeleteWhisperModel={(modelId) => void handleDeleteWhisperModel(modelId)}
            instaloaderStatusSlot={<InstaloaderSettingsCard />}
            updateState={updateState}
            onCheckForUpdates={() => void checkForAppUpdates(true)}
          />
        )}
      </main>

      {/* Mobile Floating Pill Bottom Navigation */}
      <div className="md:hidden fixed bottom-3 left-4 right-4 z-40">
        <nav
          aria-label="Mobile navigation"
          className="rounded-full border border-[var(--border-medium)] p-1.5 grid grid-cols-3 backdrop-blur-xl"
          style={{
            backgroundColor: 'var(--bg-glass)',
            boxShadow: 'var(--shadow-card)',
          }}
        >
          {(
            [
              { id: 'home', label: 'Home', Icon: Home, badge: 0 },
              { id: 'history', label: 'History', Icon: Download, badge: activeCount },
              { id: 'settings', label: 'Settings', Icon: Settings, badge: 0 },
            ] as const
          ).map(({ id, label, Icon, badge }) => {
            const active = activeTab === id;
            return (
              <button
                key={id}
                type="button"
                onClick={() => setActiveTab(id)}
                className={`relative flex items-center justify-center gap-1.5 py-2.5 rounded-full text-xs font-display font-medium transition cursor-pointer ${
                  active
                    ? activeTheme === 'veloris'
                      ? 'veloris-nav-active font-semibold'
                      : 'bg-[var(--accent-sage)] text-[var(--accent-fg)] font-semibold'
                    : 'text-[var(--text-secondary)]'
                }`}
              >
                <Icon className="w-4 h-4" />
                <span>{label}</span>
                {badge > 0 && (
                  <span
                    className={`ml-0.5 px-1.5 py-0.5 rounded-full text-[10px] leading-none font-mono-tabular ${
                      active
                        ? 'bg-[var(--accent-fg)] text-[var(--accent-sage)]'
                        : 'bg-[var(--accent-sage)] text-[var(--accent-fg)]'
                    }`}
                  >
                    {badge}
                  </span>
                )}
              </button>
            );
          })}
        </nav>
      </div>

      {toast && (
        <div
          role="status"
          className="fixed bottom-20 md:bottom-6 right-5 z-50 px-4 py-2.5 rounded-full bg-[var(--accent-sage)] text-[var(--accent-fg)] font-display text-xs font-medium shadow-lg whitespace-nowrap inline-flex items-center gap-2"
        >
          <span>✦</span>
          <span>{toast}</span>
        </div>
      )}
    </div>
  );
}
