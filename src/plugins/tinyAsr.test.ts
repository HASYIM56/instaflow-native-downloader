import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { Hasyim56SubtitleWeb } from './hasyim56Subtitle.web.ts';
import {
  TINYASR_REQUIRED_C_API_SYMBOLS,
  TINYASR_SPEC,
  TINYASR_TOTAL_APPROX_BYTES,
  clampSegmentsToDuration,
  formatBytesShort,
  formatEtaShort,
  formatTinyAsrProgressSummary,
  isGzipMagicHeader,
  isValidTinyAsrArtifactUrl,
} from '../utils/tinyAsrCompat.ts';

test('TinyASR Lightweight is registered additively alongside all 5 legacy Whisper models', async () => {
  const web = new Hasyim56SubtitleWeb();
  const resp = await web.getModelStatus();
  assert.ok('models' in resp);

  const ids = resp.models.map((m) => m.modelId);
  assert.deepEqual(ids, ['tiny.en', 'base.en', 'tiny', 'base', 'small', 'tinyasr.lightweight']);

  const legacyBase = resp.models.find((m) => m.modelId === 'base');
  assert.equal(legacyBase?.engine, 'whisper.cpp');
  assert.equal(legacyBase?.totalBytes, 147_951_465);
  assert.equal(legacyBase?.isRecommendedForDevice, true);

  const tinyAsr = resp.models.find((m) => m.modelId === 'tinyasr.lightweight');
  assert.ok(tinyAsr);
  assert.equal(tinyAsr.engine, 'tinyasr');
  assert.equal(tinyAsr.totalBytes, TINYASR_TOTAL_APPROX_BYTES);
  assert.deepEqual(tinyAsr.supportedLanguages, ['id', 'en']);
  assert.ok(tinyAsr.license?.includes('Apache-2.0'));
  assert.equal(tinyAsr.licenseUrl, TINYASR_SPEC.licenseUrl);
});

test('Hasyim56SubtitleWeb persists tinyasr.lightweight model selection cleanly', async () => {
  const web = new Hasyim56SubtitleWeb();
  const updated = await web.updateSubtitleSettings({
    enabled: true,
    modelId: 'tinyasr.lightweight',
    mode: 'original_only',
    sourceLanguage: 'id',
    format: 'srt',
  });
  assert.equal(updated.modelId, 'tinyasr.lightweight');
  assert.equal(updated.sourceLanguage, 'id');
});

test('TinyASR artifact URLs, GZIP magic check, timestamp clamping, and progress formatting work', () => {
  for (const artifact of TINYASR_SPEC.artifacts) {
    const url = `https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/${artifact.remotePath}`;
    assert.equal(isValidTinyAsrArtifactUrl(url), true);
  }
  assert.equal(
    isValidTinyAsrArtifactUrl('http://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/id-ms.tzf.gz'),
    false
  );
  assert.equal(
    isValidTinyAsrArtifactUrl('https://evil.example/models/id-ms.tzf.gz'),
    false
  );

  assert.equal(isGzipMagicHeader(new Uint8Array([0x1f, 0x8b, 0x08])), true);
  assert.equal(isGzipMagicHeader(new Uint8Array([0x50, 0x4b, 0x03])), false);
  assert.equal(isGzipMagicHeader(new Uint8Array([0x1f])), false);

  const clamped = clampSegmentsToDuration(
    [
      { text: 'Halo', startMs: -100, endMs: 800 },
      { text: 'dunia', startMs: 700, endMs: 2500 },
      { text: '   ', startMs: 1000, endMs: 1200 },
      { text: 'akhir', startMs: 2600, endMs: 4000 },
    ],
    2000
  );
  assert.deepEqual(clamped, [
    { text: 'Halo', startMs: 0, endMs: 800 },
    { text: 'dunia', startMs: 800, endMs: 2000 },
  ]);

  assert.equal(formatBytesShort(1024 * 1024 * 12.5), '12.5 MB');
  assert.equal(formatEtaShort(45), '45 dtk');
  assert.equal(formatEtaShort(125), '2m 5d');
  assert.equal(formatEtaShort(3660), '1j 1m');

  const summary = formatTinyAsrProgressSummary({
    progressPercent: 42,
    downloadedBytes: 20 * 1024 * 1024,
    totalBytes: 50 * 1024 * 1024,
    speedBytesPerSec: 1.5 * 1024 * 1024,
    etaSeconds: 20,
    isResumed: true,
    retryAttempt: 1,
    maxRetries: 4,
    statusMessage: 'Melanjutkan id-ms.tzf.gz...',
  });
  assert.ok(summary.includes('Melanjutkan 42%'));
  assert.ok(summary.includes('1.5 MB/dtk'));
  assert.ok(summary.includes('sisa 20 dtk'));
  assert.ok(summary.includes('retry 1/4'));
});

test('TinyASR C API headers, Rust compat tests, and Apache-2.0 attribution files are present and aligned', () => {
  const headerPath = path.resolve('android-app/app/src/main/cpp/tinyasr/include/tinyasr.h');
  const lidHeaderPath = path.resolve('android-app/app/src/main/cpp/tinyasr/include/tinylid.h');
  const headerContent = fs.readFileSync(headerPath, 'utf8');
  for (const sym of TINYASR_REQUIRED_C_API_SYMBOLS) {
    assert.ok(headerContent.includes(sym), `Missing C API symbol in tinyasr.h: ${sym}`);
  }
  assert.ok(headerContent.includes('tinyasr_file_new(const tinyasr_models *m, const char *lang, uint32_t beam'));
  assert.ok(fs.existsSync(lidHeaderPath));
  assert.ok(fs.readFileSync(lidHeaderPath, 'utf8').includes('tinylid_detect'));

  const licenseDocPath = path.resolve('docs/THIRD_PARTY_LICENSES_TINYASR.md');
  const licenseAssetPath = path.resolve('android-app/app/src/main/assets/licenses/TINYASR_LICENSE_ATTRIBUTION.txt');
  const rustTestPath = path.resolve('android-app/app/src/main/cpp/tinyasr/rust_compat_tests/tests/ffi_compat_test.rs');

  assert.ok(fs.existsSync(licenseDocPath));
  assert.ok(fs.existsSync(licenseAssetPath));
  assert.ok(fs.existsSync(rustTestPath));

  const docContent = fs.readFileSync(licenseDocPath, 'utf8');
  assert.ok(docContent.includes('Apache-2.0'));
  assert.ok(docContent.includes(TINYASR_SPEC.upstreamCommitSha));
  assert.ok(docContent.includes('https://github.com/dkaraush/tinyasr'));
});
