/**
 * Pure TypeScript specification & compatibility helpers for TinyASR Lightweight.
 *
 * Official sources:
 * - GitHub: https://github.com/dkaraush/tinyasr
 * - Native C API headers: https://github.com/dkaraush/tinyasr/tree/main/include
 * - Hugging Face models: https://huggingface.co/TelegramMessenger/TinyASR
 * - Benchmarks: https://dkaraush.github.io/tinyasr/benchmark.html
 */

export const TINYASR_SPEC = {
  engineId: 'tinyasr' as const,
  modelId: 'tinyasr.lightweight' as const,
  displayName: 'TinyASR Lightweight (ID & EN)',
  repoUrl: 'https://github.com/dkaraush/tinyasr',
  upstreamCommitSha: 'c2e03f26442ab2e4b9e14c3919a85eede2f86d84',
  modelRepoUrl: 'https://huggingface.co/TelegramMessenger/TinyASR',
  licenseSpdx: 'Apache-2.0',
  licenseSummary: 'Apache-2.0 (TinyASR) · Silero VAD (MIT)',
  licenseUrl: 'https://www.apache.org/licenses/LICENSE-2.0',
  userUnavailableMessage:
    'Mesin AI Subtitle tidak tersedia pada versi aplikasi ini. Perbarui aplikasi atau hubungi pengembang.',
  supportedLanguages: ['id', 'en'] as const,
  requiredSampleRateHz: 16_000,
  requiredChannels: 1,
  requiredPcmFormat: 'f32le_normalized_-1_to_1',
  estimatedRuntimeRamMb: 120,
  artifacts: [
    {
      id: 'id-ms',
      remotePath: 'models/id-ms.tzf.gz',
      approxArchiveSizeBytes: 31_307_736,
      sha256: '5f4dc3a9a59b4ffbac3dfcef3cbd487c1859cb3967f38c1400e7a85230ae7eac',
      extractedFileName: 'id-ms.tzf',
    },
    {
      id: 'en-es-it-pt',
      remotePath: 'models/en-es-it-pt.tzf.gz',
      approxArchiveSizeBytes: 32_201_841,
      sha256: '7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20',
      extractedFileName: 'en-es-it-pt.tzf',
    },
    {
      id: 'silero-vad',
      remotePath: 'models/silero_vad.onnx.gz',
      approxArchiveSizeBytes: 1_936_861,
      sha256: '4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13',
      extractedFileName: 'silero_vad.onnx',
    },
  ],
} as const;

export const TINYASR_TOTAL_APPROX_BYTES = TINYASR_SPEC.artifacts.reduce(
  (sum, item) => sum + item.approxArchiveSizeBytes,
  0
);

export const TINYASR_REQUIRED_C_API_SYMBOLS = [
  'tinyasr_version',
  'tinyasr_load',
  'tinyasr_load_file',
  'tinyasr_set_threads',
  'tinyasr_lang_count',
  'tinyasr_lang',
  'tinyasr_free',
  'tinyasr_file_new',
  'tinyasr_file_push',
  'tinyasr_file_finish',
  'tinyasr_file_next',
  'tinyasr_file_progress',
  'tinyasr_file_free',
] as const;

export interface RawSubtitleSegment {
  text: string;
  startMs: number;
  endMs: number;
}

export function isGzipMagicHeader(bytes: Uint8Array): boolean {
  return bytes.length >= 2 && bytes[0] === 0x1f && bytes[1] === 0x8b;
}

export function isValidTinyAsrArtifactUrl(url: string): boolean {
  try {
    const parsed = new URL(url);
    return (
      parsed.protocol === 'https:' &&
      parsed.hostname === 'huggingface.co' &&
      parsed.pathname.startsWith('/TelegramMessenger/TinyASR/resolve/main/models/') &&
      parsed.pathname.endsWith('.gz')
    );
  } catch {
    return false;
  }
}

export function clampSegmentsToDuration(
  segments: RawSubtitleSegment[],
  mediaDurationMs: number
): RawSubtitleSegment[] {
  const safeDuration = Math.max(0, Math.round(mediaDurationMs));
  const out: RawSubtitleSegment[] = [];
  let prevEnd = 0;

  for (const seg of segments) {
    const cleaned = seg.text.trim();
    if (!cleaned) continue;

    if (safeDuration > 0 && prevEnd >= safeDuration) {
      break;
    }

    let start = Math.round(Number.isFinite(seg.startMs) ? seg.startMs : prevEnd);
    let end = Math.round(Number.isFinite(seg.endMs) ? seg.endMs : start + 500);

    if (safeDuration > 0 && start >= safeDuration) {
      continue;
    }

    start = Math.max(prevEnd, Math.max(0, start));
    if (safeDuration > 0) {
      end = Math.min(end, safeDuration);
    }
    if (end <= start) {
      end = safeDuration > 0 ? Math.min(safeDuration, start + 1) : start + 1;
    }
    if (end <= start) {
      continue;
    }

    out.push({ text: cleaned, startMs: start, endMs: end });
    prevEnd = end;
  }

  return out;
}

export function formatBytesShort(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  const mb = bytes / (1024 * 1024);
  if (mb >= 1) return `${mb.toFixed(1)} MB`;
  return `${Math.round(bytes / 1024)} KB`;
}

export function formatEtaShort(seconds: number | null | undefined): string | null {
  if (seconds == null || !Number.isFinite(seconds) || seconds <= 0) return null;
  const rounded = Math.round(seconds);
  if (rounded < 60) return `${rounded} dtk`;
  const mins = Math.floor(rounded / 60);
  const remSec = rounded % 60;
  if (mins < 60) return remSec > 0 ? `${mins}m ${remSec}d` : `${mins}m`;
  const hrs = Math.floor(mins / 60);
  const remMin = mins % 60;
  return `${hrs}j ${remMin}m`;
}

export function formatTinyAsrProgressSummary(params: {
  progressPercent: number;
  downloadedBytes: number;
  totalBytes: number;
  speedBytesPerSec?: number;
  etaSeconds?: number | null;
  isResumed?: boolean;
  retryAttempt?: number;
  maxRetries?: number;
  statusMessage?: string | null;
}): string {
  const pct = Math.max(0, Math.min(100, Math.round(params.progressPercent)));
  const parts: string[] = [params.isResumed ? `Melanjutkan ${pct}%` : `Mengunduh ${pct}%`];
  if (params.downloadedBytes > 0 && params.totalBytes > 0) {
    parts.push(`${formatBytesShort(params.downloadedBytes)} / ${formatBytesShort(params.totalBytes)}`);
  }
  if (params.speedBytesPerSec && params.speedBytesPerSec > 0) {
    parts.push(`${formatBytesShort(params.speedBytesPerSec)}/dtk`);
  }
  const eta = formatEtaShort(params.etaSeconds);
  if (eta) {
    parts.push(`sisa ${eta}`);
  }
  if (params.retryAttempt && params.maxRetries && params.retryAttempt > 0) {
    parts.push(`retry ${params.retryAttempt}/${params.maxRetries}`);
  }
  const header = parts.join(' · ');
  if (params.statusMessage && params.statusMessage.trim().length > 0) {
    return `${header} — ${params.statusMessage.trim()}`;
  }
  return header;
}
