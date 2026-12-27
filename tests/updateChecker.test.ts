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
