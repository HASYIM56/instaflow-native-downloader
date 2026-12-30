import test from 'node:test';
import assert from 'node:assert/strict';
import {
  compareSemanticVersions,
  formatDisplayTag,
  isNewerVersion,
  normalizeVersionTag,
  parseSemanticVersion,
} from './semver.ts';

test('normalizes and parses v-prefixed, bare, and prerelease tags', () => {
  assert.equal(normalizeVersionTag('v1.2.3'), '1.2.3');
  assert.equal(normalizeVersionTag('V2.4.0-beta.1'), '2.4.0-beta.1');
  assert.equal(normalizeVersionTag('1.2.3'), '1.2.3');
  assert.equal(formatDisplayTag('1.5.2'), 'v1.5.2');
  assert.equal(formatDisplayTag('v1.5'), 'v1.5.0');

  assert.equal(parseSemanticVersion('invalid'), null);
  assert.equal(parseSemanticVersion('vv1.2.3'), null);
  assert.equal(parseSemanticVersion(''), null);
});

test('compares SemVer numerically rather than alphabetically', () => {
  assert.equal(isNewerVersion('v1.10.0', '1.2.0'), true);
  assert.equal(isNewerVersion('1.2.0', 'v1.10.0'), false);
  assert.equal(isNewerVersion('v1.2.3', '1.2.3'), false);
  assert.equal(isNewerVersion('v0.9.9', '1.0.0'), false);
});

test('handles prerelease and build metadata per SemVer 2.0.0', () => {
  assert.equal(isNewerVersion('v1.1.0-build.10', '1.0.0', false), false);
  assert.equal(isNewerVersion('v1.1.0-build.10', '1.0.0', true), true);
  assert.equal(isNewerVersion('v1.0.0-build.42', '1.0.0', true), false);

  const b2 = parseSemanticVersion('v1.0.0-build.2')!;
  const b10 = parseSemanticVersion('v1.0.0-build.10')!;
  const stable = parseSemanticVersion('v1.0.0')!;
  assert.ok(compareSemanticVersions(b10, b2) > 0);
  assert.ok(compareSemanticVersions(stable, b10) > 0);

  const m1 = parseSemanticVersion('1.2.3+meta1')!;
  const m2 = parseSemanticVersion('v1.2.3+meta2')!;
  assert.equal(compareSemanticVersions(m1, m2), 0);

  const h1 = parseSemanticVersion('1.0.0-99999999999999999999991')!;
  const h2 = parseSemanticVersion('1.0.0-99999999999999999999992')!;
  assert.ok(compareSemanticVersions(h2, h1) > 0);

  const z1 = parseSemanticVersion('1.0.0-build.02.1')!;
  const z2 = parseSemanticVersion('1.0.0-build.2.9')!;
  assert.ok(compareSemanticVersions(z2, z1) > 0);
});

test('parses and compares vendor dot-suffix versions like 1.2.1.h56', () => {
  const local = parseSemanticVersion('1.2.1.h56');
  const tagged = parseSemanticVersion('v1.2.1.h56');
  const withPre = parseSemanticVersion('v1.2.1.h56-build.12');
  const withMeta = parseSemanticVersion('1.2.1.h56+meta');

  assert.deepEqual(local, tagged);
  assert.equal(local?.major, 1);
  assert.equal(local?.minor, 2);
  assert.equal(local?.patch, 1);
  assert.equal(local?.buildMetadata, 'h56');
  assert.equal(formatDisplayTag(local), 'v1.2.1');
  assert.deepEqual(withPre?.preRelease, ['build', '12']);
  assert.equal(withMeta?.buildMetadata, 'h56.meta');

  assert.equal(parseSemanticVersion('1.2.1.4'), null);
  assert.equal(parseSemanticVersion('1.2.h56'), null);

  assert.equal(isNewerVersion('v1.2.2', '1.2.1.h56'), true);
  assert.equal(isNewerVersion('v1.3.0', 'v1.2.1.h56'), true);
  assert.equal(isNewerVersion('v1.2.1', '1.2.1.h56'), false);
  assert.equal(isNewerVersion('v1.2.0', '1.2.1.h56'), false);
});
