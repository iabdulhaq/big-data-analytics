/** GET a JSON API route. Throws an Error with the server's message if it fails. */
export async function fetchJson<T>(url: string, signal?: AbortSignal): Promise<T> {
	const response = await fetch(url, { signal });
	const body = await response.json().catch(() => null);
	if (!response.ok) throw new Error(body?.error ?? `Request failed (${response.status})`);
	return body as T;
}

/** True for the error that fetch throws when its request was cancelled. */
export const isAbort = (error: unknown) => error instanceof DOMException && error.name === 'AbortError';
