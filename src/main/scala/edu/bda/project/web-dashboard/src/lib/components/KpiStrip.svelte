<script lang="ts">
	import { formatCount } from '#lib/format.ts';
	import type { WindowMeta } from '#lib/types.ts';

	interface Props {
		meta: WindowMeta | null;
		totalCandidates: number;
		spamCount: number;
	}

	let { meta, totalCandidates, spamCount }: Props = $props();

	let sketch = $derived(meta?.sketch ?? null);

	let confidencePct = $derived(sketch ? `${(sketch.confidence * 100).toFixed(1)}%` : '—');

	let errorPct = $derived.by(() => {
		if (!sketch) return null;
		const pct = sketch.relativeError * 100;
		return pct < 0.1 ? `${pct.toFixed(2)}%` : `${pct.toFixed(1)}%`;
	});

	let coveredLabel = $derived.by(() => {
		if (!meta) return '—';
		const minutes = meta.minutesCovered;
		if (minutes < 120) return `${minutes} min active`;
		const hours = minutes / 60;
		return hours < 48 ? `${hours.toFixed(1)} hrs active` : `${(hours / 24).toFixed(1)} days active`;
	});

	let flaggedShare = $derived(
		totalCandidates > 0 ? `${((spamCount / totalCandidates) * 100).toFixed(1)}% of tracked` : 'No tracked editors'
	);
</script>

<div class="kpi-grid">
	<div class="kpi-card">
		<span class="kpi-label">Total Edits</span>
		<strong class="kpi-value">
			{meta ? formatCount(meta.totalEdits) : '—'}
		</strong>
		<span class="kpi-sub">
			{meta ? `${meta.label} · ${coveredLabel}` : 'Waiting for data'}
		</span>
	</div>

	<div class="kpi-card">
		<span class="kpi-label">Windows Merged</span>
		<strong class="kpi-value">
			{meta ? formatCount(meta.windowsFound) : '—'}
		</strong>
		<span class="kpi-sub">
			{#if meta}
				{meta.granularity === '1m' ? '1-minute buckets' : '1-day buckets'} · {totalCandidates} tracked
			{:else}
				—
			{/if}
		</span>
	</div>

	<div class="kpi-card">
		<span class="kpi-label">CMS Max Error Bound</span>
		<strong class="kpi-value">
			{#if sketch}
				±{formatCount(sketch.maxError)}
				<span class="eps-tag">{errorPct} ε</span>
			{:else}
				—
			{/if}
		</strong>
		<span class="kpi-sub">
			{#if sketch}
				{sketch.depth}×{formatCount(sketch.width)} sketch · {confidencePct} conf.
			{:else}
				No sketch loaded
			{/if}
		</span>
	</div>

	<div class="kpi-card">
		<span class="kpi-label">Flagged in Leaderboard</span>
		<strong class="kpi-value accent-rose">
			{formatCount(spamCount)} <span class="muted-slash">/ {formatCount(totalCandidates)}</span>
		</strong>
		<span class="kpi-sub">
			{formatCount(spamCount)} flagged · {flaggedShare}
		</span>
	</div>
</div>

<style>
	.kpi-grid {
		display: grid;
		grid-template-columns: repeat(4, minmax(0, 1fr));
		gap: 12px;
	}

	@media (max-width: 960px) {
		.kpi-grid {
			grid-template-columns: repeat(2, minmax(0, 1fr));
		}
	}

	@media (max-width: 560px) {
		.kpi-grid {
			grid-template-columns: 1fr;
		}
	}

	.kpi-card {
		background: #ffffff;
		border: 1px solid var(--border);
		border-radius: 12px;
		padding: 14px 16px;
		display: flex;
		flex-direction: column;
		gap: 4px;
		box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
	}

	.kpi-label {
		font-size: 0.74rem;
		font-weight: 700;
		text-transform: uppercase;
		letter-spacing: 0.05em;
		color: var(--muted);
	}

	.kpi-value {
		font-size: 1.45rem;
		font-weight: 700;
		color: var(--ink);
		font-variant-numeric: tabular-nums;
		line-height: 1.2;
		display: flex;
		align-items: baseline;
		gap: 6px;
		flex-wrap: wrap;
	}

	.kpi-value.accent-rose {
		color: var(--danger);
	}

	.eps-tag {
		font-size: 0.74rem;
		font-weight: 600;
		padding: 2px 7px;
		border-radius: 999px;
		background: #eff6ff;
		color: var(--accent-strong);
		border: 1px solid #dbeafe;
	}

	.muted-slash {
		font-size: 0.95rem;
		font-weight: 500;
		color: #94a3b8;
	}

	.kpi-sub {
		font-size: 0.78rem;
		color: var(--muted);
	}
</style>
