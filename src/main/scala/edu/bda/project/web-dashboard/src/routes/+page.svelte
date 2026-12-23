<script lang="ts">
	import EditorLookupPanel from '#lib/components/EditorLookupPanel.svelte';
	import KpiStrip from '#lib/components/KpiStrip.svelte';
	import TimeRangeBar from '#lib/components/TimeRangeBar.svelte';
	import TopEditorsTable from '#lib/components/TopEditorsTable.svelte';
	import { fetchJson, isAbort } from '#lib/fetch-json.ts';
	import { checkSpam, createSpamSettings } from '#lib/rates.ts';
	import { buildTimeRangeParams, createDefaultTimeRange } from '#lib/time-range.ts';
	import type { TopEditorsResponse } from '#lib/types.ts';

	let activeTab = $state<'leaderboard' | 'inquiry'>('leaderboard');
	let lookupPanel: ReturnType<typeof EditorLookupPanel>;

	// The leaderboard's time range, and the same range as URL parameters
	let range = $state(createDefaultTimeRange('1h'));
	let rangeQuery = $derived(buildTimeRangeParams(range).toString());

	let top = $state<TopEditorsResponse | null>(null);
	let loading = $state(false);
	let error = $state<string | null>(null);

	// The spam controls live in the table. The page and the lookup panel read them too.
	let spam = $state(createSpamSettings());

	let editors = $derived(top?.editors ?? []);
	let spamCount = $derived(editors.filter((editor) => checkSpam(editor, spam).isSpam).length);

	let controller: AbortController | undefined;

	/** `quiet` is for background refreshes: no loading state. */
	async function load(query: string, quiet = false) {
		controller?.abort(); // only the newest request counts
		const current = (controller = new AbortController());
		if (!quiet) loading = true;
		error = null;

		try {
			top = await fetchJson<TopEditorsResponse>(`/api/editors/top?${query}`, current.signal);
		} catch (cause) {
			if (isAbort(cause)) return;
			error = cause instanceof Error ? cause.message : 'Failed to load top editors.';
		} finally {
			if (controller === current) loading = false;
		}
	}

	// Load again whenever the range changes
	$effect(() => {
		void load(rangeQuery);
		return () => controller?.abort();
	});

	// Keep a live range fresh, but not while the other tab is open or the browser tab is hidden
	let pollMs = $derived(activeTab === 'leaderboard' && top?.meta.isLive ? top.meta.pollIntervalMs : 0);

	$effect(() => {
		if (!pollMs) return;
		const timer = setInterval(() => {
			if (!document.hidden) void load(rangeQuery, true);
		}, pollMs);
		return () => clearInterval(timer);
	});

	function inspect(editor: string) {
		lookupPanel.inspect(editor, { ...range });
		activeTab = 'inquiry';
	}
</script>

<svelte:head>
	<title>Wikimedia Stream Analytics · Editors</title>
</svelte:head>

<div class="app-shell">
	<header class="topbar">
		<div class="brand">
			<h1>Wikimedia Stream Analytics</h1>
			<span class="entity-pill">Editors</span>
		</div>
	</header>

	<!-- svelte-ignore a11y_no_noninteractive_element_to_interactive_role -->
	<nav class="main-tabs" role="tablist" aria-label="Dashboard sections">
		<button
			type="button"
			role="tab"
			aria-selected={activeTab === 'leaderboard'}
			class:active={activeTab === 'leaderboard'}
			onclick={() => (activeTab = 'leaderboard')}
		>
			<span>Top Editors Leaderboard</span>
			{#if top}
				<span class="tab-count">{editors.length}</span>
			{/if}
		</button>
		<button
			type="button"
			role="tab"
			aria-selected={activeTab === 'inquiry'}
			class:active={activeTab === 'inquiry'}
			onclick={() => (activeTab = 'inquiry')}
		>
			<span>Editor CMS Inquiry (Any User)</span>
		</button>
	</nav>

	<main class="workspace">
		<section
			class="section-row"
			class:hidden-section={activeTab !== 'leaderboard'}
			aria-label="Top Editors Leaderboard section"
		>
			<TimeRangeBar
				title="Leaderboard Time Range"
				value={range}
				meta={top?.meta ?? null}
				{loading}
				onchange={(next) => (range = next)}
				onrefresh={() => load(rangeQuery)}
			/>

			<KpiStrip meta={top?.meta ?? null} totalCandidates={editors.length} {spamCount} />

			<TopEditorsTable
				{editors}
				meta={top?.meta ?? null}
				{rangeQuery}
				{loading}
				{error}
				bind:settings={spam}
				oninspect={inspect}
			/>
		</section>

		<section
			id="editor-inquiry-section"
			class="section-row"
			class:hidden-section={activeTab !== 'inquiry'}
			aria-label="Editor CMS Inquiry section"
		>
			<EditorLookupPanel bind:this={lookupPanel} settings={spam} />
		</section>
	</main>
</div>

<style>
	.app-shell {
		max-width: 1280px;
		margin: 0 auto;
		padding: 20px 20px 48px;
		display: flex;
		flex-direction: column;
		gap: 18px;
	}

	.topbar {
		display: flex;
		flex-wrap: wrap;
		justify-content: space-between;
		align-items: center;
		gap: 12px;
	}

	.brand {
		display: flex;
		align-items: center;
		gap: 10px;
	}

	h1 {
		margin: 0;
		font-size: 1.35rem;
		font-weight: 800;
		letter-spacing: -0.02em;
		color: var(--ink);
	}

	.entity-pill {
		font-size: 0.74rem;
		font-weight: 700;
		text-transform: uppercase;
		letter-spacing: 0.05em;
		padding: 4px 10px;
		border-radius: 999px;
		background: var(--ink);
		color: #ffffff;
	}

	.main-tabs {
		display: flex;
		gap: 6px;
		border-bottom: 2px solid var(--border);
	}

	.main-tabs button {
		display: inline-flex;
		align-items: center;
		gap: 8px;
		border: none;
		background: transparent;
		padding: 10px 16px;
		margin-bottom: -2px;
		font-size: 0.92rem;
		font-weight: 700;
		color: var(--muted);
		border-bottom: 2px solid transparent;
		cursor: pointer;
		transition: all 0.15s ease;
	}

	.main-tabs button:hover {
		color: var(--ink);
	}

	.main-tabs button.active {
		color: var(--accent);
		border-bottom-color: var(--accent);
	}

	.tab-count {
		font-size: 0.74rem;
		font-weight: 700;
		padding: 2px 7px;
		border-radius: 999px;
		background: var(--border);
		color: var(--text-mid);
		font-variant-numeric: tabular-nums;
	}

	.main-tabs button.active .tab-count {
		background: #dbeafe;
		color: var(--accent-strong);
	}

	.workspace {
		display: flex;
		flex-direction: column;
		gap: 20px;
	}

	.section-row {
		display: flex;
		flex-direction: column;
		gap: 14px;
	}

	.hidden-section {
		display: none;
	}

</style>
