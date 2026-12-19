import { Capacitor, registerPlugin, type PluginListenerHandle } from '@capacitor/core';
import type { MediaMetadata } from '../types/media';

export const HASYIM56_PLUGIN_NAME = 'Hasyim56YtDlp' as const;
export const HASYIM56_PLUGIN_SIGNATURE = 'hasyim56' as const;

export type Hasyim56JobStage =
  | 'QUEUED'
  | 'INITIALIZING'
  | 'VALIDATING'
  | 'EXTRACTING'
  | 'DOWNLOADING'
  | 'SAVING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED';

export type Hasyim56EventName =
  | 'hasyim56_status'
  | 'hasyim56_progress'
  | 'hasyim56_stage'
  | 'hasyim56_result'
  | 'hasyim56_error';

export interface Hasyim56InitializeResult {
  ok: boolean;
  initialized: boolean;
  engineId: string;
  pluginSignature: typeof HASYIM56_PLUGIN_SIGNATURE;
  workDir: string;
  pythonVersion: string;
  ytDlpVersion: string | null;
  ffmpegAvailable: boolean;
}

export interface Hasyim56EngineInfo {
  ok: boolean;
  initialized: boolean;
  engineId: string;
  pluginSignature: typeof HASYIM56_PLUGIN_SIGNATURE;
  executionMode: string;
  workDir: string;
  pythonVersion: string;
  opensslVersion: string;
  ytDlpAvailable: boolean;
  ytDlpVersion: string | null;
  ffmpegAvailable: boolean;
  activeJobs?: number;
  maxConcurrentJobs?: number;
  safTreeConfigured?: boolean;
}

export interface Hasyim56DependencyStatus {
  available: boolean;
  version: string | null;
  optional: boolean;
  note: string;
  error?: string;
}

export interface Hasyim56EnvironmentValidation {
  ok: boolean;
  ready: boolean;
  engineId: string;
  pluginSignature: typeof HASYIM56_PLUGIN_SIGNATURE;
  pluginClass?: string;
  workDir: string;
  storageWritable: boolean;
  pythonVersion: string;
  opensslVersion: string;
  platform: string;
  ytDlpAvailable: boolean;
  ytDlpVersion: string | null;
  certifiAvailable: boolean;
  ffmpegAvailable: boolean;
  ffmpegLocation: string | null;
  safTreeUri?: string | null;
  dependencies: Record<string, Hasyim56DependencyStatus>;
  limitations: string[];
}

export interface Hasyim56StartProcessingOptions {
  url: string;
  formatId?: string;
  timeoutMs?: number;
  jobId?: string;
}

export interface Hasyim56JobEvent {
  pluginSignature: typeof HASYIM56_PLUGIN_SIGNATURE;
  jobId: string;
  url: string;
  formatId: string;
  stage: Hasyim56JobStage;
  status: Hasyim56JobStage;
  progress: number;
  bytesDownloaded: number;
  totalBytes: number;
  message: string;
  outputUri?: string;
  storageMode?: string;
  fileName?: string;
  errorCode?: string;
  errorMessage?: string;
  updatedAtMs: number;
}

export interface Hasyim56CancelResult {
  pluginSignature: typeof HASYIM56_PLUGIN_SIGNATURE;
  jobId: string;
  cancelled: boolean;
  snapshot?: Hasyim56JobEvent;
}

export interface Hasyim56StorageDirectoryResult {
  pluginSignature: typeof HASYIM56_PLUGIN_SIGNATURE;
  selected: boolean;
  treeUri: string | null;
}

export interface Hasyim56ClearStorageResult {
  pluginSignature: typeof HASYIM56_PLUGIN_SIGNATURE;
  cleared: boolean;
}

export interface Hasyim56YtDlpPlugin {
  initialize(): Promise<Hasyim56InitializeResult>;
  getEngineInfo(): Promise<Hasyim56EngineInfo>;
  validateEnvironment(): Promise<Hasyim56EnvironmentValidation>;
  inspectMedia(options: { url: string }): Promise<MediaMetadata & { ok: boolean; pluginSignature: string }>;
  startProcessing(options: Hasyim56StartProcessingOptions): Promise<Hasyim56JobEvent>;
  cancelProcessing(options: { jobId: string }): Promise<Hasyim56CancelResult>;
  getJobStatus(options?: { jobId?: string }): Promise<Hasyim56JobEvent | { pluginSignature: string; jobs: Hasyim56JobEvent[] }>;
  pickStorageDirectory(): Promise<Hasyim56StorageDirectoryResult>;
  clearStorageDirectory(): Promise<Hasyim56ClearStorageResult>;
  addListener(
    eventName: Hasyim56EventName,
    listenerFunc: (event: Hasyim56JobEvent) => void
  ): Promise<PluginListenerHandle>;
  removeAllListeners(): Promise<void>;
}

export const Hasyim56YtDlp = registerPlugin<Hasyim56YtDlpPlugin>(HASYIM56_PLUGIN_NAME, {
  web: () => import('./hasyim56YtDlp.web').then((m) => new m.Hasyim56YtDlpWeb()),
});

export function isHasyim56NativePlatform(): boolean {
  return Capacitor.isNativePlatform() && Capacitor.isPluginAvailable(HASYIM56_PLUGIN_NAME);
}
