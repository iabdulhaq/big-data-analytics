<script lang="ts">
	import { fetchJson, isAbort } from '#lib/fetch-json.ts';
	import { formatCount, formatDelta, formatRate, formatWindowStart, windowUnit } from '#lib/format.ts';
	import { checkSpam, RATE_UNITS, type RateUnit, type SpamSettings, type SpamViewMode } from '#lib/rates.ts';
	import type { EditorRankEntry, ExactCountResponse, WindowMeta } from '#lib/types.ts';
	import VerdictBadge from './VerdictBadge.svelte';

	interface Props {
		editors: EditorRankEntry[];
		meta: WindowMeta | null;
		/** The time range as URL parameters. Also used to ask for exact counts of the same period. */
		rangeQuery: string;
		loading?: boolean;
		error?: string | null;
		settings: SpamSettings;
		oninspect: (editor: string) => void;
	}

	let { editors, meta, rangeQuery, loading = false, error = null, settings = $bindable(), oninspect }: Props = $props();

	const viewModes: { id: SpamViewMode; label: string }[] = [
		{ id: 'highlight', label: 'Highlight' },
		{ id: 'hide', label: 'Hide Spam' },
		{ id: 'only', label: 'Spam Only' }
	];

	let searchQuery = $state('');
	let showPeakCol = $state(true);
	let pageSize = $state(50);

	// Exact counts that were asked for, by editor name
	type Check =
		| { state: 'loading' }
		| { state: 'error'; message: string }
		| { state: 'done'; result: ExactCountResponse };
	let checks = $state<Record<string, Check>>({});
	let checkController = new AbortController();

	// Exact counts belong to one time range, so a new range starts over
	$effect(() => {
		void rangeQuery;
		checkController.abort();
		checkController = new AbortController();
		checks = {};
	});

	let slider = $derived(RATE_UNITS[settings.unit].slider);
	let peakUnit = $derived(windowUnit(meta?.granularity ?? '1m'));
	let errorTooltip = $derived(
		meta?.sketch
			? `CMS upper-bound estimate (max theoretical overcount ±${formatCount(meta.sketch.maxError)})`
			: 'CMS upper-bound estimate'
	);

	let rows = $derived(editors.map((entry) => ({ entry, ...checkSpam(entry, settings) })));

	let filtered = $derived.by(() => {
		const search = searchQuery.trim().toLowerCase();
		return rows.filter((row) => {
			if (settings.view === 'hide' && row.isSpam) return false;
			if (settings.view === 'only' && !row.isSpam) return false;
			return !search || row.entry.editor.toLowerCase().includes(search);
		});
	});

	let visibleRows = $derived(pageSize === 0 ? filtered : filtered.slice(0, pageSize));
	let verifiedCount = $derived(Object.values(checks).filter((check) => check.state === 'done').length);

	function setUnit(unit: RateUnit) {
		settings.unit = unit;
		settings.threshold = RATE_UNITS[unit].defaultThreshold;
	}

	async function verify(editor: string) {
		checks[editor] = { state: 'loading' };
		try {
			const params = new URLSearchParams(rangeQuery);
			params.set('user', editor);
			const result = await fetchJson<ExactCountResponse>(`/api/editors/exact?${params}`, checkController.signal);
			checks[editor] = { state: 'done', result };
		} catch (cause) {
			if (isAbort(cause)) return;
			checks[editor] = { state: 'error', message: cause instanceof Error ? cause.message : 'Exact check failed.' };
		}
	}
</script>

<section class="panel">
	<div class="panel-header">
		<div>
			<h2>Top Editors Leaderboard</h2>
			<p class="subtitle">
				Ranked by merged Count-Min Sketch estimates across selected windows. Click any editor to run
				a CMS Inquiry, or click <strong>Verify</strong> to check the exact backup count.
			</p>
		</div>
		<div class="header-meta">
			{#if verifiedCount > 0}
				<button type="button" class="clear-verified-btn" onclick={() => (checks = {})}>
					Clear {verifiedCount} verified
				</button>
			{/if}
			{#if meta}
				<span class="pill-info">
					{filtered.length} shown of {editors.length}
				</span>
			{/if}
		</div>
	</div>

	<div class="controls-box">
		<div class="control-row">
			<div class="slider-block">
				<div class="slider-header">
					<label for="spam-slider">
						Spam Rate Threshold:
						<strong>{settings.threshold} {RATE_UNITS[settings.unit].label}</strong>
					</label>
					<div class="unit-tabs">
						{#each Object.entries(RATE_UNITS) as [unit, config] (unit)}
							<button
								type="button"
								class:active={settings.unit === unit}
								onclick={() => setUnit(unit as RateUnit)}
							>
								{config.short}
							</button>
						{/each}
					</div>
				</div>
				<input
					id="spam-slider"
					type="range"
					min={slider.min}
					max={slider.max}
					step={slider.step}
					bind:value={settings.threshold}
				/>
			</div>

			<div class="mode-block">
				<span class="mini-label">Spam Display</span>
				<div class="segmented">
					{#each viewModes as mode (mode.id)}
						<button
							type="button"
							class:active={settings.view === mode.id}
							onclick={() => (settings.view = mode.id)}
						>
							{mode.label}
						</button>
					{/each}
				</div>
			</div>
		</div>

		<div class="control-row secondary-row">
			<div class="toggles-group">
				<label class="checkbox-label">
					<input type="checkbox" bind:checked={settings.burstEnabled} />
					<span>Burst Peak Flag &ge;</span>
					<input
						type="number"
						class="burst-input"
						min="1"
						step="10"
						value={settings.burstThreshold}
						disabled={!settings.burstEnabled}
						oninput={(e) => {
							const value = Number(e.currentTarget.value);
							if (value > 0) settings.burstThreshold = value;
						}}
					/>
					<span class="unit-hint">/{peakUnit}</span>
				</label>

				<label class="checkbox-label">
					<input type="checkbox" bind:checked={showPeakCol} />
					<span>Show Peak Column</span>
				</label>
			</div>

			<div class="search-group">
				<input
					type="search"
					class="search-input"
					placeholder="Filter table by editor name..."
					bind:value={searchQuery}
				/>
			</div>
		</div>
	</div>

	{#if error}
		<div class="state-banner error">{error}</div>
	{:else if loading && editors.length === 0}
		<div class="state-banner">Loading leaderboard from MongoDB...</div>
	{:else if filtered.length === 0}
		<div class="state-banner">
			{#if editors.length === 0}
				No editor windows found for this time range.
			{:else}
				No editors match your current spam/search filters.
			{/if}
		</div>
	{:else}
		<div class="table-wrap">
			<table>
				<thead>
					<tr>
						<th class="col-rank">Rank</th>
						<th>Editor</th>
						<th class="num" title={errorTooltip}>Est. Edits (CMS)</th>
						{#if showPeakCol}
							<th class="num">Peak ({peakUnit})</th>
						{/if}
						<th class="num" title="Number of merged windows where this editor appeared in Top-K">
							Windows
						</th>
						<th class="num">Avg Rate</th>
						<th>Status</th>
						<th title="On-demand exact count from backup messages collection">Exact (Backup)</th>
					</tr>
				</thead>
				<tbody>
					{#each visibleRows as row, index (row.entry.editor)}
						{@const entry = row.entry}
						{@const check = checks[entry.editor]}
						<tr class:spam-row={row.isSpam && settings.view === 'highlight'}>
							<td class="col-rank mono">{index + 1}</td>
							<td class="col-editor">
								<button
									type="button"
									class="editor-link"
									onclick={() => oninspect(entry.editor)}
									title="Inspect in Editor CMS Inquiry"
								>
									{entry.editor}
								</button>
							</td>
							<td class="num mono strong" title={errorTooltip}>{formatCount(entry.estimate)}</td>
							{#if showPeakCol}
								<td class="num mono">
									<div>{formatCount(entry.peak)}</div>
									<div class="peak-date">
										{meta ? formatWindowStart(entry.peakAt, meta.granularity) : ''}
									</div>
								</td>
							{/if}
							<td class="num mono muted">
								{formatCount(entry.windowsPresent)}
								{#if meta && meta.windowsFound > 0}
									<span class="win-total">/ {formatCount(meta.windowsFound)}</span>
								{/if}
							</td>
							<td class="num mono muted">
								{formatRate(row.rate)}
								<span class="rate-u">{RATE_UNITS[settings.unit].short}</span>
							</td>
							<td>
								<div class="badges">
									{#if row.isSpam}
										<span
											class="badge badge-spam"
											title={row.byBurst && !row.byRate
												? 'Flagged by burst peak threshold'
												: 'Flagged by sustained rate threshold'}
										>
											{row.byBurst && !row.byRate ? 'Spam · Burst' : 'Spam'}
										</span>
									{:else}
										<span class="badge badge-normal">Normal</span>
									{/if}
								</div>
							</td>
							<td class="col-exact">
								{#if check?.state === 'done'}
									{@const exact = check.result}
									<div class="exact-box">
										<span class="mono strong">{formatCount(exact.exactCount)}</span>
										<span class="exact-delta mono">(&Delta; {formatDelta(exact.delta)})</span>
										<VerdictBadge verdict={exact.verdict} />
										<button
											type="button"
											class="recheck-icon"
											onclick={() => verify(entry.editor)}
											title="Re-query exact count (last took {exact.queryMs} ms)"
										>
											↻
										</button>
									</div>
								{:else}
									<div class="exact-action">
										<button
											type="button"
											class="verify-btn"
											onclick={() => verify(entry.editor)}
											disabled={check?.state === 'loading'}
										>
											{check?.state === 'loading' ? 'Checking...' : 'Verify'}
										</button>
										{#if check?.state === 'error'}
											<span class="exact-err" title={check.message}>Failed</span>
										{/if}
									</div>
								{/if}
							</td>
						</tr>
					{/each}
				</tbody>
			</table>
		</div>

		<div class="table-footer">
			<span class="footer-info">
				Showing 1–{visibleRows.length} of {filtered.length} matching editors
			</span>
			<div class="page-sizes">
				<span>Rows:</span>
				{#each [25, 50, 100, 0] as size (size)}
					<button
						type="button"
						class:active={pageSize === size}
						onclick={() => (pageSize = size)}
					>
						{size === 0 ? 'All' : size}
					</button>
				{/each}
			</div>
		</div>
	{/if}
</section>

<style>

	.header-meta {
		display: flex;
		align-items: center;
		gap: 8px;
		flex-wrap: wrap;
	}

	.pill-info {
		font-size: 0.78rem;
		font-weight: 600;
		padding: 4px 10px;
		border-radius: 999px;
		background: var(--surface-soft);
		color: var(--text-mid);
	}

	.clear-verified-btn {
		border: 1px solid var(--border-strong);
		background: #ffffff;
		color: var(--text-soft);
		font-size: 0.76rem;
		font-weight: 600;
		padding: 4px 10px;
		border-radius: 999px;
		cursor: pointer;
	}

	.clear-verified-btn:hover {
		background: var(--surface-alt);
		color: var(--ink);
	}

	.controls-box {
		padding: 14px 20px;
		background: var(--surface-alt);
		border-bottom: 1px solid var(--border);
		display: flex;
		flex-direction: column;
		gap: 12px;
	}

	.control-row {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 16px;
	}

	.slider-block {
		flex: 1 1 320px;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}

	.slider-header {
		display: flex;
		justify-content: space-between;
		align-items: center;
		gap: 10px;
		font-size: 0.84rem;
		color: var(--text-mid);
	}

	.slider-header strong {
		color: var(--danger);
		font-variant-numeric: tabular-nums;
	}

	input[type='range'] {
		width: 100%;
		accent-color: var(--accent);
		cursor: pointer;
	}

	.unit-tabs {
		display: inline-flex;
		background: var(--border);
		padding: 2px;
		border-radius: 6px;
	}

	.unit-tabs button {
		border: none;
		background: transparent;
		font-size: 0.75rem;
		font-weight: 600;
		padding: 3px 8px;
		border-radius: 5px;
		color: var(--text-soft);
		cursor: pointer;
	}

	.unit-tabs button.active {
		background: #ffffff;
		color: var(--ink);
	}

	.mode-block {
		display: flex;
		flex-direction: column;
		gap: 5px;
	}

	.mini-label {
		font-size: 0.72rem;
		font-weight: 700;
		text-transform: uppercase;
		letter-spacing: 0.05em;
		color: var(--muted);
	}

	.segmented {
		display: inline-flex;
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		overflow: hidden;
		background: #ffffff;
	}

	.segmented button {
		border: none;
		border-right: 1px solid var(--border);
		background: transparent;
		padding: 6px 12px;
		font-size: 0.8rem;
		font-weight: 600;
		color: var(--text-soft);
		cursor: pointer;
	}

	.segmented button:last-child {
		border-right: none;
	}

	.segmented button.active {
		background: var(--ink);
		color: #ffffff;
	}

	.secondary-row {
		padding-top: 10px;
		border-top: 1px dashed var(--border);
	}

	.toggles-group {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 16px;
	}

	.checkbox-label {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		font-size: 0.82rem;
		font-weight: 500;
		color: var(--text-mid);
		cursor: pointer;
	}

	.burst-input {
		width: 72px;
		padding: 3px 6px;
		border: 1px solid var(--border-strong);
		border-radius: 6px;
		font-size: 0.8rem;
		font-variant-numeric: tabular-nums;
	}

	.burst-input:disabled {
		opacity: 0.45;
		background: var(--surface-soft);
	}

	.unit-hint {
		color: var(--muted);
		font-size: 0.78rem;
	}

	.search-input {
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		padding: 6px 12px;
		font-size: 0.84rem;
		min-width: 240px;
		background: #ffffff;
		color: var(--ink);
	}

	.table-wrap {
		overflow-x: auto;
	}

	table {
		width: 100%;
		border-collapse: collapse;
		font-size: 0.87rem;
	}

	thead th {
		text-align: left;
		padding: 11px 16px;
		font-size: 0.74rem;
		font-weight: 700;
		text-transform: uppercase;
		letter-spacing: 0.05em;
		color: var(--muted);
		background: var(--surface-alt);
		border-bottom: 1px solid var(--border);
		white-space: nowrap;
	}

	tbody td {
		padding: 11px 16px;
		border-bottom: 1px solid var(--surface-soft);
		color: var(--ink);
		vertical-align: middle;
	}

	tbody tr:hover {
		background: var(--surface-alt);
	}

	tbody tr.spam-row {
		background: #fff1f2;
	}

	tbody tr.spam-row:hover {
		background: #ffe4e6;
	}

	.col-rank {
		width: 64px;
		color: var(--muted);
	}

	.num {
		text-align: right;
		white-space: nowrap;
	}

	.mono {
		font-variant-numeric: tabular-nums;
	}

	.strong {
		font-weight: 700;
	}

	.muted {
		color: var(--text-soft);
	}

	.win-total,
	.rate-u {
		font-size: 0.75rem;
		color: #94a3b8;
	}

	.editor-link {
		border: none;
		background: transparent;
		padding: 0;
		font-size: 0.88rem;
		font-weight: 600;
		color: var(--accent-strong);
		cursor: pointer;
		text-align: left;
	}

	.editor-link:hover {
		text-decoration: underline;
	}

	.peak-date {
		font-size: 0.71rem;
		color: #94a3b8;
	}

	.badges {
		display: inline-flex;
		flex-wrap: wrap;
		gap: 5px;
	}

	.col-exact {
		white-space: nowrap;
	}

	.exact-action,
	.exact-box {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}

	.verify-btn {
		border: 1px solid var(--border-strong);
		background: var(--surface-alt);
		color: var(--ink);
		font-size: 0.76rem;
		font-weight: 600;
		padding: 4px 10px;
		border-radius: 6px;
		cursor: pointer;
	}

	.verify-btn:hover:not(:disabled) {
		background: #eff6ff;
		border-color: #93c5fd;
		color: var(--accent-strong);
	}

	.verify-btn:disabled {
		opacity: 0.6;
		cursor: wait;
	}

	.exact-delta {
		font-size: 0.76rem;
		color: var(--text-soft);
	}

	.recheck-icon {
		border: none;
		background: transparent;
		color: var(--muted);
		font-size: 0.85rem;
		padding: 0 3px;
		cursor: pointer;
	}

	.recheck-icon:hover:not(:disabled) {
		color: var(--ink);
	}

	.exact-err {
		font-size: 0.75rem;
		font-weight: 600;
		color: var(--danger);
	}

	.table-footer {
		padding: 12px 20px;
		background: var(--surface-alt);
		display: flex;
		flex-wrap: wrap;
		justify-content: space-between;
		align-items: center;
		gap: 10px;
		font-size: 0.8rem;
		color: var(--muted);
	}

	.page-sizes {
		display: inline-flex;
		align-items: center;
		gap: 5px;
	}

	.page-sizes button {
		border: 1px solid var(--border-strong);
		background: #ffffff;
		color: var(--text-mid);
		font-size: 0.76rem;
		font-weight: 600;
		padding: 3px 9px;
		border-radius: 6px;
		cursor: pointer;
	}

	.page-sizes button.active {
		background: var(--accent);
		border-color: var(--accent);
		color: #ffffff;
	}
</style>
