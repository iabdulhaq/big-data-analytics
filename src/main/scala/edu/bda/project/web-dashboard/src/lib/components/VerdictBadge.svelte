<script lang="ts">
	import type { Verdict } from '#lib/types.ts';

	let { verdict }: { verdict: Verdict } = $props();
</script>

{#if verdict === 'within-bound'}
	<span class="badge badge-normal">Within ±εN</span>
{:else if verdict === 'live-lag'}
	<span
		class="badge badge-warn"
		title="The backup collection ingested newer edits before the live Spark window was written"
	>
		Live lag
	</span>
{:else}
	<span class="badge badge-spam">Outside ±εN</span>
{/if}
