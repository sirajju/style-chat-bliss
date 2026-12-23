import {test} from "node:test";
import assert from "node:assert/strict";
import {chatScrollPosition} from "../src/lib/chat-scroll.ts";

test("scroll jump is based on the available history without the transient control lane",()=>{
  const without=chatScrollPosition(1000,500,400);
  assert.deepEqual(without,{remaining:100,nearBottom:false,showLatest:true,atEnd:false});
  assert.deepEqual(chatScrollPosition(1000,500,351,49),without);
  const withLaneNearEnd=chatScrollPosition(1000,525,351,49);
  assert.deepEqual(withLaneNearEnd,{remaining:75,nearBottom:true,showLatest:false,atEnd:false});
  assert.deepEqual(chatScrollPosition(1000,525,400),withLaneNearEnd);
});
test("hysteresis prevents the appearance or removal of the lane from toggling again at fractional zoom",()=>{
  const atBoundary=chatScrollPosition(1000,504,400);
  assert.equal(atBoundary.showLatest,true);
  assert.equal(chatScrollPosition(1000,504,351,49.5).showLatest,true);
  assert.equal(chatScrollPosition(1000,505,351,49.5).showLatest,true);
  assert.equal(chatScrollPosition(1000,521,351,49.5).showLatest,false);
  assert.equal(chatScrollPosition(1000,521,400).showLatest,false);
  assert.equal(chatScrollPosition(1000,505,400).showLatest,false);
});
test("pinned to the end, overscroll and short histories never require jump",()=>{
  for(const args of [[1000,600,400,0],[1000,599.5,400,0],[1000,649,351,49],[400,0,400,0],[350,0,351,49]]){
    const result=chatScrollPosition(...args);
    assert.ok(result.nearBottom&&result.atEnd&&!result.showLatest,JSON.stringify(result));
  }
  assert.equal(chatScrollPosition(1000,598,400).atEnd,false);
});
test("resize while reading older history preserves the offset instead of claiming the end",()=>{
  const before=chatScrollPosition(1000,200,400);
  const after=chatScrollPosition(1200,200,300,49);
  assert.equal(before.atEnd,false);
  assert.equal(after.atEnd,false);
  assert.equal(after.showLatest,true);
});
