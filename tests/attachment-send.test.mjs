// Exercise the production sendFile function with mocked key lookup and HTTP,
// but real AES-GCM media + signed message envelopes in an isolated process.
import { test } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "vite";
import { fileURLToPath } from "node:url";
import { encryptPayload, decryptEnvelope, b64 } from "../src/lib/e2ee.ts";
import { decryptBytes } from "../src/lib/e2ee-files.ts";

async function device(userId, id) {
  const enc=await crypto.subtle.generateKey({name:"ECDH",namedCurve:"P-256"},false,["deriveBits"]);
  const sig=await crypto.subtle.generateKey({name:"ECDSA",namedCurve:"P-256"},false,["sign","verify"]);
  return {local:{userId,deviceId:id,enc,sig},pub:{id,userId,enc:b64(await crypto.subtle.exportKey("raw",enc.publicKey)),sig:b64(await crypto.subtle.exportKey("raw",sig.publicKey))}};
}

test("encrypted attachment sends caption inside its one signed envelope, no plaintext downgrade", async t=>{
  const server=await createServer({root:fileURLToPath(new URL("..",import.meta.url)),mode:"test",server:{middlewareMode:true,hmr:false,watch:null},appType:"custom"});
  t.after(()=>server.close());
  const {e2ee}=await server.ssrLoadModule("/src/lib/e2ee-client.ts");
  const {sendFile}=await server.ssrLoadModule("/src/lib/e2ee-send.ts");
  const a=await device("a","device-a"), b=await device("b","device-b");
  const recipients=[a.pub,b.pub], keys=new Map(recipients.map(d=>[d.id,d]));
  e2ee.mode=async()=>"e2ee";
  e2ee.encrypt=(id,payload)=>encryptPayload(id,a.local,recipients,payload);
  const caption="Private caption 👋";
  const bytes=new Uint8Array([10,20,30,40]);
  const file={data:new Blob([bytes]),name:"test.png",mime:"image/png",caption};
  const calls=[];
  const api=async(path,opts)=>{
    calls.push({path,opts});
    return {status:201,data:{id:"mock-"+calls.length}};
  };
  const plain=()=>{throw Error("Encrypted caption must not reach plaintext path");};
  assert.equal((await sendFile(api,"chat",file,{},plain)).status,201);
  assert.deepEqual(calls.map(c=>c.path),["/chats/chat/blobs","/chats/chat/messages"]);
  const payload=calls[1].opts.data;
  assert.deepEqual(Object.keys(payload).sort(),["e2ee","media","replyId"]);
  assert.ok(!JSON.stringify(payload).includes(caption));
  assert.ok(!JSON.stringify(calls[0].opts.headers).includes("Caption"));
  const opened=await decryptEnvelope("chat",b.local,payload.e2ee,keys);
  assert.equal(opened.ok,true);
  assert.equal(opened.payload.t,caption);
  assert.equal(opened.payload.f.n,"test.png");
  assert.deepEqual(new Uint8Array(await decryptBytes(calls[0].opts.data.buffer,opened.payload.f)),bytes);

  calls.length=0;
  assert.equal((await sendFile(api,"chat",{...file,viewOnce:true}, {},plain)).status,400);
  assert.equal(calls.length,0);
  assert.equal((await sendFile(api,"chat",{...file,caption:undefined,viewOnce:true,meta:{thumb:new Blob(["thumb"])}},{},plain)).status,201);
  assert.equal(calls.length,2,"view once never uploads thumbnail");
  const once=await decryptEnvelope("chat",b.local,calls[1].opts.data.e2ee,keys);
  assert.equal(once.payload.t,undefined);
  assert.equal(once.payload.f.once,true);
  assert.equal(once.payload.f.th,undefined);

  calls.length=0;
  const cancel=new AbortController();
  const result=await sendFile(async(path,opts)=>{
    const response=await api(path,opts);
    cancel.abort();
    return response;
  },"chat",file,{signal:cancel.signal},plain);
  assert.equal(result.data.code,"ABORTED_BEFORE_SEND");
  assert.deepEqual(calls.map(c=>c.path),["/chats/chat/blobs"],"abort after blob prevents message send");

  calls.length=0;
  const lost=await sendFile(async(path,opts)=>{
    if(path.endsWith("/messages")){calls.push({path,opts});throw new Error("lost acknowledgement");}
    return api(path,opts);
  },"chat",file,{},plain);
  assert.equal(lost.data.code,"SEND_UNCONFIRMED");
  assert.equal(calls.filter(c=>c.path.endsWith("/messages")).length,1,"unknown outcome never automatically retried");

  e2ee.mode=async()=>"plain";
  assert.equal((await sendFile(api,"chat",file,{requireEncrypted:true},plain)).data.code,"E2EE_PREPARATION_FAILED");
  let plainCalls=0;
  assert.equal((await sendFile(api,"chat",file,{},async()=>{plainCalls++;return {status:201,data:{id:"plain"}};})).status,201);
  assert.equal(plainCalls,1);
});

test("captioned media stays out of grouped albums and retains its single media timestamp", async t=>{
  const React=(await import("react")).default;
  const {renderToStaticMarkup}=await import("react-dom/server");
  const server=await createServer({root:fileURLToPath(new URL("..",import.meta.url)),mode:"test",server:{middlewareMode:true,hmr:false,watch:null},appType:"custom"});
  t.after(()=>server.close());
  const {MessagesArea}=await server.ssrLoadModule("/src/components/MessagesArea.tsx");
  const {ThemeProvider}=await server.ssrLoadModule("/src/contexts/ThemeContext.tsx");
  const error=console.error;
  const oldWindow=Object.getOwnPropertyDescriptor(globalThis,"window");
  const oldStorage=Object.getOwnPropertyDescriptor(globalThis,"localStorage");
  Object.defineProperty(globalThis,"window",{configurable:true,value:{matchMedia:()=>({matches:false})}});
  Object.defineProperty(globalThis,"localStorage",{configurable:true,value:{getItem:()=>null}});
  t.after(()=>{
    console.error=error;
    if(oldWindow)Object.defineProperty(globalThis,"window",oldWindow);else delete globalThis.window;
    if(oldStorage)Object.defineProperty(globalThis,"localStorage",oldStorage);else delete globalThis.localStorage;
  });
  console.error=(...args)=>{
    if(String(args[0]).startsWith("Warning: useLayoutEffect does nothing on the server"))return;
    error(...args);
  };
  const message={id:"1",text:"Attachment: photo.png",timestamp:"12:30",sentAt:100,isOwn:true,status:"sent",
    attachment:{name:"photo.png",size:100,mime:"image/png",inline:true,width:640,height:480}};
  const next={...message,id:"2",sentAt:101};
  const render=messages=>renderToStaticMarkup(React.createElement(ThemeProvider,null,React.createElement(MessagesArea,{messages,selection:null,toggle:()=>{},chatId:"fixture"})));
  const album=render([message,next]);
  assert.match(album,/Album of 2 items/);
  assert.doesNotMatch(album,/data-attachment-caption/);
  const captioned=render([message,{...next,text:"A separate media caption"}]);
  assert.doesNotMatch(captioned,/Album of 2 items/);
  assert.match(captioned,/data-attachment-caption="true"|data-attachment-caption=""/);
  assert.match(captioned,/A separate media caption/);
  assert.equal((captioned.match(/data-media-timestamp/g)||[]).length,2,"one timestamp per standalone media tile");
  const midnight = new Date(2026,11,19,0,0).getTime()/1000;
  const acrossDay = render([{...message,sentAt:midnight-1},{...next,sentAt:midnight+1}]);
  assert.doesNotMatch(acrossDay,/Album of 2 items/);
  assert.match(acrossDay,/data-chat-date-separator="2026-12-18"/);
  assert.match(acrossDay,/data-chat-date-separator="2026-12-19"/);
  assert.equal((acrossDay.match(/data-media-timestamp/g)||[]).length,2);
  const noDate = render([{...message,sentAt:undefined}]);
  assert.doesNotMatch(noDate,/data-chat-date-separator/);

});
