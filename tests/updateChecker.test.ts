import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import type { AddressInfo } from 'node:net';
import { execFileSync } from 'node:child_process';
import { createApiApp } from '../server';
import { createGitHubUpdateChecker } from '../server/githubUpdateChecker';
import { parseGitHubRepoSpec, resolveRepositoryMetadata } from '../server/repoMetadata';

test('parses GitHub repository spec and resolves metadata dynamically from project files', () => {
  assert.deepEqual(parseGitHubRepoSpec('owner-x/repo-y'), { owner: 'owner-x', repoName: 'repo-y' });
  assert.deepEqual(parseGitHubRepoSpec('https://github.com/owner-x/repo-y'), {
    owner: 'owner-x',
    repoName: 'repo-y',
  });
  assert.deepEqual(parseGitHubRepoSpec('https://github.com/owner-x/repo-y.git'), {
    owner: 'owner-x',
    repoName: 'repo-y',
  });
  assert.deepEqual(parseGitHubRepoSpec('git@github.com:owner-x/repo-y.git'), {
    owner: 'owner-x',
    repoName: 'repo-y',
  });
  assert.equal(parseGitHubRepoSpec('https://example.com/a/b'), null);

  // Live checkout assertions stay dynamic so forks, renames, and CI git remotes all pass
  const detected = resolveRepositoryMetadata({ env: {} });
  assert.equal(detected.isConfigured, true);
  assert.ok(detected.owner.length > 0);
  assert.ok(detected.repoName.length > 0);
  assert.equal(detected.fullName, `${detected.owner}/${detected.repoName}`);
  assert.equal(detected.repoUrl, `https://github.com/${detected.fullName}`);
  assert.equal(detected.releasesPageUrl, `${detected.repoUrl}/releases`);
  assert.ok(['git', 'package_json', 'docs_workflows'].includes(detected.detectionSource));
  assert.equal(detected.buildConfigPath, 'android-app/app/build.gradle.kts');
  assert.equal(detected.workflowDir, '.github/workflows');
  assert.match(detected.currentVersion, /^\d+\.\d+\.\d+/);

  // Deterministic precedence tests inside an isolated temporary directory
  const tmpRepo = fs.mkdtempSync(path.join(os.tmpdir(), 'instaflow-meta-test-'));
  try {
    fs.mkdirSync(path.join(tmpRepo, '.github', 'workflows'), { recursive: true });
    fs.mkdirSync(path.join(tmpRepo, 'android-app', 'app'), { recursive: true });
    fs.writeFileSync(
      path.join(tmpRepo, 'android-app', 'app', 'build.gradle.kts'),
      'android { defaultConfig { versionName = "1.2.3" } }\n',
      'utf8'
    );
    fs.writeFileSync(
      path.join(tmpRepo, 'README.md'),
      [
        'https://github.com/docs-owner/docs-repo/releases/latest',
        'https://github.com/docs-owner/docs-repo/releases/tag/v1.0.0',
        'https://github.com/other-owner/other-repo/releases',
      ].join('\n'),
      'utf8'
    );

    const fromDocs = resolveRepositoryMetadata({ rootDir: tmpRepo, env: {} });
    assert.equal(fromDocs.detectionSource, 'docs_workflows');
    assert.equal(fromDocs.fullName, 'docs-owner/docs-repo');
    assert.equal(fromDocs.currentVersion, '1.2.3');

    fs.writeFileSync(
      path.join(tmpRepo, 'package.json'),
      JSON.stringify({ version: '2.0.0', repository: { url: 'https://github.com/pkg-owner/pkg-repo.git' } }),
      'utf8'
    );
    const fromPkg = resolveRepositoryMetadata({ rootDir: tmpRepo, env: {} });
    assert.equal(fromPkg.detectionSource, 'package_json');
    assert.equal(fromPkg.fullName, 'pkg-owner/pkg-repo');
    assert.equal(fromPkg.currentVersion, '1.2.3');

    // Simulate GitHub Actions checkout with a git origin pointing to a renamed repo/fork
    execFileSync('git', ['init', tmpRepo], { stdio: 'ignore' });
    execFileSync(
      'git',
      ['-C', tmpRepo, 'remote', 'add', 'origin', 'https://github.com/git-owner/instaflow-renamed'],
      { stdio: 'ignore' }
    );
    const fromGit = resolveRepositoryMetadata({ rootDir: tmpRepo, env: {} });
    assert.equal(fromGit.detectionSource, 'git');
    assert.equal(fromGit.fullName, 'git-owner/instaflow-renamed');

    const fromEnv = resolveRepositoryMetadata({
      rootDir: tmpRepo,
      env: { GITHUB_REPOSITORY: 'env-owner/env-repo', APP_VERSION: '3.0.0' },
    });
    assert.equal(fromEnv.detectionSource, 'env');
    assert.equal(fromEnv.fullName, 'env-owner/env-repo');
    assert.equal(fromEnv.currentVersion, '3.0.0');
  } finally {
    fs.rmSync(tmpRepo, { recursive: true, force: true });
  }
});

test('update checker handles newer release, cache TTL, ETag 304, prerelease fallback, tags fallback, and rate limit', async () => {
  let calls = 0;
  let now = 1_000_000;
  const mockMeta = resolveRepositoryMetadata({
    env: { GITHUB_REPOSITORY: 'demo-org/demo-app', APP_VERSION: '1.0.0' },
  });

  const checker = createGitHubUpdateChecker({
    metadata: mockMeta,
    checkIntervalMs: 60_000,
    clockMs: () => now,
    fetchImpl: async (url, init) => {
      calls++;
      const headers = new Headers(init?.headers);
      if (String(url).endsWith('/releases/latest')) {
        if (headers.get('if-none-match') === '"etag-1"') {
          return new Response(null, { status: 304 });
        }
        return new Response(
          JSON.stringify({
            tag_name: 'v1.4.0',
            name: 'Feature Update',
            body: '[![badge](https://example.com/b.svg)]\n- Improved stability\n- Added dark mode tweak',
            draft: false,
            prerelease: false,
            published_at: '2026-12-26T00:00:00Z',
            html_url: 'https://github.com/demo-org/demo-app/releases/tag/v1.4.0',
            assets: [
              {
                name: 'debug.apk',
                size: 10_485_760,
                content_type: 'application/vnd.android.package-archive',
                browser_download_url: 'https://github.com/demo-org/demo-app/releases/download/v1.4.0/debug.apk',
              },
            ],
          }),
          { status: 200, headers: { ETag: '"etag-1"' } }
        );
      }
      return new Response('[]', { status: 200 });
    },
  });

  const first = await checker.checkForUpdate(false);
  assert.equal(first.status, 'update_available');
  assert.equal(first.hasUpdate, true);
  assert.equal(first.fromCache, false);
  assert.equal(first.release?.displayTag, 'v1.4.0');
  assert.equal(first.release?.description, 'Improved stability · Added dark mode tweak');
  assert.equal(calls, 1);

  // Within TTL: uses cache
  now += 5_000;
  const cached = await checker.checkForUpdate(false);
  assert.equal(cached.hasUpdate, true);
  assert.equal(cached.fromCache, true);
  assert.equal(calls, 1);

  // After TTL: sends If-None-Match -> 304 Not Modified
  now += 70_000;
  const revalidated = await checker.checkForUpdate(false);
  assert.equal(revalidated.hasUpdate, true);
  assert.equal(revalidated.fromCache, true);
  assert.equal(calls, 2);
});

test('update checker falls back to /releases and /tags and respects rate limit backoff', async () => {
  const mockMeta = resolveRepositoryMetadata({
    env: { GITHUB_REPOSITORY: 'demo-org/demo-app', APP_VERSION: '1.2.0' },
  });

  const tagFallbackChecker = createGitHubUpdateChecker({
    metadata: mockMeta,
    fetchImpl: async (url) => {
      const u = String(url);
      if (u.endsWith('/releases/latest') || u.includes('/releases?')) {
        return new Response('', { status: 404 });
      }
      return new Response(JSON.stringify([{ name: 'v1.2.0' }, { name: 'v1.10.0' }, { name: 'bad-tag' }]), {
        status: 200,
      });
    },
  });

  const tagResult = await tagFallbackChecker.checkForUpdate(true);
  assert.equal(tagResult.status, 'update_available');
  assert.equal(tagResult.release?.displayTag, 'v1.10.0');
  assert.equal(tagResult.release?.source, 'tag');

  let rlCalls = 0;
  const rlChecker = createGitHubUpdateChecker({
    metadata: mockMeta,
    fetchImpl: async () => {
      rlCalls++;
      return new Response('', {
        status: 403,
        headers: { 'X-RateLimit-Remaining': '0', 'Retry-After': '60' },
      });
    },
  });
  const rl1 = await rlChecker.checkForUpdate(true);
  assert.equal(rl1.status, 'unavailable');
  assert.equal(rl1.rateLimited, true);
  const rl2 = await rlChecker.checkForUpdate(true);
  assert.equal(rl2.rateLimited, true);
  assert.equal(rlCalls, 1);
});

test('Express /api/v1/updates/check endpoint exposes structured update payload', async () => {
  const tempDir = fs.mkdtempSync(path.join(os.tmpdir(), 'instaflow-update-test-'));
  const { app } = createApiApp({
    tempDir,
    updateCheckerOptions: {
      metadata: resolveRepositoryMetadata({
        env: { GITHUB_REPOSITORY: 'demo-org/demo-app', APP_VERSION: '2.0.0' },
      }),
      fetchImpl: async () =>
        new Response(
          JSON.stringify({
            tag_name: 'v2.0.0',
            name: 'Current',
            draft: false,
            prerelease: false,
            html_url: 'https://github.com/demo-org/demo-app/releases/tag/v2.0.0',
          }),
          { status: 200 }
        ),
    },
  });
  const server = app.listen(0, '127.0.0.1');
  await new Promise<void>((resolve) => server.once('listening', () => resolve()));
  const { port } = server.address() as AddressInfo;
  try {
    const resp = await fetch(`http://127.0.0.1:${port}/api/v1/updates/check`);
    assert.equal(resp.status, 200);
    const body = (await resp.json()) as {
      status: string;
      hasUpdate: boolean;
      currentVersion: string;
      repository: { fullName: string };
    };
    assert.equal(body.status, 'up_to_date');
    assert.equal(body.hasUpdate, false);
    assert.equal(body.currentVersion, '2.0.0');
    assert.equal(body.repository.fullName, 'demo-org/demo-app');
  } finally {
    await new Promise<void>((resolve) => server.close(() => resolve()));
    fs.rmSync(tempDir, { recursive: true, force: true });
  }
});

test('never reports up_to_date for prerelease-only, empty, malformed, or failed GitHub responses', async () => {
  const meta = resolveRepositoryMetadata({
    env: { GITHUB_REPOSITORY: 'demo-org/demo-app', APP_VERSION: '1.2.0', ALLOW_PRERELEASE_UPDATES: 'false' },
  });

  // Prerelease-only repo (e.g. CI v1.2.0-build.58 tags with prerelease=false)
  const preOnlyChecker = createGitHubUpdateChecker({
    metadata: meta,
    retryDelayMs: 0,
    fetchImpl: async (url) => {
      const u = String(url);
      if (u.endsWith('/releases/latest')) {
        return new Response(JSON.stringify({ tag_name: 'v1.2.0-build.58', draft: false, prerelease: false }), {
          status: 200,
        });
      }
      if (u.includes('/releases?')) {
        return new Response(JSON.stringify([{ tag_name: 'v1.2.0-build.58', draft: false, prerelease: false }]), {
          status: 200,
        });
      }
      return new Response(JSON.stringify([{ name: 'v1.2.0-build.58' }]), { status: 200 });
    },
  });
  const preOnlyRes = await preOnlyChecker.checkForUpdate(true);
  assert.equal(preOnlyRes.status, 'unavailable');
  assert.equal(preOnlyRes.hasUpdate, false);

  // Malformed JSON / empty API response
  const emptyChecker = createGitHubUpdateChecker({
    metadata: meta,
    retryDelayMs: 0,
    fetchImpl: async (url) => {
      if (String(url).endsWith('/releases/latest')) {
        return new Response('not-json', { status: 200 });
      }
      return new Response('[]', { status: 200 });
    },
  });
  const emptyRes = await emptyChecker.checkForUpdate(true);
  assert.equal(emptyRes.status, 'unavailable');
  assert.equal(emptyRes.hasUpdate, false);

  // Network disconnect
  const offlineChecker = createGitHubUpdateChecker({
    metadata: meta,
    retryDelayMs: 0,
    fetchImpl: async () => {
      throw new TypeError('fetch failed');
    },
  });
  const offlineRes = await offlineChecker.checkForUpdate(true);
  assert.equal(offlineRes.status, 'unavailable');
  assert.equal(offlineRes.hasUpdate, false);

  // Failure after equal cached release must NOT claim up_to_date
  let phase = 0;
  let now = 1_000_000;
  const cachedEqualChecker = createGitHubUpdateChecker({
    metadata: meta,
    checkIntervalMs: 60_000,
    clockMs: () => now,
    retryDelayMs: 0,
    fetchImpl: async () => {
      phase++;
      if (phase === 1) {
        return new Response(
          JSON.stringify({
            tag_name: 'v1.2.0',
            draft: false,
            prerelease: false,
            html_url: 'https://github.com/demo-org/demo-app/releases/tag/v1.2.0',
          }),
          { status: 200, headers: { ETag: '"etag-120"' } }
        );
      }
      return new Response('', { status: 500 });
    },
  });
  assert.equal((await cachedEqualChecker.checkForUpdate(false)).status, 'up_to_date');
  now += 70_000;
  assert.equal((await cachedEqualChecker.checkForUpdate(true)).status, 'unavailable');
});

test('force check bypasses cache/ETag, detects new release, paginates /releases, and retries transient 503', async () => {
  const meta = resolveRepositoryMetadata({
    env: { GITHUB_REPOSITORY: 'demo-org/demo-app', APP_VERSION: '1.2.0', ALLOW_PRERELEASE_UPDATES: 'false' },
  });

  // 1. Force check bypasses TTL & ETag when a new release is published
  let callIdx = 0;
  let secondIfNoneMatch: string | null = null;
  let now = 10_000_000;
  const liveChecker = createGitHubUpdateChecker({
    metadata: meta,
    checkIntervalMs: 300_000,
    clockMs: () => now,
    retryDelayMs: 0,
    fetchImpl: async (_url, init) => {
      callIdx++;
      const headers = new Headers(init?.headers);
      if (callIdx === 1) {
        return new Response(
          JSON.stringify({ tag_name: 'v1.2.0', draft: false, prerelease: false }),
          { status: 200, headers: { ETag: '"etag-old"' } }
        );
      }
      secondIfNoneMatch = headers.get('if-none-match');
      return new Response(
        JSON.stringify({ tag_name: 'v1.3.0', draft: false, prerelease: false }),
        { status: 200, headers: { ETag: '"etag-new"' } }
      );
    },
  });
  assert.equal((await liveChecker.checkForUpdate(false)).status, 'up_to_date');
  now += 1_000;
  const updated = await liveChecker.checkForUpdate(true);
  assert.equal(updated.status, 'update_available');
  assert.equal(updated.release?.displayTag, 'v1.3.0');
  assert.equal(secondIfNoneMatch, null);

  // 2. Paginates /releases when page 1 only has prerelease builds
  const page1 = Array.from({ length: 30 }, (_, i) => ({
    tag_name: `v1.2.0-build.${i + 1}`,
    draft: false,
    prerelease: false,
  }));
  const pagedChecker = createGitHubUpdateChecker({
    metadata: meta,
    retryDelayMs: 0,
    fetchImpl: async (url) => {
      const u = String(url);
      if (u.endsWith('/releases/latest')) {
        return new Response(JSON.stringify({ tag_name: 'v1.2.0-build.30', draft: false, prerelease: false }), {
          status: 200,
        });
      }
      if (u.includes('page=2')) {
        return new Response(
          JSON.stringify([{ tag_name: 'v1.5.0', name: 'Stable Release', draft: false, prerelease: false }]),
          { status: 200 }
        );
      }
      return new Response(JSON.stringify(page1), {
        status: 200,
        headers: {
          Link: '<https://api.github.com/repos/demo-org/demo-app/releases?per_page=30&page=2>; rel="next"',
        },
      });
    },
  });
  const pagedRes = await pagedChecker.checkForUpdate(true);
  assert.equal(pagedRes.status, 'update_available');
  assert.equal(pagedRes.release?.displayTag, 'v1.5.0');
  assert.equal(pagedChecker.getSnapshot()?.etag, null);

  // 3. Transient 503 retries once and succeeds
  let retryAttempts = 0;
  const retryChecker = createGitHubUpdateChecker({
    metadata: meta,
    retryDelayMs: 0,
    fetchImpl: async () => {
      retryAttempts++;
      if (retryAttempts === 1) {
        return new Response('', { status: 503 });
      }
      return new Response(JSON.stringify({ tag_name: 'v1.2.4', draft: false, prerelease: false }), {
        status: 200,
      });
    },
  });
  const retryRes = await retryChecker.checkForUpdate(true);
  assert.equal(retryRes.status, 'update_available');
  assert.equal(retryRes.release?.displayTag, 'v1.2.4');
  assert.equal(retryAttempts, 2);
});

test('local version newer than GitHub release reports up_to_date only after verified response', async () => {
  const meta = resolveRepositoryMetadata({
    env: { GITHUB_REPOSITORY: 'demo-org/demo-app', APP_VERSION: '2.0.0' },
  });
  const checker = createGitHubUpdateChecker({
    metadata: meta,
    retryDelayMs: 0,
    fetchImpl: async () =>
      new Response(JSON.stringify({ tag_name: 'v1.9.9', draft: false, prerelease: false }), { status: 200 }),
  });
  const res = await checker.checkForUpdate(true);
  assert.equal(res.status, 'up_to_date');
  assert.equal(res.hasUpdate, false);
  assert.equal(res.latestVersion, 'v1.9.9');
});
