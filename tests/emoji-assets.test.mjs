import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { QUICK_REACTIONS, MORE_REACTIONS } from '../src/lib/reactions.ts';

const read = path => readFileSync(new URL(path, import.meta.url));
const catalog = JSON.parse(read('../src/lib/emoji/catalog.json'));
const atlas = JSON.parse(read('../src/lib/emoji/atlas.json'));

test('all catalog items have unique graphemes and local art in both packs', () => {
  const entries = catalog.flatMap(section => section.items);
  assert.equal(entries.length, 239);
  assert.equal(new Set(entries.map(item => item.emoji)).size, entries.length);
  const segmenter = new Intl.Segmenter(undefined, { granularity: 'grapheme' });
  const slots = new Set();
  for (const { emoji, name } of entries) {
    assert.equal([...segmenter.segment(emoji)].length, 1);
    assert.ok(name);
    const slot = atlas.emojis[emoji];
    assert.ok(slot.twemoji && slot.noto);
    assert.ok(slot.row >= 0 && slot.row < atlas.rows);
    assert.ok(slot.col >= 0 && slot.col < atlas.columns);
    const key = [slot.sheet, slot.row, slot.col].join(':');
    assert.ok(!slots.has(key));
    slots.add(key);
  }
  for (const emoji of [...QUICK_REACTIONS, ...MORE_REACTIONS]) assert.ok(atlas.emojis[emoji], emoji);
  for (let sheet = 0; sheet < Math.ceil(entries.length / (atlas.rows * atlas.columns)); sheet++) {
    for (const pack of ['twemoji', 'noto']) {
      const bytes = read(`../src/assets/emoji/${pack}-${sheet}.webp`);
      assert.equal(bytes.toString('ascii', 0, 4), 'RIFF');
      assert.equal(bytes.toString('ascii', 8, 12), 'WEBP');
      assert.ok(bytes.length < 100_000, 'sprite sheet should remain compact');
    }
  }
});
