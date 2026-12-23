import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import {
  androidBackRoute, androidBackStack, createBackStack, handleAndroidBack,
  isAndroidDialogEscape, isAndroidOverlayEscape,
} from "../src/lib/android-back.ts";

test("Back prioritizes the current child screen and stops after one handler", () => {
  const stack = createBackStack();
  const seen = [];
  stack.register(10, () => { seen.push("panel"); return true; });
  const removeChild = stack.register(50, () => { seen.push("selection"); return true; });
  assert.equal(stack.handle(), true);
  assert.deepEqual(seen, ["selection"]);
  removeChild();
  assert.equal(stack.handle(), true);
  assert.deepEqual(seen, ["selection", "panel"]);
});

test("unhandled screens fall through and root returns false (background)", () => {
  const stack = createBackStack();
  const seen = [];
  stack.register(30, () => { seen.push("child"); return false; });
  const remove = stack.register(0, () => { seen.push("root"); return false; });
  assert.equal(stack.handle(), false);
  assert.deepEqual(seen, ["child", "root"]);
  remove();
  assert.equal(stack.handle(), false);
});

test("locked and open overlay Back never reaches the screen underneath", () => {
  const previous = globalThis.KeyboardEvent;
  globalThis.KeyboardEvent = class extends Event {
    constructor(type, options) { super(type, options); this.key = options.key; }
  };
  let underlying = 0;
  const remove = androidBackStack.register(1, () => { underlying++; return true; });
  try {
    const events = [];
    const activeElement = { dispatchEvent: e => events.push(e) };
    const makeDoc = kind => ({
      activeElement,
      querySelector: selector => (kind === "locked" && selector === "[data-bliss-app-locked]") ||
        (kind === "dialog" && selector.includes('role="dialog"')) ||
        (kind === "custom" && selector === "[data-bliss-escape-layer]") ? {} : null,
    });
    assert.equal(handleAndroidBack(makeDoc("locked")), true);
    assert.equal(events.length, 0);
    assert.equal(handleAndroidBack(makeDoc("dialog")), true);
    assert.equal(events[0].key, "Escape");
    assert.equal(isAndroidDialogEscape(events[0]), true);
    assert.equal(isAndroidOverlayEscape(events[0]), true);
    assert.equal(handleAndroidBack(makeDoc("custom")), true);
    assert.equal(isAndroidDialogEscape(events[1]), false);
    assert.equal(isAndroidOverlayEscape(events[1]), true);
    assert.equal(underlying, 0);
    assert.equal(handleAndroidBack(makeDoc("none")), true);
    assert.equal(underlying, 1);
  } finally {
    remove();
    if (previous === undefined) delete globalThis.KeyboardEvent;
    else globalThis.KeyboardEvent = previous;
  }
});

test("route fallback is explicit and does not replay chat/auth history", () => {
  assert.equal(androidBackRoute("/register", true), "/login");
  assert.equal(androidBackRoute("/forgot-password", false), "/login");
  assert.equal(androidBackRoute("/privacy", true), "history");
  assert.equal(androidBackRoute("/terms", false), "/login");
  for (const path of ["/", "/chat", "/login", "/call", "/banned", "/unknown"]) {
    assert.equal(androidBackRoute(path, true), null);
  }
});

test("native Back dispatch is scoped to bundled origin and backgrounds only if unhandled", () => {
  const java = readFileSync(new URL("../android/app/src/main/java/app/bliss/messenger/MainActivity.java", import.meta.url), "utf8");
  assert.match(java, /getOnBackPressedDispatcher\(\)\.addCallback\(this,/);
  assert.match(java, /"https"\.equals\(url\.getScheme\(\)\)/);
  assert.match(java, /"localhost"\.equals\(url\.getHost\(\)\)/);
  assert.match(java, /new Event\('bliss:android-back',\{cancelable:true\}\)/);
  assert.match(java, /"true"\.equals\(result\)/);
  assert.doesNotMatch(java, /webView\.goBack\(/);
});
