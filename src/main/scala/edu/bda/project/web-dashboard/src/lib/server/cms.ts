/**
 * Reads Spark's count-min sketch (`cms_binary`), merges sketches and estimates counts.
 *
 * Layout of Spark's CountMinSketchImpl, version 1, all numbers big-endian:
 *   int version (1) | long totalCount | int depth | int width |
 *   depth x long seed | depth x width x long counters (row after row)
 *
 * No dependency on the MongoDB driver, so this file can be tested on its own.
 */

const HEADER_BYTES = 4 + 8 + 4 + 4;
const encoder = new TextEncoder();

// --- Spark's Murmur3_x86_32.hashUnsafeBytes ----------------------------------------
// Not standard Murmur3: bytes after the last full 4-byte block are mixed in one at a
// time, as signed values.

function mixK1(k1: number): number {
	k1 = Math.imul(k1, 0xcc9e2d51);
	k1 = (k1 << 15) | (k1 >>> 17);
	return Math.imul(k1, 0x1b873593);
}

function mixH1(h1: number, k1: number): number {
	h1 ^= k1;
	h1 = (h1 << 13) | (h1 >>> 19);
	return (Math.imul(h1, 5) + 0xe6546b64) | 0;
}

function fmix(h1: number, length: number): number {
	h1 ^= length;
	h1 ^= h1 >>> 16;
	h1 = Math.imul(h1, 0x85ebca6b);
	h1 ^= h1 >>> 13;
	h1 = Math.imul(h1, 0xc2b2ae35);
	h1 ^= h1 >>> 16;
	return h1 | 0;
}

export function murmur3(bytes: Uint8Array, seed: number): number {
	const aligned = bytes.length - (bytes.length % 4);
	let h1 = seed | 0;

	for (let i = 0; i < aligned; i += 4) {
		const block = bytes[i] | (bytes[i + 1] << 8) | (bytes[i + 2] << 16) | (bytes[i + 3] << 24);
		h1 = mixH1(h1, mixK1(block));
	}
	for (let i = aligned; i < bytes.length; i++) {
		h1 = mixH1(h1, mixK1((bytes[i] << 24) >> 24)); // signed byte
	}
	return fmix(h1, bytes.length);
}

/** The counter this name uses in each row, chosen the way Spark chooses it. */
export function bucketsFor(name: string, depth: number, width: number): number[] {
	const bytes = encoder.encode(name);
	const hash1 = murmur3(bytes, 0);
	const hash2 = murmur3(bytes, hash1);
	return Array.from({ length: depth }, (_, row) => Math.abs(((hash1 + Math.imul(row, hash2)) | 0) % width));
}

// --- The sketch -----------------------------------------------------------------------

/** What `cms_binary` can be after the MongoDB driver has read it. */
export type BinaryLike = Uint8Array | { buffer: Uint8Array; position: number };

export function toBytes(value: BinaryLike): Uint8Array {
	// A driver `Binary` is a wrapper: its payload is the first `position` bytes
	return value instanceof Uint8Array ? value : value.buffer.subarray(0, value.position);
}

interface Header {
	view: DataView;
	total: number;
	depth: number;
	width: number;
	seedsOffset: number;
	tableOffset: number;
}

/** A long as a number. Counts stay far below 2^53, so nothing is lost. */
const readLong = (view: DataView, offset: number) => view.getInt32(offset) * 4_294_967_296 + view.getUint32(offset + 4);

function readHeader(bytes: Uint8Array): Header {
	if (bytes.byteLength < HEADER_BYTES) throw new Error('Sketch is too short');
	const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);

	const version = view.getInt32(0);
	if (version !== 1) throw new Error(`Unsupported sketch version ${version}`);

	const depth = view.getInt32(12);
	const width = view.getInt32(16);
	if (depth < 1 || depth > 64 || width < 2 || width > 10_000_000) {
		throw new Error(`Unreasonable sketch size ${depth} x ${width}`);
	}

	const seedsOffset = HEADER_BYTES;
	const tableOffset = seedsOffset + depth * 8;
	if (bytes.byteLength !== tableOffset + depth * width * 8) {
		throw new Error(`Sketch has ${bytes.byteLength} bytes, expected ${tableOffset + depth * width * 8}`);
	}
	return { view, total: readLong(view, 4), depth, width, seedsOffset, tableOffset };
}

export class Sketch {
	readonly depth: number;
	readonly width: number;
	total: number;
	readonly #seeds: Uint8Array;
	readonly #counters: Float64Array;

	private constructor(header: Header, seeds: Uint8Array, counters: Float64Array) {
		this.depth = header.depth;
		this.width = header.width;
		this.total = header.total;
		this.#seeds = seeds;
		this.#counters = counters;
	}

	/** Reads one serialized sketch. */
	static fromBytes(bytes: Uint8Array): Sketch {
		const header = readHeader(bytes);
		const sketch = new Sketch(
			header,
			bytes.slice(header.seedsOffset, header.tableOffset),
			new Float64Array(header.depth * header.width)
		);
		sketch.#addCounters(header);
		return sketch;
	}

	/**
	 * Adds another serialized sketch to this one. This is how windows are combined:
	 * counters add up, so the result is the sketch of all the windows together.
	 * Both must have the same size and seeds, otherwise the counters mean different things.
	 */
	merge(bytes: Uint8Array): this {
		const header = readHeader(bytes);
		if (header.depth !== this.depth || header.width !== this.width) {
			throw new Error(`Cannot merge sketches of different sizes: ${this.depth}x${this.width} and ${header.depth}x${header.width}`);
		}
		const seeds = bytes.subarray(header.seedsOffset, header.tableOffset);
		if (seeds.some((byte, i) => byte !== this.#seeds[i])) {
			throw new Error('Cannot merge sketches made with different seeds');
		}
		this.total += header.total;
		this.#addCounters(header);
		return this;
	}

	#addCounters({ view, tableOffset }: Header): void {
		for (let i = 0; i < this.#counters.length; i++) {
			this.#counters[i] += readLong(view, tableOffset + i * 8);
		}
	}

	/**
	 * The smallest of the name's counters. Never below the real count; other names
	 * that share a counter can push it up. Case-sensitive.
	 */
	estimate(name: string): number {
		let smallest = Infinity;
		bucketsFor(name, this.depth, this.width).forEach((bucket, row) => {
			smallest = Math.min(smallest, this.#counters[row * this.width + bucket]);
		});
		return smallest;
	}

	/** Spark's error bound: estimates are too high by at most this share of `total`. */
	get relativeError(): number {
		return 2 / this.width;
	}

	get confidence(): number {
		return 1 - 1 / 2 ** this.depth;
	}

	get maxError(): number {
		return Math.ceil(this.relativeError * this.total);
	}
}
