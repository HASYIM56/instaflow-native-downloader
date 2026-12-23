import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import type { AddressInfo } from 'node:net';
import express from 'express';
import {
  createInstaloaderRouter,
  type InstaloaderBridgeRunner,
} from '../server/instaloaderEngine';

async function withInstaloaderTestServer(
  opts: Parameters<typeof createInstaloaderRouter>[0],
  fn: (baseUrl: string, workDir: string) => Promise<void>
) {
  const workDir = fs.mkdtempSync(path.join(os.tmpdir(), 'instaflow-instaloader-test-'));
  const app = express();
  app.use(express.json());
  app.use('/api/v1/instaloader', createInstaloaderRouter({ workDir, ...opts }));
  const server = app.listen(0, '127.0.0.1');
  await new Promise<void>((resolve) => server.once('listening', () => resolve()));
  const { port } = server.address() as AddressInfo;
  const baseUrl = `http://127.0.0.1:${port}`;
  try {
    await fn(baseUrl, workDir);
  } finally {
    await new Promise<void>((resolve) => server.close(() => resolve()));
    fs.rmSync(workDir, { recursive: true, force: true });
  }
}

test('instaloader status reports honest unavailable diagnostics when virtualenv is absent', async () => {
  await withInstaloaderTestServer(
    { pythonOverride: '/nonexistent/python-instaloader' },
    async (baseUrl) => {
      const res = await fetch(`${baseUrl}/api/v1/instaloader/status`);
      assert.equal(res.status, 200);
      const body = (await res.json()) as { available: boolean; installScript: string; message: string };
      assert.equal(body.available, false);
      assert.equal(body.installScript, 'tools/install_instaloader.sh');
      assert.ok(body.message.length > 10);

      const inspectRes = await fetch(`${baseUrl}/api/v1/instaloader/inspect`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ url: 'https://www.instagram.com/p/C8xYzDemo01/' }),
      });
      assert.equal(inspectRes.status, 503);
      const err = (await inspectRes.json()) as { code: string };
      assert.equal(err.code, 'INSTALOADER_UNAVAILABLE');
    }
  );
});

test('instaloader validates URLs, runs carousel downloads, serves files safely, cancels and retries', async () => {
  let failOnce = true;
  const mockRunner: InstaloaderBridgeRunner = {
    async getStatus() {
      return {
        available: true,
        engineId: 'hasyim56-instaloader-v1',
        pythonPath: '/mock/python',
        venvDir: '/mock/.venv-instaloader',
        instaloaderVersion: '4.14.1',
        installScript: 'tools/install_instaloader.sh',
        message: 'Ready',
      };
    },
    async inspect(url) {
      return {
        ok: true,
        shortcode: 'CarTest01',
        postId: 'CarTest01',
        normalizedUrl: url,
        mediaType: 'CAROUSEL',
        typename: 'GraphSidecar',
        isCarousel: true,
        authorHandle: '@demo_user',
        ownerUsername: 'demo_user',
        authorName: 'Demo User',
        caption: 'Carousel test caption',
        likes: 99,
        comments: 4,
        publishedAt: new Date().toISOString(),
        totalItems: 2,
        imageCount: 2,
        targetFolder: 'InstaFlow_Images',
        sourceMode: 'instaloader_python_api',
        items: [
          { index: 1, isVideo: false, displayUrl: 'https://cdn.example.com/1.jpg', extension: 'jpg', mimeType: 'image/jpeg' },
          { index: 2, isVideo: false, displayUrl: 'https://cdn.example.com/2.png', extension: 'png', mimeType: 'image/png' },
        ],
      };
    },
    async download({ workDir, onProgress }) {
      if (failOnce) {
        failOnce = false;
        return {
          ok: false,
          errorCode: 'NETWORK_ERROR',
          message: 'Transient network failure',
          retryable: true,
        };
      }
      onProgress({ stage: 'DOWNLOADING', progress: 50, completedItems: 1, totalItems: 2, bytesDownloaded: 12 });
      const dir = path.join(workDir, 'demo_user', 'CarTest01');
      fs.mkdirSync(dir, { recursive: true });
      const img1 = path.join(dir, 'CarTest01_01.jpg');
      const img2 = path.join(dir, 'CarTest01_02.png');
      const cap = path.join(dir, 'CarTest01_caption.txt');
      fs.writeFileSync(img1, Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x01, 0x02]));
      fs.writeFileSync(img2, Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a]));
      fs.writeFileSync(cap, 'Carousel test caption', 'utf-8');
      return {
        ok: true,
        mediaType: 'CAROUSEL',
        isCarousel: true,
        authorHandle: '@demo_user',
        ownerUsername: 'demo_user',
        caption: 'Carousel test caption',
        imageCount: 2,
        skippedDuplicates: 0,
        totalBytes: 12,
        files: [
          { index: 1, fileName: 'CarTest01_01.jpg', filePath: img1, kind: 'image', mimeType: 'image/jpeg', sizeBytes: 6 },
          { index: 2, fileName: 'CarTest01_02.png', filePath: img2, kind: 'image', mimeType: 'image/png', sizeBytes: 6 },
          { fileName: 'CarTest01_caption.txt', filePath: cap, kind: 'caption', mimeType: 'text/plain', sizeBytes: 21 },
        ],
      };
    },
  };

  await withInstaloaderTestServer({ bridgeRunner: mockRunner }, async (baseUrl) => {
    // Reject invalid URL
    const badRes = await fetch(`${baseUrl}/api/v1/instaloader/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://127.0.0.1/p/Bad01/' }),
    });
    assert.equal(badRes.status, 400);

    // Inspect carousel
    const inspectRes = await fetch(`${baseUrl}/api/v1/instaloader/inspect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://www.instagram.com/p/CarTest01/' }),
    });
    assert.equal(inspectRes.status, 200);
    const meta = (await inspectRes.json()) as { isCarousel: boolean; imageCount: number };
    assert.equal(meta.isCarousel, true);
    assert.equal(meta.imageCount, 2);

    // Start job -> fails transiently -> retry -> completes
    const startRes = await fetch(`${baseUrl}/api/v1/instaloader/downloads`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://www.instagram.com/p/CarTest01/', indices: [1, 2] }),
    });
    assert.equal(startRes.status, 202);
    const started = (await startRes.json()) as { id: string };

    let state: { status: string; files?: Array<{ fileName: string; downloadUrl: string }> } = { status: 'QUEUED' };
    for (let i = 0; i < 30; i++) {
      const r = await fetch(`${baseUrl}/api/v1/instaloader/downloads/${started.id}`);
      state = (await r.json()) as typeof state;
      if (state.status === 'FAILED' || state.status === 'COMPLETED') break;
      await new Promise((res) => setTimeout(res, 25));
    }
    assert.equal(state.status, 'FAILED');

    // Retry succeeds
    const retryRes = await fetch(`${baseUrl}/api/v1/instaloader/downloads/${started.id}/retry`, { method: 'POST' });
    assert.equal(retryRes.status, 202);
    for (let i = 0; i < 30; i++) {
      const r = await fetch(`${baseUrl}/api/v1/instaloader/downloads/${started.id}`);
      state = (await r.json()) as typeof state;
      if (state.status === 'COMPLETED' || state.status === 'FAILED') break;
      await new Promise((res) => setTimeout(res, 25));
    }
    assert.equal(state.status, 'COMPLETED');
    assert.equal(state.files?.length, 3);

    // Serve image file with accurate Content-Type
    const fileRes = await fetch(`${baseUrl}${state.files![1].downloadUrl}`);
    assert.equal(fileRes.status, 200);
    assert.equal(fileRes.headers.get('content-type'), 'image/png');

    // Path traversal blocked
    const travRes = await fetch(`${baseUrl}/api/v1/instaloader/downloads/${started.id}/files/..%2F..%2Fetc%2Fpasswd`);
    assert.equal(travRes.status, 404);

    // Delete cleans history
    const delRes = await fetch(`${baseUrl}/api/v1/instaloader/history/${started.id}`, { method: 'DELETE' });
    assert.equal(delRes.status, 200);
  });
});

test('instaloader server rejects fake success when no valid image files exist on disk', async () => {
  const fakeOkRunner: InstaloaderBridgeRunner = {
    async getStatus() {
      return {
        available: true,
        engineId: 'hasyim56-instaloader-v1',
        pythonPath: '/mock/python',
        venvDir: '/mock/.venv-instaloader',
        instaloaderVersion: '4.14.1',
        installScript: 'tools/install_instaloader.sh',
        message: 'Ready',
      };
    },
    async inspect(url) {
      return { ok: true, normalizedUrl: url, items: [] };
    },
    async download({ workDir }) {
      return {
        ok: true,
        mediaType: 'POST',
        isCarousel: false,
        imageCount: 1,
        files: [
          {
            index: 1,
            fileName: 'ghost.jpg',
            filePath: path.join(workDir, 'does_not_exist.jpg'),
            kind: 'image',
            mimeType: 'image/jpeg',
            sizeBytes: 1234,
          },
        ],
      };
    },
  };

  await withInstaloaderTestServer({ bridgeRunner: fakeOkRunner }, async (baseUrl) => {
    const startRes = await fetch(`${baseUrl}/api/v1/instaloader/downloads`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: 'https://www.instagram.com/p/FakeOk01/' }),
    });
    assert.equal(startRes.status, 202);
    const started = (await startRes.json()) as { id: string };

    let state: { status: string; errorCode?: string } = { status: 'QUEUED' };
    for (let i = 0; i < 30; i++) {
      const r = await fetch(`${baseUrl}/api/v1/instaloader/downloads/${started.id}`);
      state = (await r.json()) as typeof state;
      if (state.status === 'FAILED' || state.status === 'COMPLETED') break;
      await new Promise((res) => setTimeout(res, 25));
    }
    assert.equal(state.status, 'FAILED');
    assert.equal(state.errorCode, 'OUTPUT_INVALID');
  });
});
