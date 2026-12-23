// Static markup checks for the actual components. They do not execute layout,
// network effects, paint timing, browser focus or screen-reader behavior.
import assert from "node:assert/strict";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { readFileSync } from "node:fs";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createServer } from "vite";
import { beginLoad, failLoad, initialLoad, readyLoad } from "../src/lib/chat-load-state.ts";

test("real chat-list and message components distinguish pending, failed, and confirmed empty renders", async t => {
  const server = await createServer({
    root: fileURLToPath(new URL("..", import.meta.url)),
    mode: "test",
    server: { middlewareMode: true, hmr: false, watch: null },
    appType: "custom",
  });
  t.after(() => server.close());
  const windowDescriptor = Object.getOwnPropertyDescriptor(globalThis, "window");
  const storageDescriptor = Object.getOwnPropertyDescriptor(globalThis, "localStorage");
  const originalError = console.error;
  t.after(() => {
    if (windowDescriptor) Object.defineProperty(globalThis, "window", windowDescriptor);
    else delete globalThis.window;
    if (storageDescriptor) Object.defineProperty(globalThis, "localStorage", storageDescriptor);
    else delete globalThis.localStorage;
    console.error = originalError;
  });
  // Only initial theme values are needed for static rendering. No browser
  // storage or network is accessed, and layout effects are not run by React.
  let theme = "light";
  Object.defineProperty(globalThis, "window", { configurable: true, value: { matchMedia: () => ({ matches: theme === "dark" }) } });
  Object.defineProperty(globalThis, "localStorage", { configurable: true, value: { getItem: key => key === "bliss.appearance" ? JSON.stringify({theme}) : null } });
  console.error = (...args) => {
    // These two client-only scroll effects are expected to be skipped in SSR.
    if (String(args[0]).startsWith("Warning: useLayoutEffect does nothing on the server") && args.some(arg => String(arg).includes("MessagesArea"))) return;
    originalError(...args);
  };
  const { ChatList } = await server.ssrLoadModule("/src/components/ChatList.tsx");
  const { MessagesArea } = await server.ssrLoadModule("/src/components/MessagesArea.tsx");
  const { ChatArea } = await server.ssrLoadModule("/src/components/ChatArea.tsx");
  const { ThemeProvider, useTheme } = await server.ssrLoadModule("/src/contexts/ThemeContext.tsx");
  const { default: GlobalLoader } = await server.ssrLoadModule("/src/components/GlobalLoader.tsx");
  const noop = () => {};
  const render = (Component, props) => renderToStaticMarkup(React.createElement(ThemeProvider, null, React.createElement(Component, props)));
  const list = (loadState, props = {}) => render(ChatList, {
    chats: [], selectedChat: null, activePanel: "chat", onChatSelect: noop, onRetry: noop, loadState, ...props,
  });
  const messages = (loadState, rows = []) => render(MessagesArea, { selection: null, toggle: noop, messages: rows, loadState, onRetry: noop });
  const pane = chatLoad => render(ChatArea, { selectedChat: null, messages: [], chats: [], preview: true, chatLoad, onRetryChats: noop, onDraftChange: noop });

  // The same static shell is used before React arrives and during session/list
  // preparation. A real component render must retain its layout and copy.
  const staticShell = readFileSync(new URL("../index.html", import.meta.url), "utf8");
  const liveShell = render(GlobalLoader, {});
  for (const marker of ["bliss-startup", "bliss-startup-inner", "bliss-startup-mark", "bliss-startup-name", "bliss-startup-track", "bliss-startup-label", "Preparing Bliss…"]) {
    assert.ok(staticShell.includes(marker));
    assert.ok(liveShell.includes(marker));
  }
  assert.match(liveShell, /role="status"/);
  const Probe = () => React.createElement("span", { "data-theme": useTheme().theme, "data-dark": String(useTheme().dark) });
  for (theme of ["light", "dark"]) {
    const probe = render(Probe, {});
    assert.match(probe, new RegExp(`data-theme="${theme}"`));
    assert.match(probe, new RegExp(`data-dark="${theme === "dark"}"`));
    for (const state of [initialLoad, failLoad(initialLoad), beginLoad(failLoad(initialLoad)), failLoad(readyLoad)]) {
      assert.doesNotMatch(list(state), /No chats yet/);
      assert.doesNotMatch(list(state, {query:"missing"}), /No chats match/);
      assert.doesNotMatch(list(state, {hasArchived:true}), /All your chats are archived/);
      assert.doesNotMatch(messages(state), /Start a conversation/);
      assert.doesNotMatch(pane(state), /Welcome to Bliss|Start your first chat/);
    }
    assert.match(list(initialLoad), /Loading chats/);
    assert.match(messages(initialLoad), /Loading messages/);
    assert.match(list(failLoad(initialLoad)), /aria-label="Retry loading chats"/);
    assert.match(messages(failLoad(initialLoad)), /aria-label="Retry loading messages"/);
    assert.match(list(readyLoad), /No chats yet/);
    assert.match(list(readyLoad, {query:"missing"}), /No chats match/);
    assert.match(list(readyLoad, {hasArchived:true}), /All your chats are archived/);
    assert.match(messages(readyLoad), /Start a conversation/);
    assert.match(messages(readyLoad), /data-chat-history-viewport="true"[^>]*|data-chat-history-viewport=""/);
    assert.doesNotMatch(messages(readyLoad), /data-chat-latest-lane/);
    assert.match(pane(readyLoad), /Welcome to Bliss/);
    const oldRow = {id:"10",system:"disappearing:0",text:"Previously loaded event",timestamp:"12:00",isOwn:false,status:"read"};
    const stale = messages(failLoad(readyLoad), [oldRow]);
    assert.match(stale, /data-chat-load="stale"/);
    assert.match(stale, /Previously loaded event/);
    assert.doesNotMatch(stale, /Start a conversation/);
  }
});
