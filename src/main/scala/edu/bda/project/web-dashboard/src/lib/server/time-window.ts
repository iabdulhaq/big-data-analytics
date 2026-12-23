import { CUSTOM_MINUTE_TIER_MAX_HOURS, REALTIME_RANGES } from '../time-range.ts';
import type { CalendarPeriod, Granularity, RealtimeRange, TimeMode } from '../types.ts';
import { InputError } from './errors.ts';

const DAY = 86_400_000;

//Represent Requested Time Window 
export interface TimeWindow {
	mode: TimeMode;
	label: string;
	granularity: Granularity;
	/** Windows that start in [start, end) are included */
	start: Date;
	end: Date;
	/** True if `end` has not been reached yet, so new windows may still arrive */
	isLive: boolean;
	pollIntervalMs: number;
}

/** Reads the time range from the URL parameters that `buildTimeRangeParams` makes. */
export function resolveTimeWindow(params: URLSearchParams, now = new Date()): TimeWindow {
	const mode = params.get('mode') ?? 'realtime';
	if (mode === 'realtime') return realtimeWindow(params, now);
	if (mode === 'calendar') return calendarWindow(params, now);
	if (mode === 'custom') return customWindow(params, now);
	throw new InputError(`Invalid mode "${mode}".`);
}

function realtimeWindow(params: URLSearchParams, now: Date): TimeWindow {
	const range = (params.get('range') ?? '1h') as RealtimeRange;
	const preset = REALTIME_RANGES[range] ?? REALTIME_RANGES['1h'];

	const start = new Date(now.getTime() - preset.ms);
	// A daily window starts at midnight, so go back to the midnight before `start`
	//TODO-IBRAHIM
	//if (preset.granularity === '1d') start.setUTCHours(0, 0, 0, 0);
	//else start.setUTCSeconds(0, 0);

	return {
		mode: 'realtime',
		label: preset.label,
		granularity: preset.granularity,
		start,
		end: now,
		isLive: true,
		pollIntervalMs: preset.pollMs
	};
}

function calendarWindow(params: URLSearchParams, now: Date): TimeWindow {
	const period = (params.get('period') ?? 'day') as CalendarPeriod;
	const value = params.get('value') ?? now.toISOString().slice(0, 10);

	let start: Date;
	let end: Date;
	if (period === 'day') {
		start = new Date(`${value}T00:00:00.000Z`);
		end = new Date(start.getTime() + DAY);
	} else if (period === 'month') {
		const [year, month] = value.split('-').map(Number);
		start = new Date(Date.UTC(year, month - 1, 1));
		end = new Date(Date.UTC(year, month, 1));
	} else if (period === 'year') {
		const year = Number(value);
		start = new Date(Date.UTC(year, 0, 1));
		end = new Date(Date.UTC(year + 1, 0, 1));
	} else {
		throw new InputError(`Invalid calendar period "${period}".`);
	}

	if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime())) {
		throw new InputError('Invalid calendar date value.');
	}

	const isLive = now >= start && now < end;
	return {
		mode: 'calendar',
		label: value,
		granularity: '1d',
		start,
		end,
		isLive,
		pollIntervalMs: isLive ? 60_000 : 0
	};
}

function customWindow(params: URLSearchParams, now: Date): TimeWindow {
	const startParam = params.get('start');
	const endParam = params.get('end');
	if (!startParam || !endParam) throw new InputError('Custom mode requires both start and end UTC timestamps.');

	const start = new Date(startParam);
	const end = new Date(endParam);
	if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || start >= end) {
		throw new InputError('Invalid custom UTC time bounds.');
	}

	const hours = (end.getTime() - start.getTime()) / 3_600_000;
	const granularity: Granularity = hours <= CUSTOM_MINUTE_TIER_MAX_HOURS ? '1m' : '1d';
	const isLive = now >= start && now <= end;
	const utc = (date: Date) => date.toISOString().slice(0, 16).replace('T', ' ') + 'Z';

	return {
		mode: 'custom',
		label: `${utc(start)} – ${utc(end)}`,
		granularity,
		start,
		end,
		isLive,
		pollIntervalMs: isLive ? (granularity === '1m' ? 10_000 : 60_000) : 0
	};
}
