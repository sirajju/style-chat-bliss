import {test} from "node:test";
import assert from "node:assert/strict";
import {chatKeyboardViewport} from "../src/lib/chat-viewport.ts";
import {activePeerStatusCount,activeStatus} from "../src/lib/status-indicator.ts";

const metrics = {layoutHeight:800,visualHeight:800,offsetTop:0,scale:1,baselineHeight:800,touch:true,editable:true};
test("mobile viewport follows overlay and layout-resizing keyboards, not desktop zoom or toolbar movement",()=>{
  assert.equal(chatKeyboardViewport(metrics),null);
  assert.deepEqual(chatKeyboardViewport({...metrics,visualHeight:470,offsetTop:10}),{height:470,top:10});
  assert.deepEqual(chatKeyboardViewport({...metrics,layoutHeight:470,visualHeight:470}),{height:470,top:0});
  for (const override of [{touch:false,visualHeight:400},{editable:false,visualHeight:400},{scale:1.75,visualHeight:400},{visualHeight:735}])
    assert.equal(chatKeyboardViewport({...metrics,...override}),null);
});
test("status indicator counts only distinct currently active authorized peers, not own or expired updates",()=>{
  const now=1_800_000_000;
  const items=[{author:"a",created:now-5,own:false},{author:"a",created:now-7,own:false},
    {author:"b",created:now-86400,own:false},{author:"self",created:now-2,own:true},
    {author:"c",created:now-10,own:false}, null, {author:"d",created:"not a timestamp",own:false}];
  assert.equal(activePeerStatusCount(items,now),2);
  assert.equal(activePeerStatusCount(items,now+86400),0);
  assert.equal(activeStatus({author:"c",created:now,own:undefined},now),false);
});

test("keyboard viewport remains active when a picker temporarily receives focus",()=>{
  assert.deepEqual(chatKeyboardViewport({...metrics,visualHeight:420,editable:false,previouslyOpen:true}),{height:420,top:0});
  assert.deepEqual(chatKeyboardViewport({...metrics,layoutHeight:420,visualHeight:420,editable:false,previouslyOpen:true}),{height:420,top:0});
  assert.equal(chatKeyboardViewport({...metrics,editable:false,previouslyOpen:true}),null);
  assert.equal(chatKeyboardViewport({...metrics,visualHeight:420,editable:false,previouslyOpen:true,scale:1.5}),null);
});
