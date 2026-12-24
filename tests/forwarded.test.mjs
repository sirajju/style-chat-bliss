// "Forwarded" travels inside the encrypted payload as fw: true, shared with the Android client.
import { test } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "vite";
import { fileURLToPath } from "node:url";
import { encryptPayload, decryptEnvelope, b64 } from "../src/lib/e2ee.ts";

async function device(userId, id) {
  const enc=await crypto.subtle.generateKey({name:"ECDH",namedCurve:"P-256"},false,["deriveBits"]);
  const sig=await crypto.subtle.generateKey({name:"ECDSA",namedCurve:"P-256"},false,["sign","verify"]);
  return {local:{userId,deviceId:id,enc,sig},pub:{id,userId,enc:b64(await crypto.subtle.exportKey("raw",enc.publicKey)),sig:b64(await crypto.subtle.exportKey("raw",sig.publicKey))}};
}

test("forwarded files carry fw inside the envelope, and decrypted fw marks the message forwarded", async t=>{
  const server=await createServer({root:fileURLToPath(new URL("..",import.meta.url)),mode:"test",server:{middlewareMode:true,hmr:false,watch:null},appType:"custom"});
  t.after(()=>server.close());
  const {e2ee}=await server.ssrLoadModule("/src/lib/e2ee-client.ts");
  const {sendFile}=await server.ssrLoadModule("/src/lib/e2ee-send.ts");
  const a=await device("a","device-a"), b=await device("b","device-b");
  const recipients=[a.pub,b.pub], keys=new Map(recipients.map(d=>[d.id,d]));
  e2ee.mode=async()=>"e2ee";
  e2ee.encrypt=(id,payload)=>encryptPayload(id,a.local,recipients,payload);
  const calls=[];
  const api=async(path,opts)=>{ calls.push({path,opts}); return {status:201,data:{id:"mock-"+calls.length}}; };
  const plain=()=>{throw Error("no plaintext path");};
  const file={data:new Blob([new Uint8Array([1,2,3])]),name:"doc.pdf",mime:"application/pdf"};

  assert.equal((await sendFile(api,"chat",{...file,forwarded:true},{},plain)).status,201);
  const sent=calls[1].opts.data;
  assert.ok(!("forwarded" in sent) && !("fw" in sent), "the flag never travels in plaintext");
  const opened=await decryptEnvelope("chat",b.local,sent.e2ee,keys);
  assert.equal(opened.payload.fw,true);

  calls.length=0;
  assert.equal((await sendFile(api,"chat",file,{},plain)).status,201);
  assert.equal((await decryptEnvelope("chat",b.local,calls[1].opts.data.e2ee,keys)).payload.fw,undefined);

  e2ee.open=async(_chat,env)=>({ok:true,text:"hi",payload:env});
  const [forwarded,normal,unreadable]=await e2ee.decryptMessages("chat",[
    {id:"1",text:"",e2ee:{t:"hi",fw:true}},
    {id:"2",text:"",e2ee:{t:"hi"}},
    {id:"3",text:"",e2ee:{t:"hi",fw:"yes"}},
  ]);
  assert.equal(forwarded.forwarded,true);
  assert.equal(normal.forwarded,undefined);
  assert.equal(unreadable.forwarded,undefined, "only a literal true counts");
});
