import assert from 'node:assert/strict';
import { test } from 'node:test';
import { formatDelta, formatRate, formatUtc, formatWindowStart } from '../src/lib/format.ts';
import { checkSpam, createSpamSettings, ratePer } from '../src/lib/rates.ts';

test('rates convert between minutes, hours and days', () => {
	assert.equal(ratePer(2, 'min'), 2);
	assert.equal(ratePer(2, 'hour'), 120);
	assert.equal(ratePer(2, 'day'), 2880);
});

test('spam is flagged by sustained rate, or optionally by a burst', () => {
	const settings = { ...createSpamSettings(), unit: 'hour' as const, threshold: 60 };
	assert.deepEqual(checkSpam({ perMinute: 1, peak: 10 }, settings), { rate: 60, byRate: true, byBurst: false, isSpam: true });
	assert.equal(checkSpam({ perMinute: 0.5, peak: 900 }, settings).isSpam, false); // burst flag is off

	const withBurst = { ...settings, burstEnabled: true, burstThreshold: 500 };
	const flags = checkSpam({ perMinute: 0.5, peak: 900 }, withBurst);
	assert.deepEqual([flags.byRate, flags.byBurst, flags.isSpam], [false, true, true]);
});

test('formatting', () => {
	assert.equal(formatRate(1234.5678), '1,234.57');
	assert.equal(formatDelta(5), '+5');
	assert.equal(formatDelta(-5), '-5');
	assert.equal(formatUtc('2026-12-21T10:30:00.000Z'), '2026-12-21 10:30Z');
	assert.equal(formatWindowStart('2026-12-21T00:00:00.000Z', '1d'), '2026-12-21');
	assert.equal(formatWindowStart('2026-12-21T10:30:00.000Z', '1m'), '2026-12-21 10:30Z');
});
