import { Long } from 'mongodb';
import type {
	EditorLookupResponse,
	EditorRankEntry,
	ExactCountResponse,
	Granularity,
	TopEditorsResponse,
	WindowMeta
} from '../types.ts';
import { Sketch, toBytes } from './cms.ts';
import { backupMessages, editorWindows } from './db.ts';
import { resolveTimeWindow, type TimeWindow } from './time-window.ts';
import { compare } from './verdict.ts';

const WINDOW_MS: Record<Granularity, number> = { '1m': 60_000, '1d': 86_400_000 };

/** What the candidate lists say about one editor. The sketch only knows counts. */
interface CandidateStats {
	peak: number;
	peakAt: string;
	windowsPresent: number;
}

interface Aggregate {
	meta: WindowMeta;
	/** All windows of the period added together. Null if there were none. */
	sketch: Sketch | null;
	candidates: Map<string, CandidateStats>;
}

// --- Reading and merging the windows ---------------------------------------------------

/** Finished periods never change, so their result is kept for a while. */
const CACHE_TTL_MS = 10 * 60_000;
const CACHE_MAX_ENTRIES = 50;
const cache = new Map<string, { expiresAt: number; value: Aggregate }>();

async function loadAggregate(window: TimeWindow): Promise<Aggregate> {
	const key = `${window.granularity}|${window.start.toISOString()}|${window.end.toISOString()}`;
	const cached = window.isLive ? undefined : cache.get(key);
	if (cached && cached.expiresAt > Date.now()) return cached.value;

	// get a connection to mongodb collection
	const collection = await editorWindows(window.granularity);
	const cursor = collection.find(
		{ window_start: { $gte: window.start, $lt: window.end } },
		{
			sort: { window_start: 1 },
			projection: { _id: 0, window_start: 1, total_edits: 1, cms_binary: 1, candidates: 1 },
			promoteBuffers: true // sketches arrive as Buffers
		}
	);

	let sketch: Sketch | null = null;
	let totalEdits = 0;
	let windows = 0;
	let firstWindow: Date | undefined;
	let lastWindow: Date | undefined;
	const candidates = new Map<string, CandidateStats>();

	for await (const doc of cursor) {
		windows++; // counting how many windows comming in in this aggregation (a-minute windows // 1-day window)
		firstWindow ??= doc.window_start;
		lastWindow = doc.window_start;
		totalEdits += Number(doc.total_edits ?? 0);

		if (doc.cms_binary) {
			const bytes = toBytes(doc.cms_binary);
			if (sketch) sketch.merge(bytes);
			else sketch = Sketch.fromBytes(bytes);
		}

		for (const { name, count } of doc.candidates ?? []) {
			if (!name) continue;
			const edits = Number(count ?? 0);
			const stats = candidates.get(name);
			if (!stats) {
				candidates.set(name, { peak: edits, peakAt: doc.window_start.toISOString(), windowsPresent: 1 });
				continue;
			}
			stats.windowsPresent++;
			if (edits > stats.peak) {
				stats.peak = edits;
				stats.peakAt = doc.window_start.toISOString();
			}
		}
	}

	const aggregate: Aggregate = {
		meta: {
			mode: window.mode,
			label: window.label,
			granularity: window.granularity,
			start: window.start.toISOString(),
			end: window.end.toISOString(),
			effectiveStart: (firstWindow ?? window.start).toISOString(),
			effectiveEnd: (lastWindow
				? new Date(lastWindow.getTime() + WINDOW_MS[window.granularity])
				: window.end
			).toISOString(),
			isLive: window.isLive,
			pollIntervalMs: window.pollIntervalMs,
			windowsFound: windows,
			totalEdits,
			minutesCovered: minutesCovered(window, windows),
			sketch: sketch && {
				width: sketch.width,
				depth: sketch.depth,
				relativeError: sketch.relativeError,
				confidence: sketch.confidence,
				maxError: sketch.maxError
			},
			computedAt: new Date().toISOString()
		},
		sketch,
		candidates
	};

	if (!window.isLive) {
		cache.set(key, { expiresAt: Date.now() + CACHE_TTL_MS, value: aggregate });
		if (cache.size > CACHE_MAX_ENTRIES) cache.delete(cache.keys().next().value!); // the oldest
	}
	return aggregate;
}

/**
 * The time that the counted edits are spread over, for turning counts into rates.
 * Minute windows: one minute each, so gaps in the data don't count.
 * Day windows: a whole day each, except that the current day is only partly over.
 */
function minutesCovered(window: TimeWindow, windows: number): number {
	const untilNow = Math.min(window.end.getTime(), Date.now());
	const spanMinutes = Math.max(1, Math.round((untilNow - window.start.getTime()) / 60_000));

	if (windows === 0) return spanMinutes;
	return window.granularity === '1m' ? windows : Math.min(spanMinutes, windows * 1440);
}

/** The backup collection stores event times as whole seconds. */
const toSeconds = (date: Date) => Long.fromNumber(Math.floor(date.getTime() / 1000));

// --- The three questions the dashboard asks --------------------------------------------

/** The editors that appeared in a candidate list, ranked by their estimated edits. */
export async function getTopEditors(params: URLSearchParams, limit: number): Promise<TopEditorsResponse> {
	const { meta, sketch, candidates } = await loadAggregate(resolveTimeWindow(params));
	if (!sketch) return { meta, editors: [] };

	const editors: EditorRankEntry[] = [...candidates].map(([editor, stats]) => {
		const estimate = sketch.estimate(editor);
		return { editor, estimate, perMinute: estimate / meta.minutesCovered, ...stats };
	});

	editors.sort((a, b) => b.estimate - a.estimate || b.peak - a.peak || b.windowsPresent - a.windowsPresent);
	return { meta, editors: editors.slice(0, limit) };
}

/** Any editor by name, also those that were never in a candidate list. */
export async function lookupEditor(params: URLSearchParams, editor: string): Promise<EditorLookupResponse> {
	const { meta, sketch, candidates } = await loadAggregate(resolveTimeWindow(params));
	const estimate = sketch?.estimate(editor) ?? 0;
	const stats = candidates.get(editor);

	return {
		meta,
		result: {
			editor,
			estimate,
			perMinute: estimate / meta.minutesCovered,
			inTopK: stats !== undefined,
			peak: stats?.peak ?? null,
			peakAt: stats?.peakAt ?? null,
			windowsPresent: stats?.windowsPresent ?? 0
		}
	};
}

/**
 * Counts the editor's real events in the backup collection over the same period as
 * the merged windows, and compares the result with the sketch estimate.
 */
export async function getExactEditorCount(params: URLSearchParams, editor: string): Promise<ExactCountResponse> {
	const { meta, sketch } = await loadAggregate(resolveTimeWindow(params));
	const estimate = sketch?.estimate(editor) ?? 0;

	const start = new Date(meta.effectiveStart);
	const end = new Date(meta.effectiveEnd);
	const messages = await backupMessages();

	const startedAt = performance.now();
	const exactCount = await messages.countDocuments({
		user: editor,
		timestamp: { $gte: toSeconds(start), $lt: toSeconds(end) }
	});

	return {
		editor,
		exactCount,
		estimate,
		delta: estimate - exactCount,
		verdict: compare(estimate, exactCount, meta.sketch?.maxError ?? 0, meta.isLive),
		start: meta.effectiveStart,
		end: meta.effectiveEnd,
		queryMs: Math.round(performance.now() - startedAt)
	};
}
