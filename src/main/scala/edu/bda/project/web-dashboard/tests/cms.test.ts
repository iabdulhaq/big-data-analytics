import assert from 'node:assert/strict';
import { test } from 'node:test';
import { bucketsFor, murmur3, Sketch, toBytes } from '../src/lib/server/cms.ts';
import { SAMPLE_CANDIDATES, sampleSketchBytes, SAMPLE_TOTAL } from './sample-window.ts';

/** A sketch in Spark's layout, built from counts the way Spark adds them. */
function buildSketch(counts: [string, number][], depth = 7, width = 400): Uint8Array {
	const seedsEnd = 20 + depth * 8;
	const bytes = new Uint8Array(seedsEnd + depth * width * 8);
	const view = new DataView(bytes.buffer);
	view.setInt32(0, 1);
	view.setInt32(12, depth);
	view.setInt32(16, width);
	let total = 0;
	for (const [name, count] of counts) {
		bucketsFor(name, depth, width).forEach((bucket, row) => {
			const offset = seedsEnd + (row * width + bucket) * 8;
			view.setUint32(offset + 4, view.getUint32(offset + 4) + count);
		});
		total += count;
	}
	view.setUint32(8, total);
	return bytes;
}

test('murmur3 matches standard Murmur3 for whole 4-byte blocks', () => {
	const bytes = (text: string) => new TextEncoder().encode(text);
	assert.equal(murmur3(bytes(''), 0), 0);
	assert.equal(murmur3(bytes(''), 1), 0x514e28b7 | 0);
	assert.equal(murmur3(bytes('test'), 0), 0xba6bd213 | 0);
	assert.equal(murmur3(bytes('aaaa'), 0x9747b28c), 0x5a97808a | 0);
});

test('reads a real window: size, total, and every candidate count exactly', () => {
	const sketch = Sketch.fromBytes(sampleSketchBytes());
	assert.deepEqual([sketch.depth, sketch.width, sketch.total], [7, 400, SAMPLE_TOTAL]);
	assert.equal(SAMPLE_CANDIDATES.length, 100);

	// Includes names with accents, which are the risky ones for the hashing
	assert.ok(SAMPLE_CANDIDATES.some(([name]) => /[^\x00-\x7f]/.test(name)));
	for (const [name, count] of SAMPLE_CANDIDATES) {
		assert.equal(sketch.estimate(name), count, name);
	}
});

test('names that are not in the window get a small estimate', () => {
	const sketch = Sketch.fromBytes(sampleSketchBytes());
	for (const name of ['nobody', 'Alice', 'alicia fagerving (wmse)', 'Ünïcode', '']) {
		assert.ok(sketch.estimate(name) <= sketch.maxError, name);
	}
	// Case matters
	assert.equal(sketch.estimate('trummler12'), 0);
	assert.equal(sketch.estimate('Trummler12'), 90);
});

test('error bound follows Spark: 2/width of the total', () => {
	const sketch = Sketch.fromBytes(sampleSketchBytes());
	assert.equal(sketch.relativeError, 2 / 400);
	assert.equal(sketch.maxError, Math.ceil((2 / 400) * SAMPLE_TOTAL));
	assert.equal(sketch.confidence, 1 - 1 / 128);
});

test('merging adds counts and totals', () => {
	const merged = Sketch.fromBytes(sampleSketchBytes()).merge(sampleSketchBytes());
	assert.equal(merged.total, 2 * SAMPLE_TOTAL);
	for (const [name, count] of SAMPLE_CANDIDATES.slice(0, 20)) {
		assert.equal(merged.estimate(name), 2 * count, name);
	}
});

test('merged windows count what each window counted', () => {
	const merged = Sketch.fromBytes(buildSketch([['ann', 3], ['bob', 1]])).merge(buildSketch([['ann', 4]]));
	assert.equal(merged.estimate('ann'), 7);
	assert.equal(merged.estimate('bob'), 1);
	assert.equal(merged.total, 8);
});

test('sketches of different sizes or seeds are not merged', () => {
	const sketch = Sketch.fromBytes(buildSketch([['ann', 1]], 7, 400));
	assert.throws(() => sketch.merge(buildSketch([['ann', 1]], 7, 200)), /different sizes/);

	const otherSeeds = buildSketch([['ann', 1]], 7, 400);
	otherSeeds[20 + 5] = 9; // a byte in the first seed
	assert.throws(() => sketch.merge(otherSeeds), /different seeds/);
});

test('bytes that are not a sketch are rejected', () => {
	const good = sampleSketchBytes();
	assert.throws(() => Sketch.fromBytes(good.subarray(0, 10)), /too short/);
	assert.throws(() => Sketch.fromBytes(good.subarray(0, good.length - 1)), /expected/);
	const wrongVersion = Uint8Array.from(good);
	wrongVersion[3] = 2;
	assert.throws(() => Sketch.fromBytes(wrongVersion), /version/);
});

test('toBytes unwraps a driver Binary and leaves bytes alone', () => {
	const bytes = new Uint8Array([1, 2, 3]);
	assert.equal(toBytes(bytes), bytes);
	// A Binary may hold more room than data: only the first `position` bytes count
	assert.deepEqual([...toBytes({ buffer: new Uint8Array([1, 2, 3, 0, 0]), position: 3 })], [1, 2, 3]);
});

test('a sketch read from a Buffer slice works (promoteBuffers gives pooled Buffers)', () => {
	const padded = Buffer.concat([Buffer.alloc(13, 7), Buffer.from(sampleSketchBytes())]);
	const slice = padded.subarray(13);
	assert.equal(Sketch.fromBytes(slice).estimate('Trummler12'), 90);
});
