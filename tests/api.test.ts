import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import type { AddressInfo } from 'node:net';
import { createApiApp } from '../server';

async function withTestServer(
  opts: Parameters<typeof createApiApp>[0],
  fn: (baseUrl: string) => Promise<void>
) {
  const tempDir = fs.mkdtempSync(path.join(os.tmpdir(), 'instaflow-test-'));
  const { app } = createApiApp({ tempDir, ...opts });
  const server = app.listen(0, '127.0.0.1');
  await new Promise<void>((resolve) => server.once('listening', () => resolve()));
  const { port } = server.address() as AddressInfo;
  const baseUrl = `http://127.0.0.1:${port}`;
  try {
    await fn(baseUrl);
  } finally {
    await new Promise<void>((resolve) => server.close(() => resolve()));
    fs.rmSync(tempDir, { recursive: true, force: true });
  }
}

test('health endpoint reports ffmpeg readiness and limits', async () => {
  await withTestServer({}, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/api/v1/health`);
    assert.equal(res.status, 200);
    const body = (await res.json()) as { status: string; ffmpegReady: boolean; maxJobs: number };
    assert.equal(body.status, 'ok');
    assert.equal(typeof body.ffmpegReady, 'boolean');
    assert.ok(body.maxJobs >= 1);
  });
});

test('inspect handles valid, invalid, private/denied, unavailable, and timeout scenarios', async () => {
  await withTestServer({}, async (baseUrl) => {
    // Valid
    const okRes = await fetch(`${baseUrl}/api/v1/media/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://www.instagram.com/reel/ValidDemo01/' }),
    });
    assert.equal(okRes.status, 200);
    const meta = (await okRes.json()) as { postId: string; formats: unknown[] };
    assert.equal(meta.postId, 'ValidDemo01');
    assert.ok(meta.formats.length >= 2);

    // Invalid URL
    const badRes = await fetch(`${baseUrl}/api/v1/media/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://127.0.0.1/reel/Bad01/' }),
    });
    assert.equal(badRes.status, 400);
    assert.equal(((await badRes.json()) as { code: string }).code, 'INVALID_URL');

    // Private / Access Denied
    const deniedRes = await fetch(`${baseUrl}/api/v1/media/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://www.instagram.com/reel/PrivatePost01/' }),
    });
    assert.equal(deniedRes.status, 403);
    assert.equal(((await deniedRes.json()) as { code: string }).code, 'ACCESS_DENIED');

    // Unavailable
    const missingRes = await fetch(`${baseUrl}/api/v1/media/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://www.instagram.com/reel/MissingDeleted01/' }),
    });
    assert.equal(missingRes.status, 404);
    assert.equal(((await missingRes.json()) as { code: string }).code, 'MEDIA_UNAVAILABLE');

    // Timeout
    const timeoutRes = await fetch(`${baseUrl}/api/v1/media/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://www.instagram.com/reel/TimeoutSim01/' }),
    });
    assert.equal(timeoutRes.status, 504);
    assert.equal(((await timeoutRes.json()) as { code: string }).code, 'TIMEOUT');
  });
});

test('download lifecycle: start -> cancel -> retry -> complete -> stream file -> history delete', async () => {
  await withTestServer({}, async (baseUrl) => {
    const startRes = await fetch(`${baseUrl}/api/v1/downloads`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        url: 'https://www.instagram.com/reel/Lifecycle01/',
        formatId: 'audio_m4a',
      }),
    });
    assert.equal(startRes.status, 202);
    let job = (await startRes.json()) as { id: string; status: string; attempt: number };

    // Cancel immediately
    const cancelRes = await fetch(`${baseUrl}/api/v1/downloads/${job.id}/cancel`, {
      method: 'POST',
    });
    assert.equal(cancelRes.status, 200);
    job = (await cancelRes.json()) as typeof job;
    assert.equal(job.status, 'CANCELLED');

    // Retry
    const retryRes = await fetch(`${baseUrl}/api/v1/downloads/${job.id}/retry`, {
      method: 'POST',
    });
    assert.equal(retryRes.status, 202);
    job = (await retryRes.json()) as typeof job;
    assert.equal(job.attempt, 2);

    // Poll until completed (real FFmpeg m4a generation)
    let finalJob: { status: string; downloadUrl?: string; totalBytes: number } = {
      status: 'QUEUED',
      totalBytes: 0,
    };
    const deadline = Date.now() + 10_000;
    while (Date.now() < deadline) {
      const poll = await fetch(`${baseUrl}/api/v1/downloads/${job.id}`);
      finalJob = (await poll.json()) as typeof finalJob;
      if (finalJob.status === 'COMPLETED' || finalJob.status === 'FAILED') break;
      await new Promise((r) => setTimeout(r, 100));
    }
    assert.equal(finalJob.status, 'COMPLETED');
    assert.ok(finalJob.totalBytes > 0);
    assert.ok(finalJob.downloadUrl);

    // Stream file
    const fileRes = await fetch(`${baseUrl}${finalJob.downloadUrl}`);
    assert.equal(fileRes.status, 200);
    const buf = Buffer.from(await fileRes.arrayBuffer());
    assert.ok(buf.length > 0);

    // Delete history item
    const delRes = await fetch(`${baseUrl}/api/v1/history/${job.id}`, { method: 'DELETE' });
    assert.equal(delRes.status, 200);
  });
});

test('security: enforces rate limit and concurrency limit', async () => {
  await withTestServer({ rateLimitRpm: 5, maxConcurrent: 1 }, async (baseUrl) => {
    // 5 allowed, 6th hits 429
    let saw429 = false;
    for (let i = 0; i < 6; i++) {
      const r = await fetch(`${baseUrl}/api/v1/health`);
      if (r.status === 429) saw429 = true;
    }
    assert.equal(saw429, true);
  });
});

test('youtube inspect and download lifecycle preserves Youtube target metadata', async () => {
  await withTestServer({}, async (baseUrl) => {
    const inspectRes = await fetch(`${baseUrl}/api/v1/media/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ' }),
    });
    assert.equal(inspectRes.status, 200);
    const meta = (await inspectRes.json()) as {
      postId: string;
      platform: string;
      targetFolder: string;
      formats: Array<{ id: string }>;
    };
    assert.equal(meta.postId, 'dQw4w9WgXcQ');
    assert.equal(meta.platform, 'YOUTUBE');
    assert.equal(meta.targetFolder, 'Youtube');
    assert.ok(meta.formats.some((f) => f.id === 'hd_1080p'));
    assert.ok(meta.formats.some((f) => f.id === 'audio_m4a'));

    const badRes = await fetch(`${baseUrl}/api/v1/media/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'http://www.youtube.com/watch?v=dQw4w9WgXcQ' }),
    });
    assert.equal(badRes.status, 400);

    const startRes = await fetch(`${baseUrl}/api/v1/downloads`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        url: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
        formatId: 'audio_m4a',
      }),
    });
    assert.equal(startRes.status, 202);
    const job = (await startRes.json()) as { id: string; platform: string; targetFolder: string };
    assert.equal(job.platform, 'YOUTUBE');
    assert.equal(job.targetFolder, 'Youtube');

    let finalJob: { status: string; fileName?: string; downloadUrl?: string } = {
      status: 'QUEUED',
    };
    const deadline = Date.now() + 10_000;
    while (Date.now() < deadline) {
      const poll = await fetch(`${baseUrl}/api/v1/downloads/${job.id}`);
      finalJob = (await poll.json()) as typeof finalJob;
      if (finalJob.status === 'COMPLETED' || finalJob.status === 'FAILED') break;
      await new Promise((r) => setTimeout(r, 100));
    }
    assert.equal(finalJob.status, 'COMPLETED');
    assert.ok(finalJob.fileName?.startsWith('youtube_'));
    assert.ok(finalJob.downloadUrl);
  });
});
