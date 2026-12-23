<script lang="ts">
	import { defaultCalendarValue, REALTIME_RANGES } from '#lib/time-range.ts';
	import type { CalendarPeriod, RealtimeRange, TimeMode, TimeRangeQuery, WindowMeta } from '#lib/types.ts';

	interface Props {
		value: TimeRangeQuery;
		onchange: (next: TimeRangeQuery) => void;
		meta?: WindowMeta | null;
		loading?: boolean;
		onrefresh?: () => void;
		title?: string;
	}

	let { value, onchange, meta = null, loading = false, onrefresh, title = 'Time Range' }: Props = $props();

	const modes: { id: TimeMode; label: string }[] = [
		{ id: 'realtime', label: 'Realtime' },
		{ id: 'calendar', label: 'Calendar' },
		{ id: 'custom', label: 'Custom UTC' }
	];
	const periods: CalendarPeriod[] = ['day', 'month', 'year'];
	const presets = Object.entries(REALTIME_RANGES) as [RealtimeRange, (typeof REALTIME_RANGES)[RealtimeRange]][];

	const thisYear = new Date().getUTCFullYear();
	const yearOptions = Array.from({ length: 8 }, (_, i) => String(thisYear - i));

	function setMode(mode: TimeMode) {
		if (mode !== value.mode) onchange({ ...value, mode });
	}

	function setCalendarPeriod(period: CalendarPeriod) {
		onchange({ ...value, mode: 'calendar', period, value: defaultCalendarValue(period) });
	}

	function setCalendarValue(next: string) {
		if (next) onchange({ ...value, mode: 'calendar', value: next });
	}

	function setCustomBound(field: 'customStart' | 'customEnd', next: string) {
		if (next) onchange({ ...value, mode: 'custom', [field]: next });
	}

	let pollText = $derived(
		meta && meta.isLive && meta.pollIntervalMs > 0
			? `Live · ${Math.round(meta.pollIntervalMs / 1000)}s poll`
			: 'Snapshot (Static)'
	);
</script>

<div class="time-bar">
	<div class="bar-top">
		<div class="left-group">
			<span class="section-label">{title}</span>
			<div class="mode-switch" role="tablist" aria-label="Time selection mode">
				{#each modes as mode (mode.id)}
					<button
						type="button"
						role="tab"
						aria-selected={value.mode === mode.id}
						class:active={value.mode === mode.id}
						onclick={() => setMode(mode.id)}
					>
						{mode.label}
					</button>
				{/each}
			</div>
		</div>

		<div class="right-group">
			{#if meta}
				<span class="tier-badge">
					{meta.granularity === '1m' ? '1-min tier' : '1-day tier'}
				</span>
				<span class="live-badge" class:is-live={meta.isLive}>
					<span class="dot"></span>
					{pollText}
				</span>
			{/if}
			{#if onrefresh}
				<button
					type="button"
					class="refresh-btn"
					onclick={onrefresh}
					disabled={loading}
					title="Refresh now"
				>
					{loading ? 'Loading...' : 'Refresh'}
				</button>
			{/if}
		</div>
	</div>

	<div class="bar-controls">
		{#if value.mode === 'realtime'}
			<div class="preset-group">
				{#each presets as [id, preset] (id)}
					<button
						type="button"
						class="preset-btn"
						class:selected={value.range === id}
						onclick={() => onchange({ ...value, mode: 'realtime', range: id })}
					>
						<span>{preset.short}</span>
						<small>{preset.granularity}</small>
					</button>
				{/each}
			</div>
		{:else if value.mode === 'calendar'}
			<div class="calendar-group">
				<div class="period-pills">
					{#each periods as p (p)}
						<button
							type="button"
							class="pill-btn"
							class:selected={value.period === p}
							onclick={() => setCalendarPeriod(p)}
						>
							{p[0].toUpperCase() + p.slice(1)}
						</button>
					{/each}
				</div>

				{#if value.period === 'day'}
					<input
						type="date"
						class="date-input"
						value={value.value}
						oninput={(e) => setCalendarValue(e.currentTarget.value)}
						aria-label="Select UTC day"
					/>
				{:else if value.period === 'month'}
					<input
						type="month"
						class="date-input"
						value={value.value}
						oninput={(e) => setCalendarValue(e.currentTarget.value)}
						aria-label="Select UTC month"
					/>
				{:else}
					<select
						class="date-input"
						value={value.value}
						onchange={(e) => setCalendarValue(e.currentTarget.value)}
						aria-label="Select UTC year"
					>
						{#each yearOptions as y (y)}
							<option value={y}>{y}</option>
						{/each}
					</select>
				{/if}

				<span class="utc-hint">UTC calendar boundaries</span>
			</div>
		{:else}
			<div class="custom-group">
				<label class="field-inline">
					<span>From (UTC)</span>
					<input
						type="datetime-local"
						class="date-input"
						value={value.customStart}
						onchange={(e) => setCustomBound('customStart', e.currentTarget.value)}
					/>
				</label>
				<label class="field-inline">
					<span>To (UTC)</span>
					<input
						type="datetime-local"
						class="date-input"
						value={value.customEnd}
						onchange={(e) => setCustomBound('customEnd', e.currentTarget.value)}
					/>
				</label>
				<span class="utc-hint">Uses 1m tier &le; 48h, 1d tier &gt; 48h</span>
			</div>
		{/if}
	</div>
</div>

<style>
	.time-bar {
		background: #ffffff;
		border: 1px solid var(--border);
		border-radius: 12px;
		padding: 14px 16px;
		display: flex;
		flex-direction: column;
		gap: 12px;
		box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
	}

	.bar-top {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 12px;
	}

	.left-group,
	.right-group {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 10px;
	}

	.section-label {
		font-size: 0.78rem;
		font-weight: 700;
		text-transform: uppercase;
		letter-spacing: 0.06em;
		color: var(--muted);
	}

	.mode-switch {
		display: inline-flex;
		background: var(--surface-soft);
		padding: 3px;
		border-radius: 8px;
		gap: 2px;
	}

	.mode-switch button {
		border: none;
		background: transparent;
		color: var(--text-soft);
		font-size: 0.82rem;
		font-weight: 600;
		padding: 5px 11px;
		border-radius: 6px;
		cursor: pointer;
		transition: all 0.15s ease;
	}

	.mode-switch button.active {
		background: #ffffff;
		color: var(--ink);
		box-shadow: 0 1px 2px rgba(15, 23, 42, 0.08);
	}

	.tier-badge {
		font-size: 0.75rem;
		font-weight: 600;
		padding: 4px 9px;
		border-radius: 999px;
		background: #eff6ff;
		color: var(--accent-strong);
		border: 1px solid #dbeafe;
	}

	.live-badge {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		font-size: 0.75rem;
		font-weight: 600;
		padding: 4px 10px;
		border-radius: 999px;
		background: var(--surface-soft);
		color: var(--text-soft);
	}

	.live-badge.is-live {
		background: #ecfdf5;
		color: #047857;
		border: 1px solid #a7f3d0;
	}

	.live-badge .dot {
		width: 7px;
		height: 7px;
		border-radius: 50%;
		background: #94a3b8;
	}

	.live-badge.is-live .dot {
		background: #10b981;
		box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.22);
	}

	.refresh-btn {
		border: 1px solid var(--border-strong);
		background: #ffffff;
		color: var(--ink);
		font-size: 0.8rem;
		font-weight: 600;
		padding: 5px 12px;
		border-radius: 8px;
		cursor: pointer;
	}

	.refresh-btn:hover:not(:disabled) {
		background: var(--surface-alt);
		border-color: #94a3b8;
	}

	.refresh-btn:disabled {
		opacity: 0.6;
		cursor: wait;
	}

	.bar-controls {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 10px;
		padding-top: 8px;
		border-top: 1px solid var(--surface-soft);
	}

	.preset-group {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}

	.preset-btn {
		display: inline-flex;
		align-items: baseline;
		gap: 5px;
		border: 1px solid var(--border);
		background: var(--surface-alt);
		color: var(--text-mid);
		font-size: 0.84rem;
		font-weight: 600;
		padding: 6px 12px;
		border-radius: 8px;
		cursor: pointer;
		transition: all 0.15s ease;
	}

	.preset-btn small {
		font-size: 0.68rem;
		font-weight: 500;
		color: var(--muted);
	}

	.preset-btn:hover {
		border-color: #93c5fd;
		background: #eff6ff;
	}

	.preset-btn.selected {
		background: var(--accent);
		border-color: var(--accent);
		color: #ffffff;
	}

	.preset-btn.selected small {
		color: #dbeafe;
	}

	.calendar-group,
	.custom-group {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 10px;
	}

	.period-pills {
		display: inline-flex;
		gap: 4px;
	}

	.pill-btn {
		border: 1px solid var(--border);
		background: var(--surface-alt);
		color: var(--text-mid);
		font-size: 0.82rem;
		font-weight: 600;
		padding: 6px 12px;
		border-radius: 8px;
		cursor: pointer;
	}

	.pill-btn.selected {
		background: var(--ink);
		border-color: var(--ink);
		color: #ffffff;
	}

	.date-input {
		border: 1px solid var(--border-strong);
		border-radius: 8px;
		padding: 6px 10px;
		font-size: 0.84rem;
		color: var(--ink);
		background: #ffffff;
		font-family: inherit;
	}

	.field-inline {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		font-size: 0.8rem;
		font-weight: 600;
		color: var(--text-soft);
	}

	.utc-hint {
		font-size: 0.76rem;
		color: var(--muted);
	}
</style>
