import { test } from "node:test";
import assert from "node:assert/strict";
import { parseBlocks, parseInline, plainText } from "../src/lib/format.ts";

// Compact view of an inline tree: ["b", [...]] etc.
const v = (nodes) => nodes.map(n => n.t === "text" ? n.v : "c" in n ? [n.t, ...(n.href ? [n.href] : []), v(n.c)] : [n.t, n.v]);

test("WhatsApp markers", () => {
  assert.deepEqual(v(parseInline("say *hi* _there_ ~no~ `x`")), ["say ", ["b", ["hi"]], " ", ["i", ["there"]], " ", ["s", ["no"]], " ", ["code", "x"]]);
  assert.deepEqual(v(parseInline("*bold _and italic_*")), [["b", ["bold ", ["i", ["and italic"]]]]]);
  assert.deepEqual(v(parseInline("(*wow*)!")), ["(", ["b", ["wow"]], ")!"]);
});

test("Markdown inline markers", () => {
  assert.deepEqual(v(parseInline("**strong** __also__ ~~gone~~")), [["b", ["strong"]], " ", ["b", ["also"]], " ", ["s", ["gone"]]]);
  assert.deepEqual(v(parseInline("see [the docs](https://example.com/a_b) now")), ["see ", ["link", "https://example.com/a_b", ["the docs"]], " now"]);
});

test("leaves ordinary text alone", () => {
  for (const s of ["snake_case_name and file_name", "2 * 3 * 4", "a*b*c", "* not bold*", "price ~5 to ~7", "_ spaced _", "`", "**", "[x](javascript:alert(1))"]) {
    assert.equal(parseInline(s).map(n => n.v ?? "").join(""), s, s);
    assert.ok(parseInline(s).every(n => n.t === "text"), s);
  }
});

test("URLs keep their underscores and stars", () => {
  assert.deepEqual(v(parseInline("go to https://x.test/a_b_c?q=*1*x ok")), ["go to ", ["url", "https://x.test/a_b_c?q=*1*x"], " ok"]);
  assert.deepEqual(v(parseInline("(https://x.test/path).")), ["(", ["url", "https://x.test/path"], ")."]);
});

test("blocks", () => {
  const b = parseBlocks("# Title\nIntro line\nsecond\n\n- one\n- *two*\n\n3. three\n4. four\n> quoted *bit*\n```\ncode *raw*\n```");
  assert.deepEqual(b.map(x => x.t), ["h", "p", "ul", "ol", "quote", "pre"]);
  assert.equal(b[1].c[0].v, "Intro line\nsecond");
  assert.equal(b[2].items.length, 2);
  assert.equal(b[3].start, 3);
  assert.equal(b[5].v, "code *raw*");
  assert.deepEqual(parseBlocks("```inline block```").map(x => [x.t, x.v]), [["pre", "inline block"]]);
});

test("plain text keeps its spacing", () => {
  const s = "line one\n\n\nline two  with  spaces";
  const b = parseBlocks(s);
  assert.equal(b.length, 1);
  assert.equal(b[0].c[0].v, s);
  assert.equal(plainText(s), s);
});

test("plainText strips markers for previews", () => {
  assert.equal(plainText("*Hi* _you_ [site](https://a.test)"), "Hi you site");
  assert.equal(plainText("- a\n- b"), "• a\n• b");
});
