import { WebPlugin } from '@capacitor/core';
import {
  DEFAULT_SUBTITLE_SETTINGS,
  type Hasyim56SubtitlePlugin,
  type SubtitleSettingsPayload,
  type WhisperModelId,
  type WhisperModelStatus,
} from './hasyim56Subtitle';

const SUBTITLE_SETTINGS_STORAGE_KEY = 'instaflow-ai-subtitle-settings-v1';

const MODEL_CATALOG: Array<
  Pick<
    WhisperModelStatus,
    | 'modelId'
    | 'displayName'
    | 'isMultilingual'
    | 'totalBytes'
    | 'engine'
    | 'license'
    | 'licenseUrl'
    | 'supportedLanguages'
  >
> = [
  {
    modelId: 'tiny.en',
    displayName: 'Tiny (English-Only)',
    isMultilingual: false,
    totalBytes: 77_704_715,
    engine: 'whisper.cpp',
    license: 'MIT',
    licenseUrl: null,
  },
  {
    modelId: 'base.en',
    displayName: 'Base (English-Only)',
    isMultilingual: false,
    totalBytes: 147_964_211,
    engine: 'whisper.cpp',
    license: 'MIT',
    licenseUrl: null,
  },
  {
    modelId: 'tiny',
    displayName: 'Tiny (Multilingual)',
    isMultilingual: true,
    totalBytes: 77_691_713,
    engine: 'whisper.cpp',
    license: 'MIT',
    licenseUrl: null,
  },
  {
    modelId: 'base',
    displayName: 'Base (Multilingual)',
    isMultilingual: true,
    totalBytes: 147_951_465,
    engine: 'whisper.cpp',
    license: 'MIT',
    licenseUrl: null,
  },
  {
    modelId: 'small',
    displayName: 'Small (Multilingual · Advanced)',
    isMultilingual: true,
    totalBytes: 487_601_967,
    engine: 'whisper.cpp',
    license: 'MIT',
    licenseUrl: null,
  },
  {
    modelId: 'tinyasr.lightweight',
    displayName: 'TinyASR Lightweight (ID & EN)',
    isMultilingual: true,
    totalBytes: 65_446_438,
    engine: 'tinyasr',
    license: 'Apache-2.0 (TinyASR) · Silero VAD (MIT)',
    licenseUrl: 'https://www.apache.org/licenses/LICENSE-2.0',
    supportedLanguages: ['id', 'en'],
  },
];

export class Hasyim56SubtitleWeb extends WebPlugin implements Hasyim56SubtitlePlugin {
  private readSettings(): SubtitleSettingsPayload {
    try {
      if (typeof localStorage === 'undefined') return { ...DEFAULT_SUBTITLE_SETTINGS };
      const raw = localStorage.getItem(SUBTITLE_SETTINGS_STORAGE_KEY);
      if (!raw) return { ...DEFAULT_SUBTITLE_SETTINGS };
      return { ...DEFAULT_SUBTITLE_SETTINGS, ...(JSON.parse(raw) as Partial<SubtitleSettingsPayload>) };
    } catch {
      return { ...DEFAULT_SUBTITLE_SETTINGS };
    }
  }

  private writeSettings(settings: SubtitleSettingsPayload) {
    try {
      if (typeof localStorage !== 'undefined') {
        localStorage.setItem(SUBTITLE_SETTINGS_STORAGE_KEY, JSON.stringify(settings));
      }
    } catch {
      // ignore storage quota errors
    }
  }

  async getModelStatus(options?: { modelId?: WhisperModelId }): Promise<
    | WhisperModelStatus
    | {
        models: WhisperModelStatus[];
        storageUsageBytes: number;
      }
  > {
    const models: WhisperModelStatus[] = MODEL_CATALOG.map((item) => ({
      ...item,
      state: 'NOT_DOWNLOADED',
      downloadedBytes: 0,
      progressPercent: 0,
      filePath: null,
      errorMessage: null,
      isRecommendedForDevice: item.modelId === 'base',
    }));
    if (options?.modelId) {
      const found = models.find((m) => m.modelId === options.modelId) ?? models[3];
      return { ...found, storageUsageBytes: 0 };
    }
    return { models, storageUsageBytes: 0 };
  }

  async downloadModel(): Promise<WhisperModelStatus & { ok: boolean }> {
    throw new Error(
      'Native Whisper.cpp model download is available in the Android APK build (Hasyim56Subtitle).'
    );
  }

  async deleteModel(options: { modelId: WhisperModelId }): Promise<{
    ok: boolean;
    modelId: WhisperModelId;
    storageUsageBytes: number;
  }> {
    return { ok: true, modelId: options.modelId, storageUsageBytes: 0 };
  }

  async getSubtitleSettings(): Promise<SubtitleSettingsPayload> {
    return this.readSettings();
  }

  async updateSubtitleSettings(
    options: Partial<SubtitleSettingsPayload>
  ): Promise<SubtitleSettingsPayload> {
    const updated: SubtitleSettingsPayload = {
      ...this.readSettings(),
      ...options,
    };
    this.writeSettings(updated);
    return updated;
  }

  async startTranscription(): Promise<{ ok: boolean; jobId: string }> {
    const settings = this.readSettings();
    if (!settings.enabled) {
      throw new Error('AI_SUBTITLE_DISABLED: Aktifkan AI Subtitle di Settings terlebih dahulu.');
    }
    throw new Error(
      'Native Whisper.cpp transcription runs on Android APK devices; browser preview does not execute native C++/JNI.'
    );
  }

  async cancelTranscription(options?: { jobId?: string }): Promise<{
    ok: boolean;
    cancelled: boolean;
    jobId: string | null;
  }> {
    return { ok: true, cancelled: false, jobId: options?.jobId ?? null };
  }
}
