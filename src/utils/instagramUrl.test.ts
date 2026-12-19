import test from 'node:test';
import assert from 'node:assert/strict';
import { formatBytes, formatDuration, formatMediaSize, parseAndValidateInstagramUrl } from './instagramUrl';

test('accepts valid Instagram Reel, Post, and TV URLs', () => {
  const reel = parseAndValidateInstagramUrl('https://www.instagram.com/reel/C8xYzDemo01/?igsh=abc');
  assert.equal(reel.ok, true);
  if (reel.ok) {
    assert.equal(reel.value.mediaType, 'REEL');
    assert.equal(reel.value.postId, 'C8xYzDemo01');
    assert.equal(reel.value.normalizedUrl, 'https://www.instagram.com/reel/C8xYzDemo01/');
  }

  const post = parseAndValidateInstagramUrl('https://instagram.com/p/AbCdEf1234/');
  assert.equal(post.ok, true);
  if (post.ok) {
    assert.equal(post.value.mediaType, 'POST');
  }

  const tv = parseAndValidateInstagramUrl('https://instagr.am/tv/TvClip99/');
  assert.equal(tv.ok, true);
  if (tv.ok) {
    assert.equal(tv.value.mediaType, 'VIDEO');
  }
});

test('rejects invalid URLs, HTTP downgrade, credentials, private IPs, and traversal', () => {
  const badUrls = [
    '',
    'not-a-url',
    'http://www.instagram.com/reel/C8xYzDemo01/',
    'https://user:pass@www.instagram.com/reel/C8xYzDemo01/',
    'https://127.0.0.1/reel/C8xYzDemo01/',
    'https://169.254.169.254/latest/meta-data/',
    'https://10.0.0.1/reel/C8xYzDemo01/',
    'https://evil.example.com/reel/C8xYzDemo01/',
    'https://www.instagram.com:8443/reel/C8xYzDemo01/',
    'https://www.instagram.com/reel/../../etc/passwd',
    'https://www.instagram.com/explore/tags/nature/',
  ];

  for (const url of badUrls) {
    const res = parseAndValidateInstagramUrl(url);
    assert.equal(res.ok, false, `Expected rejection for ${url}`);
  }
});

test('formatBytes, formatMediaSize, and formatDuration render deterministic strings', () => {
  assert.equal(formatBytes(0), '0 B');
  assert.equal(formatBytes(2048), '2.0 KB');
  assert.equal(formatBytes(1048576), '1.00 MB');
  assert.equal(formatMediaSize(0), 'Size pending');
  assert.equal(formatMediaSize(2048), '2.0 KB');
  assert.equal(formatMediaSize(1048576, true), '~1.00 MB');
  assert.equal(formatDuration(75), '1:15');
});
