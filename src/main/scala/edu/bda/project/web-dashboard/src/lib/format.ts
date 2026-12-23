import type { Granularity } from './types.ts';

const integer = new Intl.NumberFormat('en-US');
const decimal = new Intl.NumberFormat('en-US', { maximumFractionDigits: 2 });

export const formatCount = (n: number) => integer.format(n);
export const formatRate = (n: number) => decimal.format(n);

export const formatDelta = (delta: number) => (delta >= 0 ? '+' : '') + integer.format(delta);

/** "2026-12-21 10:30Z" from an ISO string */
export const formatUtc = (iso: string) => (iso ? iso.slice(0, 16).replace('T', ' ') + 'Z' : '');

/** Daily windows show only the date */
export const formatWindowStart = (iso: string, granularity: Granularity) =>
	granularity === '1d' ? iso.slice(0, 10) : formatUtc(iso);

/** Name of the window length, for labels like "Peak (min)" */
export const windowUnit = (granularity: Granularity) => (granularity === '1m' ? 'min' : 'day');
