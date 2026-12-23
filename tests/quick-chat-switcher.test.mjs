import {test} from "node:test";
import assert from "node:assert/strict";
import {findQuickChats,normalizeChatName,resolveQuickChatIndex,moveQuickChatIndex,isQuickChatShortcut} from "../src/lib/quick-chat-switcher.ts";

const chats=[
  {id:"a",name:"  José  Pereira ",lastMessage:"Secret phrase",pinned:true},
  {id:"b",name:"Joana Silva"},
  {id:"c",name:"Pereira José",archived:true,markedUnread:true},
  {id:"d",name:"Archived José",archived:true},
  {id:"e",name:"José"},
  {id:"f",name:"Joana Silva",blocked:true},
];
const ids=list=>list.map(c=>c.id);
test("search folds accents and whitespace, ranking exact then prefix then partial matches",()=>{
  assert.equal(normalizeChatName("  JOSÉ\t Pereira  "),"jose pereira");
  assert.deepEqual(ids(findQuickChats(chats,"JOSÉ")),["e","a","c","d"]);
  assert.deepEqual(ids(findQuickChats(chats,"Jose Pereira")),["a","c"]);
  assert.deepEqual(ids(findQuickChats(chats,"pereira jose")),["c","a"]);
});
test("empty query preserves active order followed by archived rows without mutating conversation state",()=>{
  const before=structuredClone(chats);
  assert.deepEqual(ids(findQuickChats(chats,"  ")),["a","b","e","f","c","d"]);
  assert.deepEqual(chats,before);
  assert.equal(findQuickChats(chats,"Pereira")[0],chats[2]);
  assert.deepEqual(ids(findQuickChats(chats,"Joana Silva")),["b","f"]);
});
test("only conversation name matches; no message or hidden contact metadata exposed",()=>{
  assert.deepEqual(findQuickChats(chats,"Secret phrase"),[]);
  assert.deepEqual(findQuickChats(chats,"missing"),[]);
  assert.deepEqual(findQuickChats([{id:"x",name:"Other",email:"private@example.invalid"}],"private@example.invalid"),[]);
});
test("selected identity survives reordering and safely resolves when removed or empty",()=>{
  assert.equal(resolveQuickChatIndex(chats,"c"),2);
  assert.equal(resolveQuickChatIndex([chats[2],chats[0]],"c"),0);
  assert.equal(resolveQuickChatIndex([chats[0]],"c"),0);
  assert.equal(resolveQuickChatIndex([],null),-1);
  assert.equal(moveQuickChatIndex(0,3,-1),0);
  assert.equal(moveQuickChatIndex(0,3,1),1);
  assert.equal(moveQuickChatIndex(2,3,1),2);
  assert.equal(moveQuickChatIndex(-1,0,1),-1);
});
test("shortcut supports Ctrl and Command but respects other modifiers, repeat, IME and consumed events",()=>{
  const event={key:"k",ctrlKey:true,metaKey:false,shiftKey:false,altKey:false,repeat:false,isComposing:false,defaultPrevented:false};
  assert.equal(isQuickChatShortcut(event),true);
  assert.equal(isQuickChatShortcut({...event,ctrlKey:false,metaKey:true,key:"K"}),true);
  for(const extra of [{ctrlKey:false},{key:"x"},{altKey:true},{shiftKey:true},{repeat:true},{isComposing:true},{defaultPrevented:true}])
    assert.equal(isQuickChatShortcut({...event,...extra}),false);
});

test("self-chat is searchable by profile name and You / Message yourself aliases", () => {
  const rows = [{id:"self-1",name:"Own profile",self:true},{id:"2",name:"Other contact"}];
  for (const query of ["own profile","you","message yourself"]) {
    assert.deepEqual(findQuickChats(rows,query).map(row=>row.id),["self-1"]);
  }
});
