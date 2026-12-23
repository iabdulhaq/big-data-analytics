import type { CalendarPeriod, Granularity, RealtimeRange, TimeRangeQuery } from './types.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;

/**
 * The "realtime" presets. Short ranges use the 1-minute collection, long ones the
 * 1-day collection. The server and the picker both read this table.
 */
export const REALTIME_RANGES: Record<
	RealtimeRange,
	{ label: string; short: string; ms: number; granularity: Granularity; pollMs: number }
> = {
	'1h': { label: 'Last 1 Hour', short: '1H', ms: HOUR, granularity: '1m', pollMs: 10_000 },
	'6h': { label: 'Last 6 Hours', short: '6H', ms: 6 * HOUR, granularity: '1m', pollMs: 10_000 },
	'24h': { label: 'Last 24 Hours', short: '24H', ms: 24 * HOUR, granularity: '1m', pollMs: 15_000 },
	'2d': { label: 'Last 2 Days', short: '2D', ms: 2 * DAY, granularity: '1d', pollMs: 60_000 },
	'7d': { label: 'Last 7 Days', short: '7D', ms: 7 * DAY, granularity: '1d', pollMs: 60_000 },
	'30d': { label: 'Last 30 Days', short: '30D', ms: 30 * DAY, granularity: '1d', pollMs: 60_000 },
	'1y': { label: 'Last 1 Year', short: '1Y', ms: 365 * DAY, granularity: '1d', pollMs: 60_000 }
};

/** Custom ranges up to this long use the 1-minute collection */
export const CUSTOM_MINUTE_TIER_MAX_HOURS = 48;

/** "2026-12-21", "2026-12", or "2026", in UTC */
export function defaultCalendarValue(period: CalendarPeriod): string {
	const iso = new Date().toISOString();
	return period === 'day' ? iso.slice(0, 10) : period === 'month' ? iso.slice(0, 7) : iso.slice(0, 4);
}

export function createDefaultTimeRange(range: RealtimeRange = '1h'): TimeRangeQuery {
	const now = new Date();
	return {
		mode: 'realtime',
		range,
		period: 'day',
		value: defaultCalendarValue('day'),
		customStart: new Date(now.getTime() - HOUR).toISOString().slice(0, 16),
		customEnd: now.toISOString().slice(0, 16)
	};
}

/** The URL parameters the API understands. */
export function buildTimeRangeParams(query: TimeRangeQuery): URLSearchParams {
	const params = new URLSearchParams({ mode: query.mode });

	if (query.mode === 'realtime') {
		params.set('range', query.range);
	} else if (query.mode === 'calendar') {
		params.set('period', query.period);
		params.set('value', query.value);
	} else {
		// <input type="datetime-local"> gives "2026-12-21T10:30", read here as UTC
		const toIso = (value: string) => (value.endsWith('Z') ? value : `${value}:00.000Z`);
		params.set('start', toIso(query.customStart));
		params.set('end', toIso(query.customEnd));
	}
	return params;
}
