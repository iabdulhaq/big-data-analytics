import { env } from '$env/dynamic/private';
import { MongoClient, type Collection, type Long } from 'mongodb';
import type { Granularity } from '../types.ts';
import type { BinaryLike } from './cms.ts';

/** One document per window, written by the Spark job. */
export interface EditorWindowDoc {
	window_start: Date;
	total_edits: number;
	cms_binary?: BinaryLike;
	/** The top editors of the window. Not all of them. */
	candidates?: { name: string; count: number }[];
}

/** The raw edit events, used to check estimates against exact counts. */
export interface MessageDoc {
	user: string;
	/** Seconds since 1970 */
	timestamp: Long | number;
}

// Kept on globalThis so the connection survives hot reloads in development
const globals = globalThis as { __mongoClient?: Promise<MongoClient> };

function connect(): Promise<MongoClient> {
	globals.__mongoClient ??= new MongoClient(env.MONGODB_URI || 'mongodb://localhost:27017', { maxPoolSize: 10 })
		.connect()
		.catch((error) => {
			globals.__mongoClient = undefined; // try again on the next request
			throw error;
		});
	return globals.__mongoClient;
}

export async function editorWindows(granularity: Granularity): Promise<Collection<EditorWindowDoc>> {
	const client = await connect();
	return client.db(env.MONGODB_DB || 'wiki_stream_monitor_v4').collection(`editors_win_${granularity}`);
}

export async function backupMessages(): Promise<Collection<MessageDoc>> {
	const client = await connect();
	return client
		.db(env.MONGODB_BKUP_DB || 'wiki_stream_bkup_v4')
		.collection(env.MONGODB_BKUP_COLLECTION || 'messages');
}
