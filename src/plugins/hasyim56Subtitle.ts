import { Capacitor, registerPlugin, type PluginListenerHandle } from '@capacitor/core';

export const HASYIM56_SUBTITLE_PLUGIN_NAME = 'Hasyim56Subtitle' as const;

export type AsrEngineId = 'whisper.cpp' | 'tinyasr';
export type WhisperModelId = 'tiny.en' | 'base.en' | 'tiny' | 'base' | 'small' | 'tinyasr.lightweight';
export type SubtitleMode = 'auto_detect' | 'en_to_id' | 'id_to_en' | 'original_only' | 'manual';
export type SubtitleLanguage = 'auto' | 'id' | 'en';
export type SubtitleFormat = 'srt' | 'vtt';
export type SubtitleOutputType = 'hard_subtitle' | 'soft_subtitle' | 'subtitle_only';

export type WhisperModelState =
  | 'NOT_DOWNLOADED'
  | 'DOWNLOADING'
  | 'VERIFYING'
  | 'READY'
  | 'CORRUPTED'
  | 'ERROR';

export type SubtitlePipelineStage =
  | 'IDLE'
  | 'PREPARING_VIDEO'
  | 'EXTRACTING_AUDIO'
  | 'LOADING_MODEL'
  | 'DETECTING_LANGUAGE'
  | 'TRANSCRIBING'
  | 'TRANSLATING'
  | 'GENERATING_SUBTITLE'
  | 'PROCESSING_VIDEO'
  | 'VALIDATING_OUTPUT'
  | 'SAVING_RESULT'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED';

export type Hasyim56SubtitleEventName =
  | 'modelDownloadProgress'
  | 'transcriptionProgress'
  | 'translationProgress'
  | 'subtitleCompleted'
  | 'subtitleError';

export interface WhisperModelStatus {
  modelId: WhisperModelId;
  displayName: string;
  isMultilingual: boolean;
  state: WhisperModelState;
  downloadedBytes: number;
  totalBytes: number;
  progressPercent: number;
  filePath?: string | null;
  errorMessage?: string | null;
  isRecommendedForDevice?: boolean;
  storageUsageBytes?: number;
  engine?: AsrEngineId;
  speedBytesPerSec?: number;
  etaSeconds?: number | null;
  retryAttempt?: number;
  maxRetries?: number;
  statusMessage?: string | null;
  isResumed?: boolean;
  license?: string;
  licenseUrl?: string | null;
  supportedLanguages?: string[];
}

export interface SubtitleSettingsPayload {
  enabled: boolean;
  modelId: WhisperModelId;
  mode: SubtitleMode;
  sourceLanguage: SubtitleLanguage;
  targetLanguage: SubtitleLanguage;
  translateOutputInAutoMode: boolean;
  format: SubtitleFormat;
  outputType?: SubtitleOutputType;
}

export interface SubtitleJobResultPayload {
  outputUri: string;
  fileName: string;
  format: SubtitleFormat;
  detectedSourceLanguage: string;
  targetLanguage?: string | null;
  segmentCount: number;
  translationApplied: boolean;
  outputType?: SubtitleOutputType;
  videoOutputUri?: string | null;
  videoFileName?: string | null;
  subtitleOutputUri?: string | null;
  subtitleFileName?: string | null;
  outputSizeBytes?: number;
  audioPreserved?: boolean;
}

export interface SubtitleJobEvent {
  jobId: string;
  mediaTitle: string;
  sourceUri: string;
  stage: SubtitlePipelineStage;
  stageLabel: string;
  progressPercent: number | null;
  detectedLanguage?: string | null;
  languageConfidence?: number | null;
  lowConfidenceWarning?: string | null;
  errorCode?: string | null;
  errorMessage?: string | null;
  result?: SubtitleJobResultPayload;
}

export interface TranslationProgressEvent {
  jobId: string;
  completed: number;
  total: number;
  progress: number;
}

export interface Hasyim56SubtitlePlugin {
  getModelStatus(options?: { modelId?: WhisperModelId }): Promise<
    | WhisperModelStatus
    | {
        models: WhisperModelStatus[];
        storageUsageBytes: number;
      }
  >;
  downloadModel(options: { modelId: WhisperModelId }): Promise<WhisperModelStatus & { ok: boolean }>;
  deleteModel(options: { modelId: WhisperModelId }): Promise<{
    ok: boolean;
    modelId: WhisperModelId;
    storageUsageBytes: number;
  }>;
  getSubtitleSettings(): Promise<SubtitleSettingsPayload>;
  updateSubtitleSettings(
    options: Partial<SubtitleSettingsPayload>
  ): Promise<SubtitleSettingsPayload>;
  startTranscription(options: {
    sourceUri: string;
    mediaTitle?: string;
    outputType?: SubtitleOutputType;
  }): Promise<{ ok: boolean; jobId: string }>;
  cancelTranscription(options?: { jobId?: string }): Promise<{
    ok: boolean;
    cancelled: boolean;
    jobId: string | null;
  }>;
  addListener(
    eventName: 'modelDownloadProgress',
    listenerFunc: (event: WhisperModelStatus) => void
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'transcriptionProgress' | 'subtitleCompleted' | 'subtitleError',
    listenerFunc: (event: SubtitleJobEvent) => void
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'translationProgress',
    listenerFunc: (event: TranslationProgressEvent) => void
  ): Promise<PluginListenerHandle>;
  removeAllListeners(): Promise<void>;
}

export const Hasyim56Subtitle = registerPlugin<Hasyim56SubtitlePlugin>(
  HASYIM56_SUBTITLE_PLUGIN_NAME,
  {
    web: () => import('./hasyim56Subtitle.web').then((m) => new m.Hasyim56SubtitleWeb()),
  }
);

export function isHasyim56SubtitleNativeAvailable(): boolean {
  return Capacitor.isNativePlatform() && Capacitor.isPluginAvailable(HASYIM56_SUBTITLE_PLUGIN_NAME);
}

export const DEFAULT_SUBTITLE_SETTINGS: SubtitleSettingsPayload = {
  enabled: false,
  modelId: 'base',
  mode: 'auto_detect',
  sourceLanguage: 'auto',
  targetLanguage: 'id',
  translateOutputInAutoMode: false,
  format: 'srt',
  outputType: 'hard_subtitle',
};
