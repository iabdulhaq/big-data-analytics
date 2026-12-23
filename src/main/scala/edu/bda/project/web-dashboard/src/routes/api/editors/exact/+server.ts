import { getExactEditorCount } from '#lib/server/analytics.ts';
import { apiRoute, requireUser } from '#lib/server/api.ts';

export const GET = apiRoute('GET /api/editors/exact', (url) =>
	getExactEditorCount(url.searchParams, requireUser(url))
);
