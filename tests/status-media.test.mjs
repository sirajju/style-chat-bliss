import { test } from "node:test";
import assert from "node:assert/strict";
import { encryptPayload, decryptEnvelope, b64 } from "../src/lib/e2ee.ts";
import { decryptBytes } from "../src/lib/e2ee-files.ts";
import { publishStatus, parseStatusContent, validStatusFile } from "../src/lib/status-media.ts";

const id = "ab".repeat(16), swapped = "cd".repeat(16);
const file = new File(["private video data"], "private.webm", {type:"video/webm"});
const options = (extra={}) => ({file, text:"private caption", audience:["ab","ac"], signal:new AbortController().signal, progress:()=>{}, ...extra});
async function device(userId, deviceId) {
  const enc = await crypto.subtle.generateKey({name:"ECDH",namedCurve:"P-256"}, false, ["deriveBits"]);
  const sig = await crypto.subtle.generateKey({name:"ECDSA",namedCurve:"P-256"}, false, ["sign","verify"]);
  return { local:{userId,deviceId,enc,sig}, pub:{id:deviceId,userId,enc:b64(await crypto.subtle.exportKey("raw",enc.publicKey)),sig:b64(await crypto.subtle.exportKey("raw",sig.publicKey))}};
}

test("one encrypted media upload shares distinct signed envelopes with chosen contacts", async()=>{
  const a = await device("a","da"), b = await device("b","db"), c = await device("c","dc"), outsider = await device("d","dd");
  const calls=[], stages=[];
  let ciphertext, post;
  const api=async(path, config)=>{
    calls.push(path);
    if(path==="/updates/blob"){
      ciphertext=config.data;
      assert.equal(config.headers["Content-Type"],"application/octet-stream");
      assert.notEqual(new TextDecoder().decode(ciphertext),"private video data");
      config.onUploadProgress({loaded:ciphertext.byteLength});
      return {status:201,data:{id}};
    }
    post=config.data; return {status:201};
  };
  const outcome=await publishStatus(api,(chat,payload)=>encryptPayload("status:"+chat,a.local,[a.pub,chat==="ab"?b.pub:c.pub],payload),options({progress:s=>stages.push(s)}));
  assert.equal(outcome,"sent");
  assert.deepEqual(calls,["/updates/blob","/updates"]);
  assert.deepEqual(stages.map(s=>s.phase),["preparing","uploading","uploading","sharing","committing"]);
  assert.equal(stages[2].percent,100);
  assert.equal(post.media,id);
  assert.equal(post.entries.length,2);
  assert.ok(!JSON.stringify(post).includes("private caption"));
  assert.ok(!JSON.stringify(post).includes("video/webm"));
  const devices=new Map([a,b,c,outsider].map(d=>[d.pub.id,d.pub]));
  for(const [index,recipient] of [[0,b],[1,c]]){
    const entry=post.entries[index];
    const result=await decryptEnvelope("status:"+entry.chat,recipient.local,entry.envelope,devices);
    assert.equal(result.ok,true);
    const content=parseStatusContent(result.payload,id);
    assert.equal(content.text,"private caption");
    assert.equal(content.media.mime,"video/webm");
    assert.equal(new TextDecoder().decode(await decryptBytes(ciphertext,content.media)),"private video data");
    assert.equal(parseStatusContent(result.payload,swapped),null);
    const tampered=ciphertext.slice();tampered[0]^=1;
    await assert.rejects(decryptBytes(tampered,content.media));
    assert.equal((await decryptEnvelope("status:"+entry.chat,outsider.local,entry.envelope,devices)).reason,"not-for-device");
    assert.equal((await decryptEnvelope(entry.chat,recipient.local,entry.envelope,devices)).reason,"bad-signature");
  }
});

test("text compatibility, media and audience validation, cancellation and ambiguous commits",async()=>{
  assert.deepEqual(parseStatusContent({t:"legacy text"}),{text:"legacy text"});
  assert.equal(parseStatusContent({t:"legacy text"},id),null);
  assert.equal(parseStatusContent({t:"x",statusMedia:{id}}),null);
  assert.equal(validStatusFile({type:"image/svg+xml",size:12}),false);
  assert.equal(validStatusFile({type:"video/mp4",size:25*1024*1024+1}),false);
  let calls=[];
  const api=async(path)=>{calls.push(path);return {status:201,data:{id}}};
  const wrap=async()=>({sig:"fixture"});
  for(const extra of [{audience:[]},{audience:["ab","ab"]},{file:new File(["x"],"x.svg",{type:"image/svg+xml"})},{text:"x".repeat(501)}]){
    assert.equal(await publishStatus(api,wrap,options(extra)),"failed");
  }
  assert.deepEqual(calls,[]);
  assert.equal(await publishStatus(api,wrap,options({file:null})),"sent");
  assert.deepEqual(calls,["/updates"]);
  calls=[];
  const controller=new AbortController();
  assert.equal(await publishStatus(api,async()=>{controller.abort();return {sig:"fixture"}},options({signal:controller.signal})),"cancelled");
  assert.deepEqual(calls,["/updates/blob"]);
  calls=[];
  assert.equal(await publishStatus(async(path)=>{calls.push(path);return path.endsWith("blob")?{status:201,data:{id}}:{status:0}},wrap,options()),"uncertain");
  assert.deepEqual(calls,["/updates/blob","/updates"]);
  calls=[];
  assert.equal(await publishStatus(api,async()=>{throw Error("no encrypted recipient")},options()),"failed");
  assert.deepEqual(calls,["/updates/blob"]);
});

test("Android status envelope and media open with the web client", async () => {
  const { readFileSync } = await import("node:fs");
  const fixture = name => JSON.parse(readFileSync(new URL(
    `../shared/protocol/crypto-test-vectors/status-${name}-v1.json`, import.meta.url), "utf8"));
  const native = fixture("android");
  const web = fixture("web");
  const reader = web.devices[1];
  const algorithm = { name: "ECDH", namedCurve: "P-256" };
  const enc = {
    publicKey: await crypto.subtle.importKey("raw", Buffer.from(reader.enc, "base64url"), algorithm, true, []),
    privateKey: await crypto.subtle.importKey("pkcs8", Buffer.from(web.readerPkcs8, "base64url"), algorithm, false, ["deriveBits"]),
  };
  const devices = new Map([native.sender, reader].map(d => [d.id, d]));
  const result = await decryptEnvelope("status:ab", { deviceId: reader.id, enc }, native.envelope, devices);
  assert.equal(result.ok, true);
  const content = parseStatusContent(result.payload, native.media);
  assert.equal(content.text, "From Android");
  assert.equal(content.media.mime, "image/png");
  const bytes = await decryptBytes(Buffer.from(native.ciphertext, "base64"), content.media);
  assert.equal(bytes.byteLength, content.media.size);
  assert.equal(new TextDecoder().decode(bytes), "synthetic native status");
});
