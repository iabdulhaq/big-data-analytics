import { getTopEditors } from '#lib/server/analytics.ts';
import { apiRoute } from '#lib/server/api.ts';

const DEFAULT_LIMIT = 500;
const MAX_LIMIT = 1000;

export const GET = apiRoute('GET /api/editors/top', (url) => {
	const requested = Math.floor(Number(url.searchParams.get('limit')));
	const limit = requested > 0 ? Math.min(requested, MAX_LIMIT) : DEFAULT_LIMIT;
	return getTopEditors(url.searchParams, limit);
});
