import { json, type RequestHandler } from '@sveltejs/kit';
import { InputError } from './errors.ts';

/** Wikipedia user names have at most 255 bytes */
const MAX_NAME_LENGTH = 255;

/**
 * Wraps an API route: the result becomes JSON, a bad request becomes a 400 with its
 * message, and anything else becomes a 500 whose details stay in the server log.
 */
export function apiRoute(label: string, run: (url: URL) => Promise<unknown>): RequestHandler {
	return async ({ url }) => {
		try {
			return json(await run(url));
		} catch (error) {
			if (error instanceof InputError) return json({ error: error.message }, { status: 400 });
			console.error(`[${label}]`, error);
			return json({ error: 'Something went wrong on the server.' }, { status: 500 });
		}
	};
}

/** The `user` parameter: an editor name, which must match exactly. */
export function requireUser(url: URL): string {
	const user = url.searchParams.get('user')?.trim();
	if (!user) throw new InputError('Missing required "user" query parameter.');
	if (user.length > MAX_NAME_LENGTH) throw new InputError(`Invalid user: longer than ${MAX_NAME_LENGTH} characters.`);
	return user;
}
