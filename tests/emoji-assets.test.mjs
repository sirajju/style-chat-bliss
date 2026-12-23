import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { QUICK_REACTIONS, MORE_REACTIONS } from '../src/lib/reactions.ts';

const read = path => readFileSync(new URL(path, import.meta.url));
const catalog = JSON.parse(read('../src/lib/emoji/catalog.json'));
const atlas = JSON.parse(read('../src/lib/emoji/atlas.json'));
const modern = JSON.parse(read('../src/lib/emoji/modern-atlas.json'));

test('Unicode Emoji 17 catalogue has 3,944 unique sequences and self-hosted artwork for every entry', () => {
  const entries = catalog.flatMap(section => section.items);
  assert.equal(entries.length, 3944);
  assert.equal(new Set(entries.map(item => item.emoji)).size, entries.length);
  assert.equal(modern.unicode, '17.0');
  assert.deepEqual(modern.unsupported, []);
  const segmenter = new Intl.Segmenter(undefined, { granularity: 'grapheme' });
  const oldSlots = new Set(), modernSlots = new Set(), sheets = new Set();
  for (const { emoji, name } of entries) {
    assert.equal([...segmenter.segment(emoji)].length, 1, emoji);
    assert.ok(name);
    const original = atlas.emojis[emoji];
    if (original) {
      assert.ok(original.twemoji && original.noto);
      assert.ok(original.row >= 0 && original.row < atlas.rows);
      assert.ok(original.col >= 0 && original.col < atlas.columns);
      const key = [original.sheet, original.row, original.col].join(':');
      assert.ok(!oldSlots.has(key));oldSlots.add(key);
    } else {
      const fallback = modern.emojis[emoji];
      assert.ok(fallback, emoji);
      const [sheet,row,col] = fallback;
      assert.ok(row >= 0 && row < modern.rows && col >= 0 && col < modern.columns);
      assert.ok(!modernSlots.has(fallback.join(':')));modernSlots.add(fallback.join(':'));sheets.add(sheet);
    }
  }
  assert.equal(oldSlots.size,239);
  assert.equal(modernSlots.size,3705);
  for (const emoji of [...QUICK_REACTIONS, ...MORE_REACTIONS]) assert.ok(atlas.emojis[emoji], emoji);
  for (const emoji of ["🫢","🫨","🫩","🫪","👍🏼","👩🏾‍🚀","🇮🇳","1️⃣","🏳️‍🌈"]) assert.ok(atlas.emojis[emoji] || modern.emojis[emoji], emoji);
  const webp=(file,max)=>{
    const bytes=read(file);assert.equal(bytes.toString('ascii',0,4),'RIFF');assert.equal(bytes.toString('ascii',8,12),'WEBP');
    assert.ok(bytes.length<max);
  };
  for(let sheet=0;sheet<Math.ceil(oldSlots.size/(atlas.rows*atlas.columns));sheet++)
    for(const pack of ['twemoji','noto']) webp(`../src/assets/emoji/${pack}-${sheet}.webp`,100_000);
  for(const sheet of sheets)webp(`../src/assets/emoji/modern-${sheet}.webp`,400_000);
  for(const [alias,canonical] of Object.entries(modern.aliases)) {
    assert.notEqual(alias,canonical);assert.ok(atlas.emojis[canonical]||modern.emojis[canonical]);
  }
});

test("the actual renderer resolves every standard sequence for both downloadable packs, preserving Unicode and text presentation", async t => {
  const {createServer}=await import("vite");
  const {fileURLToPath}=await import("node:url");
  const server=await createServer({root:fileURLToPath(new URL("..",import.meta.url)),mode:"test",
    server:{middlewareMode:true,hmr:false,watch:null},appType:"custom"});
  t.after(()=>server.close());
  const {emojiSprite,splitPackedText,isShortEmojiMessage}=await server.ssrLoadModule("/src/lib/emoji/packs.ts");
  for(const {emoji} of catalog.flatMap(g=>g.items)) {
    for(const pack of ["twemoji","noto"])assert.ok(emojiSprite(emoji,pack),`${pack}: ${emoji}`);
  }
  for(const pack of ["twemoji","noto"]) {
    const text="Text 🫢 🫪 👍🏼 👩🏾‍🚀 🇮🇳 1️⃣ ☀︎ 123";
    const parts=splitPackedText(text,pack,true);
    assert.equal(parts.map(p=>p.text).join(""),text);
    assert.equal(parts.filter(p=>p.packed).length,6);
    assert.ok(isShortEmojiMessage("🫢 🫪"));
    assert.equal(emojiSprite("🫢","system"),undefined);
  }
});
