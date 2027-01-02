import {test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {compareIds,mapServerRow,syncProgress,progressPercent,blocksCatchUp,groupByChat,upsertRows,removeRows,mergeNewestPage,expiredIds,applyMessageEvent,parseSyncPage,applyReceipt,parseReceipt,eachLimited,BLOCKING_CATCH_UP} from "../src/lib/message-sync.ts";
import {generateStoreKey,sealRow,openRow} from "../src/lib/message-store.ts";

const row=(id,extra={})=>({id:String(id),text:"m"+id,timestamp:"",...extra});
const ids=list=>list.map(m=>m.id);

test("ids compare as integers, not text",()=>{
  assert.ok(compareIds("9","10")<0);
  assert.ok(compareIds("100","99")>0);
  assert.equal(compareIds("42","42"),0);
  assert.deepEqual(["10","9","100","1"].sort(compareIds),["1","9","10","100"]);
});

test("receipts move one's own ticks on and never back",()=>{
  const own=(id,status,extra={})=>row(id,{isOwn:true,status,...extra});
  const list=[own(1,"read"),own(2,"delivered"),row(3,{isOwn:false}),own(9,"sent"),own(10,"sent"),own(8,"sent",{deleted:true}),own("local","sent")];
  const {list:next,put}=applyReceipt(list,{chat:"c",delivered:"9",read:"2"});
  assert.deepEqual(next.map(m=>m.status),["read","read",undefined,"delivered","sent","sent","sent"]);
  assert.deepEqual(ids(put),["2","9"]);
  assert.equal(list[1].status,"delivered","the given rows stay as they are");
  assert.equal(applyReceipt(next,{chat:"c",delivered:"9",read:"2"}).list,next);
  assert.equal(applyReceipt(next,{chat:"c",delivered:"1",read:"0"}).list,next);
  assert.deepEqual(parseReceipt({chat:"c",delivered:"9",read:"0"}),{chat:"c",delivered:"9",read:"0"});
  for(const bad of [null,{},{chat:"c",delivered:"9"},{chat:"c",delivered:"x",read:"0"},{chat:"",delivered:"1",read:"1"}])assert.equal(parseReceipt(bad),null);
});

test("server rows keep the raw send time and get a display label",()=>{
  const m=mapServerRow({id:"1",text:"hi",timestamp:1700000000,chat:"c"},t=>"L"+t);
  assert.equal(m.sentAt,1700000000);
  assert.equal(m.timestamp,"L1700000000");
  assert.equal(m.chat,"c");
  assert.equal(mapServerRow({id:"2",timestamp:"10:00"},t=>t).sentAt,undefined);
});

test("progress is downloaded over downloaded plus remaining",()=>{
  assert.equal(syncProgress(0,0),1);
  assert.equal(syncProgress(0,1000),0);
  assert.equal(syncProgress(500,1500),0.25);
  assert.equal(syncProgress(500,-3),1);
  assert.equal(progressPercent(1,2),33);
  assert.equal(progressPercent(10,0),100);
});

test("a reload blocks only for a large catch-up",()=>{
  assert.equal(blocksCatchUp(10,0),false);
  assert.equal(blocksCatchUp(BLOCKING_CATCH_UP,0),false);
  assert.equal(blocksCatchUp(200,200),true);
});

test("synced rows group by chat in server order without the chat field",()=>{
  const groups=groupByChat([{id:"1",chat:"a"},{id:"3",chat:"a"},{id:"2",chat:"b"},{id:"4"}]);
  assert.deepEqual([...groups.keys()],["a","b"]);
  assert.deepEqual(groups.get("a"),[{id:"1"},{id:"3"}]);
});

test("upsert replaces by id and keeps id order",()=>{
  const list=[row(1),row(5),row(9)];
  assert.equal(upsertRows(list,[]),list);
  assert.deepEqual(ids(upsertRows(list,[row(10),row(11),row(10)])),["1","5","9","10","11"]);
  const merged=upsertRows(list,[row(5,{text:"edited"}),row(3)]);
  assert.deepEqual(ids(merged),["1","3","5","9"]);
  assert.equal(merged[2].text,"edited");
  assert.deepEqual(ids(removeRows(merged,["3","9"])),["1","5"]);
  assert.equal(removeRows(merged,["77"]),merged);
});

test("newest page merge keeps older history and live arrivals, drops rows the server hid",()=>{
  const local=[row(1),row(2),row(10),row(11),row(12),row(20)];
  // Page covers 10..12: 11 was hidden (deleted for me / expired); 12 was edited.
  const page=[row(10),row(12,{text:"edited"})];
  const {list,dropped}=mergeNewestPage(local,page,{complete:false,heldNewest:"12"});
  assert.deepEqual(dropped,["11"]);
  // 1 and 2 are older than the page; 20 arrived live after the request started.
  assert.deepEqual(ids(list),["1","2","10","12","20"]);
  assert.equal(list.find(m=>m.id==="12").text,"edited");
});

test("a page that reaches the chat start also drops older held rows (cleared chat)",()=>{
  const local=[row(1),row(2),row(10)];
  assert.deepEqual(ids(mergeNewestPage(local,[row(10)],{complete:true,heldNewest:"10"}).list),["10"]);
  assert.deepEqual(ids(mergeNewestPage(local,[],{complete:true,heldNewest:"10"}).list),[]);
  // Nothing held and nothing returned: nothing to drop.
  assert.deepEqual(mergeNewestPage([],[],{complete:true}).dropped,[]);
  // An incomplete empty page asserts nothing.
  assert.deepEqual(ids(mergeNewestPage(local,[],{complete:false,heldNewest:"10"}).list),["1","2","10"]);
});

test("rows newer than what was held when the request started survive the merge",()=>{
  const local=[row(5),row(6),row(7)];
  const {list}=mergeNewestPage(local,[row(5)],{complete:false,heldNewest:"5"});
  assert.deepEqual(ids(list),["5","6","7"]);
});

test("expired disappearing messages are found",()=>{
  assert.deepEqual(expiredIds([row(1,{expiresAt:100}),row(2,{expiresAt:300}),row(3)],200),["1"]);
});

test("live events update any held chat",()=>{
  const list=[row(1),row(2)];
  const added=applyMessageEvent(list,{op:"new",id:"3",message:row(3)});
  assert.deepEqual(ids(added.list),["1","2","3"]);
  assert.equal(added.put.id,"3");
  const edited=applyMessageEvent(list,{op:"edit",id:"1",message:row(1,{text:"x",edited:true})});
  assert.equal(edited.list[0].text,"x");
  const hidden=applyMessageEvent(list,{op:"hide",id:"2"});
  assert.deepEqual(ids(hidden.list),["1"]);
  assert.equal(hidden.drop,"2");
  assert.equal(applyMessageEvent(list,{op:"edit",id:"1"}),null);
  assert.equal(applyMessageEvent(list,{op:"edit",id:"1",message:row(9)}),null);
});

test("sync answers are validated",()=>{
  assert.equal(parseSyncPage(null),null);
  assert.equal(parseSyncPage({messages:[],next:"x",done:true}),null);
  const page=parseSyncPage({messages:[{id:"1",chat:"a"},{id:2,chat:"a"},{id:"3"}],next:"3",remaining:7,done:false});
  assert.deepEqual(page,{messages:[{id:"1",chat:"a"}],next:"3",remaining:7,done:false});
  assert.equal(parseSyncPage({messages:[],next:"0",done:true}).remaining,0);
});

test("limited concurrency runs every item",async()=>{
  let running=0,peak=0;const seen=[];
  await eachLimited([1,2,3,4,5,6,7],3,async n=>{running++;peak=Math.max(peak,running);await new Promise(r=>setTimeout(r,2));seen.push(n);running--;});
  assert.equal(peak,3);
  assert.deepEqual(seen.sort(),[1,2,3,4,5,6,7]);
});

test("stored rows are encrypted at rest and bound to their account, chat and id",async()=>{
  const key=await generateStoreKey();
  const message={id:"42",text:"secret words",timestamp:"10:00",sentAt:1};
  const sealed=await sealRow(key,"user-a",{chat:"c1",message});
  assert.ok(!JSON.stringify(sealed).includes("secret"));
  assert.deepEqual(await openRow(key,"user-a",sealed),{chat:"c1",message});
  await assert.rejects(openRow(key,"user-b",{...sealed,owner:"user-b"}));
  await assert.rejects(openRow(key,"user-a",{...sealed,chat:"c2"}));
  await assert.rejects(openRow(key,"user-a",{...sealed,id:"43"}));
  const raw=await sealRow(key,"user-a",{chat:"c1",message,raw:true});
  assert.equal((await openRow(key,"user-a",raw)).raw,true);
});

test("the app syncs on startup, keeps whole histories and never trims a left chat",()=>{
  const index=readFileSync(new URL("../src/pages/Index.tsx",import.meta.url),"utf8");
  assert.match(index,/"\/sync\/messages"/);
  assert.doesNotMatch(index,/slice\(-PAGE_SIZE\)/);
  assert.match(index,/mergeNewestPage\(/);
  const reset=readFileSync(new URL("../src/lib/account-reset.ts",import.meta.url),"utf8");
  assert.match(reset,/clearMessageStore\(owner\)/);
});
