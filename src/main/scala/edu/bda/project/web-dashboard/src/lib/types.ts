/** Types shared by the server and the browser. */

export type Granularity = '1m' | '1d';
export type TimeMode = 'realtime' | 'calendar' | 'custom';
export type RealtimeRange = '1h' | '6h' | '24h' | '2d' | '7d' | '30d' | '1y';
export type CalendarPeriod = 'day' | 'month' | 'year';

/** What the time range picker holds. It becomes URL parameters (see time-range.ts). */
export interface TimeRangeQuery {
	mode: TimeMode;
	range: RealtimeRange;
	period: CalendarPeriod;
	value: string;
	customStart: string;
	customEnd: string;
}

/** Size and accuracy of the merged count-min sketch. */
export interface SketchInfo {
	width: number;
	depth: number;
	/** Estimates may be too high by at most relativeError x total edits */
	relativeError: number;
	confidence: number;
	maxError: number;
}

/** Describes the windows that were merged to answer a request. */
export interface WindowMeta {
	mode: TimeMode;
	label: string;
	granularity: Granularity;
	/** What was asked for */
	start: string;
	end: string;
	/** What was found: from the first window to the end of the last one */
	effectiveStart: string;
	effectiveEnd: string;
	isLive: boolean;
	/** How often the browser should ask again. 0 means never. */
	pollIntervalMs: number;
	windowsFound: number;
	totalEdits: number;
	/** The time the edits were spread over. Used to turn counts into rates. */
	minutesCovered: number;
	/** Null when no window had a sketch */
	sketch: SketchInfo | null;
	computedAt: string;
}

export interface EditorRankEntry {
	editor: string;
	/** Count-min estimate over the whole period */
	estimate: number;
	/** Edits per minute, averaged over the period */
	perMinute: number;
	/** Most edits in one window, and when. Only known from the top-candidate lists. */
	peak: number;
	peakAt: string;
	/** Windows whose candidate list included this editor */
	windowsPresent: number;
}

export interface TopEditorsResponse {
	meta: WindowMeta;
	editors: EditorRankEntry[];
}

export interface EditorLookupResult {
	editor: string;
	estimate: number;
	perMinute: number;
	/** False for editors that were never in a top-candidate list */
	inTopK: boolean;
	peak: number | null;
	peakAt: string | null;
	windowsPresent: number;
}

export interface EditorLookupResponse {
	meta: WindowMeta;
	result: EditorLookupResult;
}

/**
 * How the exact count compares with the estimate. An estimate is never too low, so:
 * within-bound: it is above the exact count by at most the error bound
 * live-lag: it is below it, because the live window was still being written
 * outside-bound: anything else, which should not happen
 */
export type Verdict = 'within-bound' | 'live-lag' | 'outside-bound';

export interface ExactCountResponse {
	editor: string;
	exactCount: number;
	estimate: number;
	/** estimate - exactCount */
	delta: number;
	verdict: Verdict;
	start: string;
	end: string;
	queryMs: number;
}
