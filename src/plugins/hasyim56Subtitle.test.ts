import assert from 'node:assert/strict';
import test from 'node:test';
import {
  DEFAULT_SUBTITLE_SETTINGS,
  HASYIM56_SUBTITLE_PLUGIN_NAME,
} from './hasyim56Subtitle.ts';
import { Hasyim56SubtitleWeb } from './hasyim56Subtitle.web.ts';

test('Hasyim56Subtitle defaults to OFF with non-intrusive config', async () => {
  assert.equal(HASYIM56_SUBTITLE_PLUGIN_NAME, 'Hasyim56Subtitle');
  assert.equal(DEFAULT_SUBTITLE_SETTINGS.enabled, false);
  assert.equal(DEFAULT_SUBTITLE_SETTINGS.format, 'srt');
  assert.equal(DEFAULT_SUBTITLE_SETTINGS.outputType, 'hard_subtitle');

  const web = new Hasyim56SubtitleWeb();
  const initial = await web.getSubtitleSettings();
  assert.equal(initial.enabled, false);
  assert.equal(initial.outputType, 'hard_subtitle');

  const modelsResp = await web.getModelStatus();
  assert.ok('models' in modelsResp);
  assert.equal(modelsResp.models.length, 6);
  const modelIds = modelsResp.models.map((m) => m.modelId);
  for (const legacyId of ['tiny.en', 'base.en', 'tiny', 'base', 'small']) {
    assert.ok(modelIds.includes(legacyId as (typeof modelIds)[number]));
  }
  assert.ok(modelIds.includes('tinyasr.lightweight'));
  assert.ok(modelsResp.models.every((m) => m.state === 'NOT_DOWNLOADED'));

  await assert.rejects(
    () => web.startTranscription(),
    /AI_SUBTITLE_DISABLED/
  );
});

test('Hasyim56SubtitleWeb persists mode, format, and outputType updates cleanly', async () => {
  const web = new Hasyim56SubtitleWeb();
  const updated = await web.updateSubtitleSettings({
    enabled: true,
    mode: 'en_to_id',
    sourceLanguage: 'en',
    targetLanguage: 'id',
    format: 'vtt',
    outputType: 'soft_subtitle',
  });
  assert.equal(updated.enabled, true);
  assert.equal(updated.mode, 'en_to_id');
  assert.equal(updated.format, 'vtt');
  assert.equal(updated.outputType, 'soft_subtitle');
});
