import { lookupEditor } from '#lib/server/analytics.ts';
import { apiRoute, requireUser } from '#lib/server/api.ts';

export const GET = apiRoute('GET /api/editors/lookup', (url) =>
	lookupEditor(url.searchParams, requireUser(url))
);
