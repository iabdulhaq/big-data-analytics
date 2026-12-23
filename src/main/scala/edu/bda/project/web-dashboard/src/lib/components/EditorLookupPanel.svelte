<script lang="ts">
	import { fetchJson, isAbort } from '#lib/fetch-json.ts';
	import { formatCount, formatDelta, formatRate, formatUtc, formatWindowStart, windowUnit } from '#lib/format.ts';
	import { ratePer, type SpamSettings } from '#lib/rates.ts';
	import { buildTimeRangeParams, createDefaultTimeRange } from '#lib/time-range.ts';
	import type { EditorLookupResponse, ExactCountResponse, TimeRangeQuery } from '#lib/types.ts';
	import TimeRangeBar from './TimeRangeBar.svelte';
	import VerdictBadge from './VerdictBadge.svelte';

	let { settings }: { settings: SpamSettings } = $props();

	let timeRange = $state(createDefaultTimeRange('7d'));
	let username = $state('');
	let loading = $state(false);
	let error = $state<string | null>(null);
	let payload = $state<EditorLookupResponse | null>(null);
	let recentUsers = $state<string[]>([]);

	// The exact count of the editor that is shown, if it was asked for
	let exactLoading = $state(false);
	let exactError = $state<string | null>(null);
	let exactResult = $state<ExactCountResponse | null>(null);

	let lookupController: AbortController | undefined;
	let exactController: AbortController | undefined;
	let shownQuery = ''; // the URL parameters of the lookup that is shown

	/** Looks an editor up in a time range. The leaderboard calls this when a name is clicked. */
	export function inspect(editor: string, range: TimeRangeQuery) {
		username = editor;
		timeRange = { ...range };
		void runLookup();
	}

	async function runLookup(editor = username, range = timeRange) {
		const name = editor.trim();
		if (!name) {
			error = 'Enter a Wikimedia editor username (case-sensitive).';
			return;
		}

		lookupController?.abort(); // only the newest request counts
		exactController?.abort();
		const current = (lookupController = new AbortController());

		loading = true;
		error = null;
		exactResult = null;
		exactError = null;
		exactLoading = false;

		try {
			const params = buildTimeRangeParams(range);
			params.set('user', name);
			payload = await fetchJson<EditorLookupResponse>(`/api/editors/lookup?${params}`, current.signal);
			shownQuery = params.toString();
			recentUsers = [name, ...recentUsers.filter((user) => user !== name)].slice(0, 6);
		} catch (cause) {
			if (isAbort(cause)) return;
			error = cause instanceof Error ? cause.message : 'Lookup failed.';
		} finally {
			if (lookupController === current) loading = false;
			await verifyExact()
		}
	}

	async function verifyExact() {
		exactController?.abort();
		const current = (exactController = new AbortController());

		exactLoading = true;
		exactError = null;

		try {
			exactResult = await fetchJson<ExactCountResponse>(`/api/editors/exact?${shownQuery}`, current.signal);
		} catch (cause) {
			if (isAbort(cause)) return;
			exactError = cause instanceof Error ? cause.message : 'Exact verification failed.';
		} finally {
			if (exactController === current) exactLoading = false;
		}
	}

	function changeTimeRange(next: TimeRangeQuery) {
		timeRange = next;
		if (username.trim()) void runLookup(username, next);
	}

	function submit(event: SubmitEvent) {
		event.preventDefault();
		void runLookup();
	}

	let maxError = $derived(payload?.meta.sketch?.maxError ?? 0);
	let isFlaggedSpam = $derived(payload ? ratePer(payload.result.perMinute, settings.unit) >= settings.threshold : false);

	// A small count by an editor outside the candidate lists can be nothing but collisions
	let isWithinNoise = $derived(
		payload !== null &&
			!payload.result.inTopK &&
			payload.result.estimate > 0 &&
			payload.result.estimate <= maxError
	);
</script>

<div class="inquiry-stack">
	<TimeRangeBar
		title="Inquiry Time Range"
		value={timeRange}
		meta={payload?.meta ?? null}
		{loading}
		onchange={changeTimeRange}
		onrefresh={username.trim() ? () => runLookup() : undefined}
	/>

	<section class="panel">
		<div class="panel-header">
			<div>
				<h2>Editor CMS Inquiry (Any User)</h2>
				<p class="subtitle">
					Query any Wikimedia username—even outside Top-K—using the merged Spark Count-Min Sketch
					over this panel's selected time period, then optionally verify against the exact backup
					collection.
				</p>
			</div>
		</div>

		<form class="search-form" onsubmit={submit}>
			<div class="input-wrap">
				<input
					type="text"
					placeholder="Exact Wikimedia username (case-sensitive)"
					bind:value={username}
					autocomplete="off"
				/>
				<button type="submit" class="query-btn" disabled={loading}>
					{loading ? 'Querying CMS...' : 'Query Editor'}
				</button>
			</div>

			{#if recentUsers.length > 0}
				<div class="recent-row">
					<span class="recent-label">Recent:</span>
					{#each recentUsers as u (u)}
						<button
							type="button"
							class="chip"
							onclick={() => {
								username = u;
								runLookup(u, timeRange)
							}}
						>
							{u}
						</button>
					{/each}
				</div>
			{/if}
		</form>

		{#if error}
			<div class="state-banner error">{error}</div>
		{:else if !payload}
			<div class="state-banner">
				Enter any editor name above and select a realtime or calendar period to
				estimate their edit volume via Count-Min Sketch.
			</div>
		{:else}
			<div class="result-body">
				<div class="result-header">
					<div class="identity">
						<h3>{payload.result.editor}</h3>
						<div class="badges">
							{#if payload.result.inTopK}
								<span class="badge badge-topk">In Top-K Candidates</span>
							{:else}
								<span class="badge badge-warn">Long-Tail Editor (CMS Only)</span>
							{/if}
							{#if isFlaggedSpam}
								<span class="badge badge-spam">Exceeds Spam Threshold</span>
							{:else}
								<span class="badge badge-normal">Normal Rate</span>
							{/if}
						</div>
					</div>
					<div class="period-summary">
						<strong>{payload.meta.label}</strong>
						<span>
							{payload.meta.windowsFound}
							{windowUnit(payload.meta.granularity)} windows merged ·
							{formatCount(payload.meta.totalEdits)} total edits
						</span>
					</div>
				</div>

				{#if payload.meta.windowsFound === 0}
					<div class="notice warning">
						No aggregated windows exist in MongoDB for <strong>{payload.meta.label}</strong>.
					</div>
				{:else}
					<div class="metrics-grid">
						<div class="metric primary">
							<span class="m-label">CMS Estimated Edits</span>
							<strong class="m-value">{formatCount(payload.result.estimate)}</strong>
							<span class="m-sub">
								Upper bound · max error ±{formatCount(maxError)}
							</span>
						</div>

						<div class="metric">
							<span class="m-label">Top-K Presence</span>
							<strong class="m-value">
								{#if payload.result.inTopK}
									{formatCount(payload.result.windowsPresent)}
									<small>/ {formatCount(payload.meta.windowsFound)} win</small>
								{:else}
									Long-Tail
								{/if}
							</strong>
							<span class="m-sub">
								{#if payload.result.inTopK}
									Appeared in Top-K heap in {formatCount(payload.result.windowsPresent)} windows
								{:else}
									0 / {formatCount(payload.meta.windowsFound)} windows · CMS hash estimate only
								{/if}
							</span>
						</div>

						<div class="metric">
							<span class="m-label">Average Edit Rate</span>
							<strong class="m-value">
								{formatRate(ratePer(payload.result.perMinute, 'hour'))}
								<small>/hr</small>
							</strong>
							<span class="m-sub">
								{formatRate(payload.result.perMinute)} /min · {formatRate(ratePer(payload.result.perMinute, 'day'))} /day
							</span>
						</div>

						<div class="metric">
							<span class="m-label">Peak Window ({windowUnit(payload.meta.granularity)})</span>
							<strong class="m-value">
								{payload.result.peak !== null ? formatCount(payload.result.peak) : '—'}
							</strong>
							<span class="m-sub">
								{#if payload.result.peakAt}
									{formatWindowStart(payload.result.peakAt, payload.meta.granularity)}
								{:else}
									Peak tracked for Top-K candidates only
								{/if}
							</span>
						</div>
					</div>

					<div class="exact-panel">
						<div class="exact-panel-left">
							<span class="m-label">On-Demand Exact Verification (Backup DB)</span>
							{#if exactResult}
								<div class="exact-stats">
									<strong class="exact-num">{formatCount(exactResult.exactCount)}</strong>
									<span class="exact-unit">exact edits</span>
									<span class="exact-delta">(CMS &Delta; {formatDelta(exactResult.delta)})</span>
									<VerdictBadge verdict={exactResult.verdict} />
								</div>
								<span class="m-sub">
									Queried {formatUtc(exactResult.start)} → {formatUtc(exactResult.end)}
									in {exactResult.queryMs} ms
								</span>
							{:else if exactError}
								<span class="exact-err-msg">{exactError}</span>
							{:else}
								<span class="m-sub">
									Count exact events for <strong>{payload.result.editor}</strong> across merged
									window span ({formatUtc(payload.meta.effectiveStart)} →
									{formatUtc(payload.meta.effectiveEnd)}).
								</span>
							{/if}
						</div>

						<button type="button" class="exact-btn" onclick={verifyExact} disabled={exactLoading}>
							{#if exactLoading}
								Querying Backup...
							{:else if exactResult}
								Re-verify Exact Count
							{:else}
								Verify Exact Count
							{/if}
						</button>
					</div>

					{#if isWithinNoise}
						<div class="notice info">
							<strong>Note on small long-tail counts:</strong> The CMS estimate ({formatCount(
								payload.result.estimate
							)}) is within the theoretical hash-collision margin (±{formatCount(
								maxError
							)} across {formatCount(payload.meta.totalEdits)} total edits). Narrowing the time
							period reduces the error bound proportionally.
						</div>
					{/if}
				{/if}
			</div>
		{/if}
	</section>
</div>

<style>
	.inquiry-stack {
		display: flex;
		flex-direction: column;
		gap: 14px;
	}

	.search-form {
		padding: 16px 20px;
		background: var(--surface-alt);
		border-bottom: 1px solid var(--border);
		display: flex;
		flex-direction: column;
		gap: 10px;
	}

	.input-wrap {
		display: flex;
		flex-wrap: wrap;
		gap: 10px;
	}

	.input-wrap input {
		flex: 1 1 280px;
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		padding: 10px 14px;
		font-size: 0.92rem;
		color: var(--ink);
		background: #ffffff;
	}

	.input-wrap input:focus {
		outline: 2px solid #93c5fd;
		border-color: var(--accent);
	}

	.query-btn {
		border: none;
		background: var(--accent);
		color: #ffffff;
		font-size: 0.88rem;
		font-weight: 600;
		padding: 10px 20px;
		border-radius: 8px;
		cursor: pointer;
		white-space: nowrap;
	}

	.query-btn:hover:not(:disabled) {
		background: var(--accent-strong);
	}

	.query-btn:disabled {
		opacity: 0.65;
		cursor: wait;
	}

	.recent-row {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 6px;
	}

	.recent-label {
		font-size: 0.76rem;
		font-weight: 600;
		color: var(--muted);
	}

	.chip {
		border: 1px solid var(--border-strong);
		background: #ffffff;
		color: var(--text-mid);
		font-size: 0.76rem;
		font-weight: 500;
		padding: 3px 9px;
		border-radius: 999px;
		cursor: pointer;
	}

	.chip:hover {
		border-color: var(--accent);
		color: var(--accent-strong);
	}

	.result-body {
		padding: 20px;
		display: flex;
		flex-direction: column;
		gap: 16px;
	}

	.result-header {
		display: flex;
		flex-wrap: wrap;
		justify-content: space-between;
		align-items: flex-start;
		gap: 12px;
	}

	.identity h3 {
		margin: 0 0 8px;
		font-size: 1.25rem;
		font-weight: 700;
		color: var(--ink);
	}

	.badges {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}

	.period-summary {
		display: flex;
		flex-direction: column;
		align-items: flex-end;
		font-size: 0.8rem;
		color: var(--muted);
	}

	.period-summary strong {
		color: var(--ink);
		font-size: 0.9rem;
	}

	.metrics-grid {
		display: grid;
		grid-template-columns: repeat(4, minmax(0, 1fr));
		gap: 12px;
	}

	@media (max-width: 960px) {
		.metrics-grid {
			grid-template-columns: repeat(2, minmax(0, 1fr));
		}
	}

	@media (max-width: 560px) {
		.metrics-grid {
			grid-template-columns: 1fr;
		}
	}

	.metric {
		background: var(--surface-alt);
		border: 1px solid var(--border);
		border-radius: 10px;
		padding: 14px;
		display: flex;
		flex-direction: column;
		gap: 4px;
	}

	.metric.primary {
		background: #eff6ff;
		border-color: #bfdbfe;
	}

	.m-label {
		font-size: 0.72rem;
		font-weight: 700;
		text-transform: uppercase;
		letter-spacing: 0.05em;
		color: var(--muted);
	}

	.metric.primary .m-label {
		color: #1e40af;
	}

	.m-value {
		font-size: 1.38rem;
		font-weight: 700;
		color: var(--ink);
		font-variant-numeric: tabular-nums;
	}

	.m-value small {
		font-size: 0.85rem;
		font-weight: 600;
		color: var(--muted);
	}

	.m-sub {
		font-size: 0.76rem;
		color: var(--muted);
	}

	.exact-panel {
		display: flex;
		flex-wrap: wrap;
		justify-content: space-between;
		align-items: center;
		gap: 12px;
		padding: 14px 16px;
		background: var(--surface-alt);
		border: 1px solid var(--border-strong);
		border-radius: 10px;
	}

	.exact-panel-left {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}

	.exact-stats {
		display: flex;
		flex-wrap: wrap;
		align-items: baseline;
		gap: 8px;
	}

	.exact-num {
		font-size: 1.3rem;
		font-weight: 700;
		color: var(--ink);
		font-variant-numeric: tabular-nums;
	}

	.exact-unit {
		font-size: 0.82rem;
		font-weight: 600;
		color: var(--text-soft);
	}

	.exact-delta {
		font-size: 0.82rem;
		font-weight: 600;
		color: var(--text-mid);
		font-variant-numeric: tabular-nums;
	}

	.exact-err-msg {
		font-size: 0.82rem;
		font-weight: 600;
		color: var(--danger);
	}

	.exact-btn {
		border: 1px solid var(--ink);
		background: var(--ink);
		color: #ffffff;
		font-size: 0.82rem;
		font-weight: 600;
		padding: 8px 16px;
		border-radius: 8px;
		cursor: pointer;
		white-space: nowrap;
	}

	.exact-btn:hover:not(:disabled) {
		background: #1e293b;
	}

	.exact-btn:disabled {
		opacity: 0.65;
		cursor: wait;
	}

	.notice {
		padding: 12px 14px;
		border-radius: 8px;
		font-size: 0.83rem;
		line-height: 1.45;
	}

	.notice.info {
		background: var(--surface-alt);
		border: 1px solid var(--border-strong);
		color: var(--text-mid);
	}

	.notice.warning {
		background: #fffbeb;
		border: 1px solid #fde68a;
		color: #92400e;
	}
</style>
