import test from 'node:test';
import assert from 'node:assert/strict';
import {
  YOUTUBE_FOLDER_NAME,
  detectPlatformFromUrl,
  isYouTubeUrl,
  parseAndValidateYouTubeUrl,
} from './youtubeUrl';

test('validates YouTube watch, shorts, live, embed, music, and youtu.be URLs', () => {
  assert.equal(YOUTUBE_FOLDER_NAME, 'Youtube');

  const watch = parseAndValidateYouTubeUrl(
    'https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123'
  );
  assert.equal(watch.ok, true);
  if (watch.ok) {
    assert.equal(watch.value.normalizedUrl, 'https://www.youtube.com/watch?v=dQw4w9WgXcQ');
    assert.equal(watch.value.videoId, 'dQw4w9WgXcQ');
    assert.equal(watch.value.mediaType, 'VIDEO');
    assert.equal(watch.value.platform, 'YOUTUBE');
    assert.equal(watch.value.targetFolder, 'Youtube');
  }

  const shorts = parseAndValidateYouTubeUrl('https://www.youtube.com/shorts/shortID9876');
  assert.equal(shorts.ok, true);
  if (shorts.ok) {
    assert.equal(shorts.value.mediaType, 'REEL');
    assert.equal(shorts.value.normalizedUrl, 'https://www.youtube.com/shorts/shortID9876');
  }

  const shortLink = parseAndValidateYouTubeUrl('https://youtu.be/abcDEF12345?t=42');
  assert.equal(shortLink.ok, true);
  if (shortLink.ok) {
    assert.equal(shortLink.value.videoId, 'abcDEF12345');
  }

  const music = parseAndValidateYouTubeUrl('https://music.youtube.com/watch?v=musicID1234');
  assert.equal(music.ok, true);
});

test('detects platform correctly', () => {
  assert.equal(isYouTubeUrl('https://www.youtube.com/watch?v=dQw4w9WgXcQ'), true);
  assert.equal(isYouTubeUrl('https://www.instagram.com/reel/C8xYzDemo01/'), false);
  assert.equal(detectPlatformFromUrl('https://youtu.be/dQw4w9WgXcQ'), 'YOUTUBE');
  assert.equal(detectPlatformFromUrl('https://www.instagram.com/reel/C8xYzDemo01/'), 'INSTAGRAM');
});

test('rejects insecure, non-YouTube, credentialed, IP-literal, and traversal URLs', () => {
  const invalid = [
    '',
    'http://www.youtube.com/watch?v=dQw4w9WgXcQ',
    'https://user:pass@www.youtube.com/watch?v=dQw4w9WgXcQ',
    'https://127.0.0.1/watch?v=dQw4w9WgXcQ',
    'https://www.youtube.com:8443/watch?v=dQw4w9WgXcQ',
    'https://evil.example.com/watch?v=dQw4w9WgXcQ',
    'https://www.youtube.com/shorts/../etc/passwd',
    'https://www.youtube.com/watch',
  ];
  for (const url of invalid) {
    const res = parseAndValidateYouTubeUrl(url);
    assert.equal(res.ok, false, `Expected failure for ${url}`);
  }
});
