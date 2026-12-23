import assert from 'node:assert/strict';
import { test } from 'node:test';
import { InputError } from '../src/lib/server/errors.ts';
import { resolveTimeWindow } from '../src/lib/server/time-window.ts';
import { compare } from '../src/lib/server/verdict.ts';
import { buildTimeRangeParams, createDefaultTimeRange } from '../src/lib/time-range.ts';

const now = new Date('2026-12-21T10:30:15.000Z');
const resolve = (query: string) => resolveTimeWindow(new URLSearchParams(query), now);

test('realtime presets: short ranges use minute windows, long ones daily windows', () => {
	const hour = resolve('mode=realtime&range=1h');
	assert.equal(hour.granularity, '1m');
	assert.equal(hour.start.toISOString(), '2026-12-21T09:30:15.000Z');
	assert.equal(hour.end, now);
	assert.ok(hour.isLive);
	assert.equal(hour.pollIntervalMs, 10_000);

	const week = resolve('mode=realtime&range=7d');
	assert.equal(week.granularity, '1d');
	assert.equal(week.start.toISOString(), '2026-12-14T00:00:00.000Z'); // back to midnight
});

test('realtime falls back to one hour for an unknown range, and is the default mode', () => {
	assert.equal(resolve('mode=realtime&range=bogus').label, 'Last 1 Hour');
	assert.equal(resolve('').label, 'Last 1 Hour');
});

test('calendar day, month and year', () => {
	const day = resolve('mode=calendar&period=day&value=2026-12-21');
	assert.deepEqual([day.start.toISOString(), day.end.toISOString(), day.isLive], ['2026-12-21T00:00:00.000Z', '2026-12-22T00:00:00.000Z', true]);

	const month = resolve('mode=calendar&period=month&value=2026-02');
	assert.deepEqual([month.start.toISOString(), month.end.toISOString(), month.isLive], ['2026-02-01T00:00:00.000Z', '2026-03-01T00:00:00.000Z', false]);
	assert.equal(month.pollIntervalMs, 0);

	const year = resolve('mode=calendar&period=year&value=2025');
	assert.deepEqual([year.start.toISOString(), year.end.toISOString()], ['2025-01-01T00:00:00.000Z', '2026-01-01T00:00:00.000Z']);
	assert.equal(year.granularity, '1d');
});

test('custom ranges: up to 48 hours use minute windows', () => {
	const short = resolve('mode=custom&start=2026-12-19T10:30:00.000Z&end=2026-12-21T10:30:00.000Z');
	assert.equal(short.granularity, '1m');
	const long = resolve('mode=custom&start=2026-12-19T10:29:00.000Z&end=2026-12-21T10:30:00.000Z');
	assert.equal(long.granularity, '1d');
});

test('bad input is an InputError, so the API answers 400', () => {
	for (const query of [
		'mode=nope',
		'mode=calendar&period=day&value=not-a-date',
		'mode=calendar&period=month&value=abc',
		'mode=calendar&period=decade&value=2026',
		'mode=custom',
		'mode=custom&start=2026-12-21T10:00:00Z',
		'mode=custom&start=2026-12-21T10:00:00Z&end=2026-12-20T10:00:00Z',
		'mode=custom&start=bad&end=worse'
	]) {
		assert.throws(() => resolve(query), InputError, query);
	}
});

test('what the picker builds is what the server reads', () => {
	const query = createDefaultTimeRange('24h');
	assert.equal(resolve(buildTimeRangeParams(query).toString()).label, 'Last 24 Hours');

	const custom = buildTimeRangeParams({ ...query, mode: 'custom', customStart: '2026-12-21T09:00', customEnd: '2026-12-21T10:00' });
	assert.equal(custom.get('start'), '2026-12-21T09:00:00.000Z');
	assert.equal(resolve(custom.toString()).granularity, '1m');
});

test('verdict: an estimate may be above the exact count by up to the error bound', () => {
	assert.equal(compare(105, 100, 5, false), 'within-bound');
	assert.equal(compare(100, 100, 0, false), 'within-bound');
	assert.equal(compare(106, 100, 5, false), 'outside-bound');
	assert.equal(compare(95, 100, 5, false), 'outside-bound'); // below the exact count: impossible for a finished period
	assert.equal(compare(95, 100, 5, true), 'live-lag'); // possible while windows are still written
});
