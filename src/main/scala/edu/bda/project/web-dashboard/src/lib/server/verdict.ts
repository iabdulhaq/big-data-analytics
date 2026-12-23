import type { Verdict } from '../types.ts';

/**
 * Compares a sketch estimate with the exact count. An estimate is never too low, so it
 * should be above the exact count by at most `maxError`. A live period can show an
 * estimate that is lower, because the newest window was still being written.
 */
export function compare(estimate: number, exact: number, maxError: number, isLive: boolean): Verdict {
	const delta = estimate - exact;
	if (delta >= 0 && delta <= maxError) return 'within-bound';
	return isLive && delta < 0 ? 'live-lag' : 'outside-bound';
}
