import { test, afterEach } from "node:test";
import assert from "node:assert/strict";
import worker from "../forwarder/worker.js";
import { compare, median, slow, verdict } from "../forwarder/site/measure.js";

const near = "https://bliss-near.example.workers.dev", real = globalThis.fetch;
afterEach(() => { globalThis.fetch = real; });
function server(answer = () => Response.json({ ok: true })) {
  const calls = [];
  globalThis.fetch = async (url, init) => { calls.push({ url, ...init }); return answer(url, init); };
  return calls;
}
const ask = (path, env, init = {}) => worker.fetch(new Request(near + path, init), env);

test("only what has to be quick gets through, never sign-in or account pages", async () => {
  const calls = server();
  for (const path of ["/api/auth/login", "/api/auth/get-session", "/api/account/reset", "/api/security/recovery", "/api/admin", "/api/", "/api/chats/",
    "/api//auth/login", "/api/chats//auth/login", "/api/chats/%2e%2e/auth/login", "/api/chats/..%2fauth/login", "/api/chats/../auth/login", "/api/chats%2f..%2fauth/login",
    "/api/chatsx", "/api/CHATS/1;x", "/api/@evil.example", "/api//evil.example/x", "/api/https://evil.example"]) {
    const answer = await ask(path, {}, { method: "POST", body: "{}" });
    assert.equal(answer.status, 403, path);
    assert.equal(answer.headers.get("x-bliss-near"), null);
  }
  assert.equal(calls.length, 0);
  for (const path of ["/api/health", "/api/chats", "/api/chats/a_B-1/messages?before=5", "/api/events?v=2", "/api/receipts/delivery", "/api/calls/x/signals"]) {
    assert.equal((await ask(path, {})).status, 200, path);
    assert.equal(calls.at(-1).url, "https://chat.sirajudheen.dev" + path);
  }
});

test("bodies, sessions, answers and redirects are handed on as they are; large uploads aren't", async () => {
  let calls = server(async (_, init) => new Response(await new Response(init.body).text(), { status: 409, headers: { "Set-Cookie": "bliss_session=y", "Cache-Control": "private" } }));
  const answer = await ask("/api/chats/1/messages", {}, { method: "POST", body: "hello", headers: { Cookie: "bliss_session=x" } });
  assert.equal(answer.status, 409);
  assert.equal(await answer.text(), "hello");
  assert.equal(answer.headers.get("set-cookie"), "bliss_session=y");
  assert.equal(answer.headers.get("cache-control"), "private");
  assert.equal(answer.headers.get("x-bliss-near"), "1");
  assert.equal(calls[0].redirect, "manual");
  assert.equal(calls[0].headers.get("cookie"), "bliss_session=x");
  calls = server();
  assert.equal((await ask("/api/chats", {}, { method: "POST", body: "x", headers: { "Content-Length": "2000000" } })).status, 413);
  assert.equal(calls.length, 0);
  globalThis.fetch = async () => { throw new Error("down"); };
  const down = await ask("/api/health", {});
  assert.equal(down.status, 502);
  assert.equal(down.headers.get("x-bliss-near"), null);
});

test("live events arrive one by one, not at the end", async () => {
  let source;
  server(() => new Response(new ReadableStream({ start(c) { source = c; } }), { headers: { "Content-Type": "text/event-stream" } }));
  const reader = (await ask("/api/events", {})).body.getReader();
  for (const text of ["data: 1\n\n", "data: 2\n\n"]) {
    source.enqueue(new TextEncoder().encode(text));
    assert.equal(new TextDecoder().decode((await reader.read()).value), text);
  }
});

test("everything else is the page", async () => {
  const calls = server();
  assert.equal(await (await ask("/", { ASSETS: { fetch: async () => new Response("page") } })).text(), "page");
  assert.equal(calls.length, 0);
});

test("the sums of the speed test", () => {
  assert.equal(median([3, 1, 2]), 2);
  assert.equal(median([4, 1, 3, 2]), 2.5);
  assert.equal(slow([...Array(20).keys()]), 17);
  const all = (n) => Array(20).fill(n);
  const judge = (normal, near, tried, nearWins = tried, normalWins = tried) => verdict({ normal, near, tried, nearWins, normalWins });
  // The same middle values, but each route won about half of the rounds: luck, not a faster road.
  assert.equal(judge(all(236), all(173), 20, 11, 9), "same");
  assert.equal(judge(all(300), all(100), 20), "forwarder");
  assert.equal(judge(all(100), all(300), 20), "normal");
  assert.equal(judge(all(100), all(70), 20), "same");
  assert.equal(judge(all(1000), all(900), 20), "same");
  assert.equal(judge(all(300), all(100).slice(6), 20), "unsure");
  assert.equal(judge([], [], 20), "unsure");
});

test("the two routes take turns, and the connecting request is apart", async () => {
  const order = [];
  const result = await compare(async (route) => { order.push(route); return order.length <= 2 ? 999 : route === "near" ? 10 : null; }, 2);
  assert.deepEqual(order, ["normal", "near", "normal", "near", "near", "normal"]);
  assert.deepEqual(result, { first: { normal: 999, near: 999 }, normal: [], near: [10, 10], nearWins: 2, normalWins: 0, tried: 2 });
});
