import assert from 'node:assert/strict';
import test from 'node:test';
import {
  HASYIM56_PLUGIN_NAME,
  HASYIM56_PLUGIN_SIGNATURE,
} from './hasyim56YtDlp.ts';
import { Hasyim56YtDlpWeb } from './hasyim56YtDlp.web.ts';

test('Hasyim56YtDlp plugin identifiers enforce hasyim56 signature', () => {
  assert.equal(HASYIM56_PLUGIN_NAME, 'Hasyim56YtDlp');
  assert.equal(HASYIM56_PLUGIN_SIGNATURE, 'hasyim56');
});

test('Hasyim56YtDlpWeb emits real-time status/stage/progress/result events against API bridge', async () => {
  const originalFetch = globalThis.fetch;
  const plugin = new Hasyim56YtDlpWeb();
  const seenEvents: string[] = [];

  await plugin.addListener('hasyim56_stage', (ev) => {
    assert.equal(ev.pluginSignature, 'hasyim56');
    seenEvents.push(`stage:${ev.stage}`);
  });
  await plugin.addListener('hasyim56_status', (ev) => {
    assert.equal(ev.pluginSignature, 'hasyim56');
    seenEvents.push(`status:${ev.status}`);
  });
  await plugin.addListener('hasyim56_result', (ev) => {
    assert.equal(ev.pluginSignature, 'hasyim56');
    seenEvents.push(`result:${ev.progress}`);
  });

  let pollCount = 0;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const url = String(input);
    if (url.endsWith('/api/v1/health')) {
      return new Response(JSON.stringify({ status: 'ok', ffmpegReady: true, activeJobs: 0, maxJobs: 4 }), {
        status: 200,
      });
    }
    if (url.endsWith('/api/v1/downloads')) {
      return new Response(
        JSON.stringify({
          id: 'job_h56_1',
          postId: 'Demo01',
          normalizedUrl: 'https://www.instagram.com/reel/Demo01/',
          mediaType: 'REEL',
          formatId: 'hd_1080p',
          formatLabel: '1080p Full HD MP4',
          container: 'mp4',
          authorHandle: '@demo',
          caption: 'Demo',
          status: 'QUEUED',
          progress: 0,
          bytesDownloaded: 0,
          totalBytes: 1024,
          attempt: 1,
          maxAttempts: 3,
          createdAt: new Date().toISOString(),
          updatedAt: new Date().toISOString(),
        }),
        { status: 202 }
      );
    }
    if (url.endsWith('/api/v1/downloads/job_h56_1')) {
      pollCount += 1;
      return new Response(
        JSON.stringify({
          id: 'job_h56_1',
          postId: 'Demo01',
          normalizedUrl: 'https://www.instagram.com/reel/Demo01/',
          mediaType: 'REEL',
          formatId: 'hd_1080p',
          formatLabel: '1080p Full HD MP4',
          container: 'mp4',
          authorHandle: '@demo',
          caption: 'Demo',
          status: 'COMPLETED',
          progress: 100,
          bytesDownloaded: 1024,
          totalBytes: 1024,
          attempt: 1,
          maxAttempts: 3,
          fileName: 'instaflow_Demo01.mp4',
          downloadUrl: '/api/v1/downloads/job_h56_1/file',
          createdAt: new Date().toISOString(),
          updatedAt: new Date().toISOString(),
        }),
        { status: 200 }
      );
    }
    return new Response('{}', { status: 404 });
  }) as typeof fetch;

  try {
    const init = await plugin.initialize();
    assert.equal(init.pluginSignature, 'hasyim56');
    assert.equal(init.initialized, true);

    const env = await plugin.validateEnvironment();
    assert.equal(env.pluginSignature, 'hasyim56');
    assert.equal(env.ready, true);

    const started = await plugin.startProcessing({
      url: 'https://www.instagram.com/reel/Demo01/',
      formatId: 'hd_1080p',
    });
    assert.equal(started.jobId, 'job_h56_1');
    assert.equal(started.pluginSignature, 'hasyim56');

    await new Promise((r) => setTimeout(r, 450));
    assert.ok(pollCount >= 1);
    assert.ok(seenEvents.includes('stage:QUEUED'));
    assert.ok(seenEvents.includes('status:COMPLETED'));
    assert.ok(seenEvents.includes('result:100'));
  } finally {
    await plugin.removeAllListeners();
    globalThis.fetch = originalFetch;
  }
});
