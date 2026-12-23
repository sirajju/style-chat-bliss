import assert from "node:assert/strict";
import { test } from "node:test";
import { readFileSync } from "node:fs";
import { runInNewContext } from "node:vm";
import { beginLoad, failLoad, initialLoad, needsPreparation, readyLoad, withPreparationDeadline } from "../src/lib/chat-load-state.ts";

const script = readFileSync(new URL("../public/bliss-startup.js", import.meta.url), "utf8");

function startupMode(values, systemDark, storageBlocked = false) {
  const classes = new Set();
  let themeColor;
  runInNewContext(script,{
    window: {
      localStorage: { getItem(key) { if (storageBlocked) throw new Error("storage disabled"); return values[key] ?? null; } },
      matchMedia(query) { assert.equal(query, "(prefers-color-scheme: dark)"); return { matches: systemDark }; },
    },
    document: { documentElement: { classList: { toggle(name, on) { if(on) classes.add(name); else classes.delete(name); } } }, querySelector(selector) { assert.equal(selector, 'meta[name="theme-color"]'); return { setAttribute(name, value) { assert.equal(name, "content"); themeColor = value; } }; } },
  });
  assert.equal(classes.size,1);
  assert.equal(themeColor, classes.has("dark") ? "#0c1318" : "#ffffff");
  return Array.from(classes)[0];
}

test("pre-paint appearance respects explicit saved light/dark over system and legacy", () => {
  assert.equal(startupMode({"bliss.appearance":'{"theme":"dark"}',"vite-ui-theme":"light"}, false),"dark");
  assert.equal(startupMode({"bliss.appearance":'{"theme":"light"}',"vite-ui-theme":"dark"}, true),"light");
  assert.equal(startupMode({"bliss.appearance":'{"theme":"system"}',"vite-ui-theme":"light"}, true),"dark");
  assert.equal(startupMode({"bliss.appearance":'{"theme":"system"}',"vite-ui-theme":"dark"}, false),"light");
});
test("corrupt, missing or inaccessible appearance storage falls back safely", () => {
  assert.equal(startupMode({"bliss.appearance":"not JSON","vite-ui-theme":"dark"},false),"dark");
  assert.equal(startupMode({"bliss.appearance":'{"theme":"invalid"}',"vite-ui-theme":"light"},true),"light");
  assert.equal(startupMode({},true),"dark");
  assert.equal(startupMode({},false),"light");
  assert.equal(startupMode({},true,true),"dark");
});
test("the preparation screen covers first load only, not failure/retry or refresh", () => {
  assert.equal(needsPreparation(initialLoad),true);
  assert.equal(needsPreparation(readyLoad),false);
  assert.equal(needsPreparation(failLoad(initialLoad)),false);
  assert.equal(needsPreparation(beginLoad(failLoad(initialLoad))),false);
  assert.equal(needsPreparation(beginLoad(readyLoad)),false);
  assert.equal(needsPreparation(failLoad(readyLoad)),false);
});
test("static shell assets are declared before the React bundle and use reduced-motion fallback", () => {
  const html = readFileSync(new URL("../index.html",import.meta.url),"utf8");
  const css = readFileSync(new URL("../public/bliss-startup.css",import.meta.url),"utf8");
  assert.ok(html.indexOf('src="/bliss-startup.js"') < html.indexOf('src="/src/main.tsx"'));
  assert.match(html,/href="\/bliss-startup.css"/);
  assert.match(html,/data-bliss-startup="true" role="status"/);
  assert.match(html,/Preparing Bliss…/);
  assert.match(css,/prefers-reduced-motion: reduce[\s\S]*?animation: none/);
  assert.doesNotMatch(html,/No chats yet|Start a conversation/);
});

test("preview preparation has a bounded error path, even if local work never completes", async () => {
  assert.equal(await withPreparationDeadline(Promise.resolve("prepared"),100),"prepared");
  await assert.rejects(withPreparationDeadline(Promise.reject(new Error("decrypt failed")),100),/decrypt failed/);
  let release;
  const stalled=new Promise(resolve=>{release=resolve;});
  const attempt=withPreparationDeadline(stalled,5);
  await assert.rejects(attempt,/preparation timed out/);
  release("late result");
  await assert.rejects(attempt,/preparation timed out/);
});
