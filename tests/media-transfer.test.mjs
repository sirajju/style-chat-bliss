import { test } from "node:test";
import assert from "node:assert/strict";
import { initialTransfer, readMediaResponse, transferPercent } from "../src/lib/media-transfer.ts";
import { encryptBytes, fetchDecrypted, decryptedMedia } from "../src/lib/e2ee-files.ts";

function streamed(chunks, headers={}) {
  return new Response(new ReadableStream({
    start(controller) {
      for(const bytes of chunks) controller.enqueue(new Uint8Array(bytes));
      controller.close();
    }
  }), {headers});
}
test("streamed bytes report real intermediate and final download percentages",async()=>{
  const updates=[];
  const bytes=await readMediaResponse(streamed([[1,2],[3,4,5,6]],{"content-length":"6"}),p=>updates.push(p));
  assert.deepEqual([...new Uint8Array(bytes)],[1,2,3,4,5,6]);
  assert.equal(transferPercent(updates[0]),0);
  assert.ok(updates.some(p=>transferPercent(p)===33));
  assert.equal(transferPercent(updates.at(-1)),100);
  assert.equal(transferPercent({phase:"decrypting",loaded:6,total:6}),undefined);
  assert.equal(transferPercent(initialTransfer),undefined);
});
test("unknown or compressed response totals never invent a percentage",async()=>{
  for(const headers of [{},{"content-length":"99","content-encoding":"gzip"},{"content-length":"bad"}]) {
    const updates=[];
    await readMediaResponse(streamed([[1],[2,3]],headers),p=>updates.push(p));
    assert.ok(updates.every(p=>transferPercent(p)===undefined));
    assert.equal(updates.at(-1).loaded,3);
  }
  assert.equal(transferPercent({phase:"downloading",loaded:5,total:3}),undefined);
  assert.equal(transferPercent({phase:"downloading",loaded:1,total:Infinity}),undefined);
});
test("bounded body reader rejects oversized, denied and failed streams",async()=>{
  await assert.rejects(readMediaResponse(streamed([[1,2]],{"content-length":"2"}),undefined,1),/size limit/);
  await assert.rejects(readMediaResponse(streamed([[1],[2,3]]),undefined,2),/size limit/);
  await assert.rejects(readMediaResponse(new Response("denied",{status:403})),e=>e.status===403);
  await assert.rejects(readMediaResponse(new Response(new ReadableStream({start(c){c.error(new Error("network lost"));}}))),/network lost/);
});
test("encrypted transfer measures ciphertext bytes, decrypts only after download, and never uses the ordinary route for view once",async t=>{
  const plain=new TextEncoder().encode("private media");
  const {cipher,key}=await encryptBytes(plain);
  const original=globalThis.fetch;
  t.after(()=>{globalThis.fetch=original;});
  let calls=0;
  globalThis.fetch=async()=>{calls++;return streamed([cipher.slice(0,5),cipher.slice(5)],{"content-length":String(cipher.length)});};
  const updates=[];
  const blob=await fetchDecrypted("/isolated-fixture",{},key,"image/png",p=>updates.push(p));
  assert.deepEqual(new Uint8Array(await blob.arrayBuffer()),plain);
  assert.equal(blob.type,"image/png");
  assert.equal(updates.at(-2).loaded,cipher.length);
  assert.equal(updates.at(-1).phase,"decrypting");
  assert.equal(transferPercent(updates.at(-1)),undefined);
  await assert.rejects(decryptedMedia("chat","message",{name:"once",size:plain.length,viewOnce:true,encrypted:true,e2ee:{file:key}}),/dedicated route/);
  assert.equal(calls,1);
});

test("the web can send view once media but has no way to open it",async()=>{
  const {readFile,readdir}=await import("node:fs/promises");
  for(const name of await readdir("src",{recursive:true})) if(/\.tsx?$/.test(name))
    assert.doesNotMatch(await readFile(`src/${name}`,"utf8"),/\/view[`"']/,name);
  assert.match(await readFile("src/components/media/ViewOnce.tsx","utf8"),/Only available in the Android app/);
  assert.match(await readFile("src/components/EnhancedMessageInput.tsx","utf8"),/label: 'View once'/);
});
