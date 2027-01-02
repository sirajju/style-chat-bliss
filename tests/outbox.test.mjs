import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "vite";
import { fileURLToPath } from "node:url";
import { decryptEnvelope, b64 } from "../src/lib/e2ee.ts";

let server, core, deliver;
before(async()=>{
  server=await createServer({root:fileURLToPath(new URL("..",import.meta.url)),mode:"test",server:{middlewareMode:true,hmr:false,watch:null},appType:"custom"});
  core=await server.ssrLoadModule("/src/lib/outbox-core.ts");
  ({deliverOutbox:deliver}=await server.ssrLoadModule("/src/lib/outbox-delivery.ts"));
});
after(async()=>server?.close());

const base={owner:"a",id:"00000000-0000-4000-8000-000000000001",chatId:"chat-a",created:1000,state:"queued",attempted:false,attempts:0,nextTry:0};
const payload={text:"Private note 👋",replyId:"4",fx:{s:"neon"},recipients:"snapshot",device:"a-device"};
async function fixture(overrides={}){
  const key=await core.newOutboxKey();
  let job=await core.sealOutbox({...base,...overrides},payload,key);
  const calls=[],outcomes=[];
  let now=10000, prepareCount=0, failUpdate=false;
  let prepare=async p=>({envelope:{ct:"encrypted",v:1},payload:p});
  let respond=async(_path,{method})=>method==="POST"?{status:201,data:{state:"sent",id:"8",timestamp:1700000000}}:{status:404,data:{code:"OUTBOX_NOT_FOUND"}};
  const deps={key,now:()=>now,active:()=>true,
    update:async value=>{if(failUpdate)throw Error("storage failure");job=value;},
    remove:async()=>{job=null;},settled:(_job,o)=>outcomes.push(o),
    api:async(path,config)=>{calls.push({path,config});return respond(path,config);},
    prepare:async(p,i)=>{prepareCount++;return prepare(p,i);},
  };
  return {key,calls,outcomes,deps,job:()=>job,advance:()=>{now+=60001;},
    setPrepare:f=>prepare=f,setResponse:f=>respond=f,failUpdate:()=>failUpdate=true,
    prepares:()=>prepareCount,run:interactive=>deliver(job,deps,interactive)};
}

test("non-extractable AES-GCM protects local text, reply, effects and recipients, with metadata binding",async()=>{
  const key=await core.newOutboxKey();
  assert.equal(key.extractable,false);
  await assert.rejects(crypto.subtle.exportKey("raw",key));
  const a=await core.sealOutbox(base,payload,key),b=await core.sealOutbox(base,payload,key);
  assert.notDeepEqual(new Uint8Array(a.iv),new Uint8Array(b.iv));
  assert.equal(Object.hasOwn(a,"text"),false);assert.equal(Object.hasOwn(a,"replyId"),false);assert.equal(Object.hasOwn(a,"recipients"),false);
  assert.deepEqual(await core.openOutbox(a,key),payload);
  for(const changed of [{owner:"b"},{chatId:"other"},{id:"different"},{created:1001}])
    await assert.rejects(core.openOutbox({...a,...changed},key));
  await assert.rejects(core.openOutbox(a,await core.newOutboxKey()));
  assert.equal(core.validOutboxText(" "),false);
  assert.equal(core.validOutboxText("😀".repeat(4001)),false);
});
test("queue sends ciphertext only, persists attempt first, settles only by exact confirmed operation ID",async()=>{
  const f=await fixture();
  f.setResponse(async(path,{data,method})=>{
    assert.equal(path,"/outbox/a/chat-a/"+base.id);assert.equal(method,"POST");
    assert.equal(f.job().attempted,true);
    assert.deepEqual(data,{e2ee:{ct:"encrypted",v:1},replyId:"4"});
    assert.equal(JSON.stringify(data).includes(payload.text),false);
    return {status:201,data:{state:"sent",id:"42",timestamp:1700000000}};
  });
  await f.run();
  assert.equal(f.job(),null);assert.deepEqual(f.outcomes,[{state:"sent",id:"42",timestamp:1700000000}]);
  assert.equal(f.calls.length,1);
});
test("lost acknowledgement first reconciles same durable ID; no new encryption or POST",async()=>{
  const f=await fixture();
  f.setResponse(async(_path,{method})=>method==="POST"?{status:0}:{status:200,data:{state:"sent",id:"55",timestamp:1700000000}});
  await f.run();assert.equal(f.job().attempted,true);assert.equal(f.job().state,"queued");
  assert.ok(f.job().nextTry>10000);f.advance();
  await f.run();
  assert.deepEqual(f.calls.map(c=>c.config.method),["POST","GET"]);
  assert.equal(f.prepares(),1);assert.equal(f.job(),null);assert.deepEqual(f.outcomes,[{state:"sent",id:"55",timestamp:1700000000}]);
});
test("uncommitted attempt retries only after explicit not-found and with original operation ID",async()=>{
  const f=await fixture({attempted:true});
  f.setResponse(async(_path,{method})=>method==="GET"?{status:404,data:{code:"OUTBOX_NOT_FOUND"}}:{status:200,data:{state:"sent",id:"61",timestamp:1700000000}});
  await f.run();
  assert.deepEqual(f.calls.map(c=>c.config.method),["GET","POST"]);
  assert.equal(new Set(f.calls.map(c=>c.path)).size,1);
  assert.equal(f.job(),null);
});
test("unexpected success and transient responses never fabricate delivery or delete queued ciphertext",async()=>{
  for(const response of [{status:201,data:{}},{status:200,data:{state:"sent",id:"12"}},{status:200,data:{state:"sent",id:"fake"}},{status:500},{status:429}]){
    const f=await fixture();f.setResponse(async()=>response);await f.run();
    assert.equal(f.outcomes.length,0);
    assert.equal(f.job().attempted,true);
    assert.equal(f.job().state,"queued");
  }
});
test("device review and permanent blocked/reply errors stop automatic retry",async()=>{
  const f=await fixture();
  f.setPrepare(async()=>{throw new core.OutboxReviewRequired("Devices changed");});
  await f.run();assert.equal(f.job().state,"review");assert.equal(f.calls.length,0);
  await f.run();assert.equal(f.prepares(),1);
  f.setPrepare(async(p,interactive)=>{assert.equal(interactive,true);return {envelope:{ct:"cipher"},payload:{...p,recipients:"new"}};});
  f.setResponse(async()=>({status:409,data:{code:"BLOCKED"}}));
  await f.run(true);assert.equal(f.job().state,"failed");assert.equal((await core.openOutbox(f.job(),f.key)).recipients,"new");
});
test("cancellation before attempt needs no request; ambiguous cancellation is a server barrier only",async()=>{
  const local=await fixture({state:"cancelling"});await local.run();
  assert.equal(local.calls.length,0);assert.equal(local.job(),null);
  const uncertain=await fixture({state:"cancelling",attempted:true});
  uncertain.setResponse(async()=>({status:0}));await uncertain.run();
  assert.equal(uncertain.job().state,"cancelling");assert.equal(uncertain.outcomes.length,0);
  uncertain.setResponse(async()=>({status:200,data:{state:"sent",id:"74",timestamp:1700000000}}));await uncertain.run();
  assert.deepEqual(uncertain.calls.map(c=>c.config.method),["DELETE","DELETE"]);
  assert.deepEqual(uncertain.outcomes,[{state:"sent",id:"74",timestamp:1700000000}]);
  const cancelled=await fixture({state:"cancelling",attempted:true});
  cancelled.setResponse(async()=>({status:200,data:{state:"cancelled"}}));await cancelled.run();
  assert.deepEqual(cancelled.outcomes,[{state:"cancelled"}]);
});
test("storage write failure and inactive account prevent network POST",async()=>{
  const failed=await fixture();failed.failUpdate();await assert.rejects(failed.run());assert.equal(failed.calls.length,0);
  const inactive=await fixture();inactive.deps.active=()=>false;await inactive.run();assert.equal(inactive.calls.length,0);
  const replaced=await fixture();replaced.setPrepare(async p=>{replaced.deps.active=()=>false;return {envelope:{ct:"cipher"},payload:p};});await replaced.run();assert.equal(replaced.calls.length,0);
});
test("FIFO within conversation, no bypass of failed or delayed item, other chats and cancellation can progress",()=>{
  const jobs=[{...base,id:"1",state:"review"},{...base,id:"2",created:1001},{...base,id:"3",chatId:"chat-b",created:1002}];
  assert.equal(core.oldestPerChat(jobs,10000).id,"3");
  assert.equal(core.oldestPerChat(jobs.slice(0,2),10000),undefined);
  assert.equal(core.oldestPerChat([{...jobs[0],state:"queued",nextTry:20000},jobs[1]],10000),undefined);
  assert.equal(core.oldestPerChat([jobs[0],{...jobs[1],state:"cancelling"},jobs[2]],10000).id,"2");
});

test("a device list kept from before is checked by the server and replaced once when it refuses",async()=>{
  const review={status:409,data:{code:"DEVICE_REVIEW"}}, sent={status:201,data:{state:"sent",id:"9",timestamp:1700000000}};
  const run=async(responses,prepare)=>{
    const f=await fixture();const asked=[];
    f.setResponse(async()=>responses.shift());
    f.deps.prepare=async(p,_i,fresh)=>{asked.push(fresh);return prepare?prepare(p,fresh):{envelope:{ct:fresh?"new":"old",v:1},payload:p,kept:!fresh};};
    await f.run();
    return {f,asked};
  };
  let r=await run([sent]);
  assert.deepEqual(r.asked,[false]);assert.equal(r.f.calls.length,1,"one request when nothing changed");
  r=await run([review,sent]);
  assert.deepEqual(r.asked,[false,true]);assert.equal(r.f.job(),null);
  assert.deepEqual(r.f.calls.map(c=>c.config.data.e2ee.ct),["old","new"]);
  assert.equal(new Set(r.f.calls.map(c=>c.path)).size,1,"the same operation, so never two messages");
  // Refused again, or with a list just fetched: the person looks at it, as before.
  r=await run([review,review]);assert.equal(r.f.job().state,"review");assert.equal(r.f.calls.length,2);
  r=await run([review],p=>({envelope:{ct:"x",v:1},payload:p}));assert.equal(r.f.job().state,"review");assert.equal(r.f.calls.length,1);
  // The new list has a device that wasn't approved.
  r=await run([review],(p,fresh)=>{if(fresh)throw new core.OutboxReviewRequired("Review");return {envelope:{ct:"old",v:1},payload:p,kept:true};});
  assert.equal(r.f.job().state,"review");assert.equal(r.f.calls.length,1);
  // Lost on the way: it may have arrived, so it is looked up first and not sent again here.
  r=await run([{status:0}]);assert.equal(r.f.calls.length,1);assert.equal(r.f.job().state,"queued");assert.equal(r.f.job().attempted,true);
});

async function device(userId,id){
  const enc=await crypto.subtle.generateKey({name:"ECDH",namedCurve:"P-256"},false,["deriveBits"]);
  const sig=await crypto.subtle.generateKey({name:"ECDSA",namedCurve:"P-256"},false,["sign","verify"]);
  return {local:{userId,deviceId:id,enc,sig},pub:{userId,id,enc:b64(await crypto.subtle.exportKey("raw",enc.publicKey)),sig:b64(await crypto.subtle.exportKey("raw",sig.publicKey))}};
}
test("the kept device list is used only while it is the approved one, for this account, on a server that checks it",async()=>{
  const {e2ee}=await server.ssrLoadModule("/src/lib/e2ee-client.ts");
  const {sendKept}=await server.ssrLoadModule("/src/lib/e2ee-send.ts");
  const a=await device("a","a-device"),b=await device("b","b-device"),c=await device("b","another-device");
  const storage=new Map(), priorStorage=globalThis.localStorage, priorWindow=globalThis.window, {userId,device:dev}=e2ee;
  Object.defineProperty(globalThis,"localStorage",{configurable:true,value:{getItem:k=>storage.get(k)??null,setItem:(k,v)=>storage.set(k,v)}});
  globalThis.window={confirm:()=>{throw Error("must not ask");},alert:()=>{throw Error("must not ask");}};
  e2ee.userId="a";e2ee.device=Promise.resolve(a.local);e2ee.resolveStarted();
  const list=(devices,more={})=>({encrypted:true,checksDevices:true,fetched:0,members:[{userId:"a",me:true},{userId:"b",me:false}],devices,...more});
  const approve=devices=>storage.set("bliss-devices:a:k",JSON.stringify(devices.map(d=>[d.userId,d.id,d.enc,d.sig].join(":")).sort()));
  try{
    const two=[a.pub,b.pub];
    assert.equal(await e2ee.encryptKept("k",{t:"Hi"}),null,"nothing kept");
    e2ee.kept.set("k",list(two));
    assert.equal(await e2ee.encryptKept("k",{t:"Hi"}),null,"never approved");
    approve(two);
    const env=await e2ee.encryptKept("k",{t:"Hi"});
    assert.equal((await decryptEnvelope("k",b.local,env,new Map(two.map(d=>[d.id,d])))).payload.t,"Hi");
    const queued=await e2ee.encryptOutbox("a","k",{...payload,recipients:storage.get("bliss-devices:a:k")},false);
    assert.equal(queued.kept,true);
    // Another device, a plain chat, an older server, this browser not in it: ask first.
    for(const keys of [list([...two,c.pub]),list(two,{encrypted:false}),list(two,{checksDevices:undefined}),list([b.pub])]){
      e2ee.kept.set("k",keys);assert.equal(await e2ee.encryptKept("k",{t:"Hi"}),null);
    }
    // A verified number that no longer fits is for the usual way to report.
    // (The check itself is replaced here: its thousands of hashes take a minute beside the dev server.)
    e2ee.kept.set("k",list(two));
    e2ee.checkRecipients=async(_chat,_keys,interactive)=>{assert.equal(interactive,false);throw new core.OutboxReviewRequired("Verified safety number changed");};
    assert.equal(await e2ee.encryptKept("k",{t:"Hi"}),null);delete e2ee.checkRecipients;

    const posted=[];const answer=r=>async env=>{posted.push(env);return r;};
    assert.equal((await sendKept("k",{t:"Hi"},answer({status:201}))).status,201);
    // May have arrived: not sent again.
    assert.equal((await sendKept("k",{t:"Hi"},answer({status:0}))).status,0);
    assert.equal(posted.length,2);
    assert.equal(await sendKept("k",{t:"Hi"},answer({status:409,data:{code:"DEVICES_CHANGED"}})),null);
    assert.equal(await sendKept("k",{t:"Hi"},answer({status:201})),null,"a refused list isn't used again");
    assert.equal(posted.length,3);
  }finally{
    e2ee.kept.clear();e2ee.userId=userId;e2ee.device=dev;
    if(priorStorage===undefined)delete globalThis.localStorage;else Object.defineProperty(globalThis,"localStorage",{configurable:true,value:priorStorage});
    if(priorWindow===undefined)delete globalThis.window;else globalThis.window=priorWindow;
  }
});
test("actual E2EE preparation rechecks exact recipients, pauses on change, and never returns plaintext",async()=>{
  const {e2ee}=await server.ssrLoadModule("/src/lib/e2ee-client.ts");
  const a=await device("a","a-device"),b=await device("b","b-device"),c=await device("b","another-device");
  const recipients=[a.pub,b.pub];
  e2ee.userId="a";e2ee.device=Promise.resolve(a.local);e2ee.resolveStarted();
  const storage=new Map();
  const priorStorage=globalThis.localStorage, priorWindow=globalThis.window;
  let confirmations=0;
  Object.defineProperty(globalThis,"localStorage",{configurable:true,value:{getItem:k=>storage.get(k)??null,setItem:(k,v)=>storage.set(k,v)}});
  globalThis.window={confirm:()=>{confirmations++;return true;},alert:()=>{throw Error("unexpected alert");}};
  try{
    const keys={encrypted:true,members:[{userId:"a",me:true},{userId:"b",me:false}],devices:recipients};
    e2ee.chatKeys=async()=>keys;
    const baseline=JSON.stringify(recipients.map(d=>[d.userId,d.id,d.enc,d.sig].join(":")).sort());
    storage.set("bliss-devices:a:chat-a",baseline);
    const result=await e2ee.encryptOutbox("a","chat-a",{...payload,recipients:baseline},false);
    const opened=await decryptEnvelope("chat-a",b.local,result.envelope,new Map(recipients.map(d=>[d.id,d])));
    assert.equal(opened.ok,true);assert.equal(opened.payload.t,payload.text);assert.deepEqual(opened.payload.x,payload.fx);
    keys.devices=[...recipients,c.pub];
    await assert.rejects(e2ee.encryptOutbox("a","chat-a",{...payload,recipients:baseline},false),core.OutboxReviewRequired);
    assert.equal(confirmations,0);
    const approved=await e2ee.encryptOutbox("a","chat-a",{...payload,recipients:baseline},true);
    assert.equal(approved.envelope.k.length,3);assert.ok(confirmations>=1);
    keys.encrypted=false;
    await assert.rejects(e2ee.encryptOutbox("a","chat-a",approved.payload,true),core.OutboxReviewRequired);
    await assert.rejects(e2ee.encryptOutbox("b","chat-a",payload,true),core.OutboxReviewRequired);
  }finally {
    if(priorStorage===undefined)delete globalThis.localStorage;else Object.defineProperty(globalThis,"localStorage",{configurable:true,value:priorStorage});
    if(priorWindow===undefined)delete globalThis.window;else globalThis.window=priorWindow;
  }
});
