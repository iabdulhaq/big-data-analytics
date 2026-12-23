/** Edit rates and the spam rules, used by the table, the page and the lookup panel. */

export type RateUnit = 'min' | 'hour' | 'day';
export type SpamViewMode = 'highlight' | 'hide' | 'only';

export const RATE_UNITS: Record<
	RateUnit,
	{
		/** Used after a number: "12 /hr" */
		short: string;
		/** Used for the slider: "edits / hr" */
		label: string;
		minutes: number;
		slider: { min: number; max: number; step: number };
		/** The threshold chosen when the unit is switched to this one */
		defaultThreshold: number;
	}
> = {
	min: { short: '/min', label: 'edits / min', minutes: 1, slider: { min: 0.2, max: 30, step: 0.2 }, defaultThreshold: 2 },
	hour: { short: '/hr', label: 'edits / hr', minutes: 60, slider: { min: 5, max: 600, step: 5 }, defaultThreshold: 60 },
	day: { short: '/day', label: 'edits / day', minutes: 1440, slider: { min: 50, max: 10_000, step: 50 }, defaultThreshold: 1000 }
};

/** Turns edits per minute into edits per minute, hour or day. */
export function ratePer(perMinute: number, unit: RateUnit): number {
	return perMinute * RATE_UNITS[unit].minutes;
}

/** The spam controls. One object, shared by the page, the table and the lookup panel. */
export interface SpamSettings {
	unit: RateUnit;
	/** Flag editors whose average rate is at least this, in `unit` */
	threshold: number;
	view: SpamViewMode;
	/** Also flag editors whose busiest window has at least `burstThreshold` edits */
	burstEnabled: boolean;
	burstThreshold: number;
}

export function createSpamSettings(): SpamSettings {
	return { unit: 'hour', threshold: RATE_UNITS.hour.defaultThreshold, view: 'highlight', burstEnabled: false, burstThreshold: 500 };
}

export interface SpamFlags {
	rate: number;
	byRate: boolean;
	byBurst: boolean;
	isSpam: boolean;
}

export function checkSpam(editor: { perMinute: number; peak: number }, settings: SpamSettings): SpamFlags {
	const rate = ratePer(editor.perMinute, settings.unit);
	const byRate = rate >= settings.threshold;
	const byBurst = settings.burstEnabled && editor.peak >= settings.burstThreshold;
	return { rate, byRate, byBurst, isSpam: byRate || byBurst };
}
