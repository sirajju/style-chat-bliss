import { test } from "node:test";
import assert from "node:assert/strict";
import { chatDateLabel, intersectingDay, localDay, messageDay } from "../src/lib/chat-date.ts";

test("local calendar labels use real timestamp and calendar days, not elapsed hours",()=>{
  const now=new Date(2026,11,19,0,1);
  const yesterday=new Date(2026,11,18,23,59);
  const old=new Date(2026,11,17,12);
  assert.equal(messageDay(now.getTime()/1000),"2026-12-19");
  assert.equal(chatDateLabel(messageDay(now.getTime()/1000),now,"en-US"),"Today");
  assert.equal(chatDateLabel(messageDay(yesterday.getTime()/1000),now,"en-US"),"Yesterday");
  assert.equal(chatDateLabel(messageDay(old.getTime()/1000),now,"en-US"),"December 17");
  assert.match(chatDateLabel("2025-12-19",now,"en-US"),/2025/);
  const january=new Date(2027,0,1,1);
  assert.equal(chatDateLabel("2026-12-31",january,"en-US"),"Yesterday");
  assert.equal(localDay(january),"2027-01-01");
  for(const value of [undefined,null,0,-1,NaN,Infinity,"09:30"])assert.equal(messageDay(value),null);
});
test("first intersecting row follows viewport in both directions, ignores exact edges and gaps",()=>{
  const rows=[{day:"A",top:10,bottom:50},{day:"A",top:60,bottom:100},{day:"B",top:130,bottom:300},{day:"C",top:320,bottom:400}];
  const read=(top,bottom)=>intersectingDay(rows.length,i=>rows[i],top,bottom);
  assert.equal(read(20,180),"A");
  assert.equal(read(100,180),"B");
  assert.equal(read(299,350),"B");
  assert.equal(read(300,350),"C");
  assert.equal(read(100,130),null);
  assert.equal(read(400,450),null);
  assert.equal(read(-100,10),null);
  assert.equal(read(30,30),null);
  assert.equal(intersectingDay(0,()=>{throw Error("empty")},0,20),null);
});
