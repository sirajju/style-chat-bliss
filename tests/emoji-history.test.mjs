import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {validPickerEmoji,normalizeEmojiHistory,recordEmoji,toggleFavouriteEmoji,clearRecentEmoji,parseEmojiHistory,
  readEmojiHistory,writeEmojiHistory,emojiHistoryKey,searchEmoji,emojiItem,MAX_RECENT_EMOJI,MAX_FAVOURITE_EMOJI} from "../src/lib/emoji-history.ts";
const catalog=JSON.parse(readFileSync(new URL("../src/lib/emoji/catalog.json",import.meta.url),"utf8"));
const all=catalog.flatMap(s=>s.items.map(e=>e.emoji));
const empty=()=>({recent:[],favourites:[]});

test("catalog and exact native emoji graphemes are accepted without storing text, multiple emoji or sticker ids",()=>{
  for(const e of [...all,"👍🏼","👨‍👩‍👧‍👦","🏳️‍🌈","🇮🇳","1️⃣","🫠","©️"])assert.ok(validPickerEmoji(e),e);
  for(const e of [undefined,null,"","a😀","😀😀","  ❤️","1","🇮","🏽","\u200D","☀︎","sticker:ab","https://example.invalid","😀"+"\uFE0F".repeat(100)])
    assert.equal(validPickerEmoji(e),false,String(e));
});
test("recents are most-recent-first, deduplicated, bounded and preserve exact Unicode sequences",()=>{
  let history=empty();
  for(const e of all)history=recordEmoji(history,e);
  assert.deepEqual(history.recent,[...all].reverse().slice(0,MAX_RECENT_EMOJI));
  const existing=history.recent.at(-1);
  history=recordEmoji(history,existing);
  assert.equal(history.recent[0],existing);
  assert.equal(new Set(history.recent).size,MAX_RECENT_EMOJI);
  assert.equal(recordEmoji(history,existing),history);
  assert.equal(recordEmoji(history,"not an emoji"),history);
  history=recordEmoji(history,"👍🏼");assert.equal(history.recent[0],"👍🏼");
  assert.deepEqual(history.favourites,[]);
});
test("favourites toggle independently from usage; clearing recents does not change saved favourites",()=>{
  let history=recordEmoji(empty(),"😀");
  history=toggleFavouriteEmoji(history,"🔥");
  history=toggleFavouriteEmoji(history,"🇮🇳");
  assert.deepEqual(history.favourites,["🇮🇳","🔥"]);
  assert.deepEqual(history.recent,["😀"]);
  history=toggleFavouriteEmoji(history,"🔥");
  assert.deepEqual(history.favourites,["🇮🇳"]);
  history=clearRecentEmoji(history);
  assert.deepEqual(history,{recent:[],favourites:["🇮🇳"]});
  assert.equal(clearRecentEmoji(history),history);
  // A full favourite collection can remove an item but cannot add beyond its cap.
  const full={recent:[],favourites:Array(MAX_FAVOURITE_EMOJI).fill("😀")};
  assert.equal(toggleFavouriteEmoji(full,"🔥"),full);
  assert.deepEqual(toggleFavouriteEmoji(full,"😀").favourites,[]);
});
test("storage normalization removes duplicates, invalid values, wrong types, and excess records",()=>{
  const normalized=normalizeEmojiHistory({recent:["😀","😀","bad",...all],favourites:["🇮🇳",9,"🇮🇳","❤️",null]});
  assert.equal(normalized.recent.length,MAX_RECENT_EMOJI);
  assert.equal(new Set(normalized.recent).size,MAX_RECENT_EMOJI);
  assert.deepEqual(normalized.favourites,["🇮🇳","❤️"]);
  assert.deepEqual(parseEmojiHistory("bad json"),empty());
  assert.deepEqual(parseEmojiHistory(JSON.stringify({recent:"😀",favourites:{emoji:"🔥"}})),empty());
  assert.deepEqual(parseEmojiHistory("x".repeat(60001)),empty());
});
test("storage is separated by account and preview, with inaccessible storage falling back safely",()=>{
  const data=new Map(), storage={getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v)};
  const first=recordEmoji(toggleFavouriteEmoji(empty(),"❤️"),"👍🏼");
  assert.ok(writeEmojiHistory("alice",first,storage));
  writeEmojiHistory("bob",recordEmoji(empty(),"😂"),storage);
  writeEmojiHistory(null,recordEmoji(empty(),"🔥"),storage);
  assert.deepEqual(readEmojiHistory("alice",storage),first);
  assert.deepEqual(readEmojiHistory("bob",storage),{recent:["😂"],favourites:[]});
  assert.deepEqual(readEmojiHistory("new",storage),empty());
  assert.deepEqual(readEmojiHistory(null,storage),{recent:["🔥"],favourites:[]});
  assert.notEqual(emojiHistoryKey("preview"),emojiHistoryKey(null));
  assert.equal(writeEmojiHistory("alice",first,{setItem(){throw Error("quota");}}),false);
  assert.deepEqual(readEmojiHistory("alice",{getItem(){throw Error("blocked");}}),empty());
});
test("search matches names case-insensitively, reordered words, category or exact Unicode with no duplicate suggestions",()=>{
  const results=q=>searchEmoji(q,empty()).flatMap(g=>g.items);
  assert.equal(results("").length,all.length);
  assert.ok(results("  GRINNING ").some(e=>e.emoji==="😀"));
  assert.deepEqual(results("heart red").map(e=>e.emoji),["❤️"]);
  assert.ok(results("animals").some(e=>e.emoji==="🐶"));
  assert.equal(results("nonsensicalzz").length,0);
  assert.deepEqual(results("👍🏼"),[{emoji:"👍🏼",name:"thumbs up: medium-light skin tone"}]);
  assert.deepEqual(results("🇮🇳"),[{emoji:"🇮🇳",name:"India",aliases:"flag: India"}]);
  assert.ok(results("❤").some(e=>e.emoji==="❤️"));
  assert.deepEqual(emojiItem("😀"),{emoji:"😀",name:"grinning",aliases:"grinning face"});
  const history={recent:["👍🏼"],favourites:["👍🏼","👨‍👩‍👧‍👦"]};
  assert.deepEqual(searchEmoji("👍🏼",history).flatMap(g=>g.items),[{emoji:"👍🏼",name:"thumbs up: medium-light skin tone"}]);
  assert.deepEqual(searchEmoji("native emoji",history).flatMap(g=>g.items),[]);
  assert.ok(results("hand over mouth").some(e=>e.emoji==="🫢"));
  assert.ok(results("medium-dark skin tone astronaut").some(e=>e.emoji==="👩🏾‍🚀"));
});

test("actual React provider renders only the selected account's persisted history",async t=>{
  const [{createServer},{default:React},{renderToStaticMarkup},{fileURLToPath}]=await Promise.all([
    import("vite"),import("react"),import("react-dom/server"),import("node:url")
  ]);
  const server=await createServer({root:fileURLToPath(new URL("..",import.meta.url)),mode:"test",
    server:{middlewareMode:true,hmr:false,watch:null},appType:"custom"});
  t.after(()=>server.close());
  const original=Object.getOwnPropertyDescriptor(globalThis,"localStorage");
  const entries=new Map();
  const storage={getItem:key=>entries.get(key)??null,setItem:(key,value)=>entries.set(key,value)};
  Object.defineProperty(globalThis,"localStorage",{configurable:true,value:storage});
  t.after(()=>{if(original)Object.defineProperty(globalThis,"localStorage",original);else delete globalThis.localStorage;});
  writeEmojiHistory("alpha",{recent:["👍🏼"],favourites:["❤️"]},storage);
  writeEmojiHistory("beta",{recent:["😂"],favourites:["🔥"]},storage);
  writeEmojiHistory(null,{recent:["😮"],favourites:[]},storage);
  const {EmojiHistoryProvider}=await server.ssrLoadModule("/src/contexts/EmojiHistoryContext.tsx");
  const {useEmojiHistory}=await server.ssrLoadModule("/src/contexts/emoji-history-state.ts");
  const Probe=()=>React.createElement("span",null,useEmojiHistory().history.recent.join(" ")+":"+useEmojiHistory().history.favourites.join(" "));
  const render=account=>renderToStaticMarkup(React.createElement(EmojiHistoryProvider,{account},React.createElement(Probe)));
  assert.equal(render("alpha"),"<span>👍🏼:❤️</span>");
  assert.equal(render("beta"),"<span>😂:🔥</span>");
  assert.equal(render(null),"<span>😮:</span>");
  assert.equal(render("new-account"),"<span>:</span>");
});

import {colonQuery,emojiSuggestions} from "../src/lib/emoji-history.ts";
test(":word before the caret opens emoji suggestions like WhatsApp",()=>{
  assert.deepEqual(colonQuery("hi :smi",7),{start:3,term:"smi"});
  assert.deepEqual(colonQuery(":he",3),{start:0,term:"he"});
  // Right after another emoji too, so several can be typed in one message.
  for (const before of ["😅","❤️","👍🏽","🇮🇳","1️⃣","👨‍👩‍👧"]) assert.deepEqual(colonQuery(before+":laugh",before.length+6),{start:before.length,term:"laugh"});
  assert.equal(colonQuery("time:ok",7),null);
  assert.equal(colonQuery("hi :s",5),null);
  assert.equal(colonQuery("12:30",5),null);
  assert.equal(colonQuery("see http://x",12),null);
  assert.equal(colonQuery("hi :smile there",15),null);
  const smile=emojiSuggestions("smil");
  assert.ok(smile.length>0&&smile.length<=8);
  assert.ok(smile.some(e=>e.emoji==="😄"));
  assert.ok(emojiSuggestions("heart").some(e=>e.emoji==="❤️"));
  assert.deepEqual(emojiSuggestions("x"),[]);
});
