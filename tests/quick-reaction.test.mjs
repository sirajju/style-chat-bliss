import {test} from "node:test";
import assert from "node:assert/strict";
import {DoubleTapReaction, DEFAULT_QUICK_REACTION, REACTION_CHOICES, normalizeQuickReaction, readQuickReaction,
  saveQuickReaction, quickReactionStorageKey, quickReactionValue, quickReactEligible, reactionChoices} from "../src/lib/quick-reaction.ts";
import {applyReaction} from "../src/lib/reactions.ts";

const point=(message,time,x=100,y=100,pointer=1)=>({message,time,x,y,pointer});
const tap=(g,message,time,x=100,y=100,pointer=1,duration=40)=>{
  g.down(point(message,time,x,y,pointer));
  return g.up(point(message,time+duration,x,y,pointer));
};
test("two quick stationary taps on the same message emit once; a third starts a new pair",()=>{
  const g=new DoubleTapReaction();
  assert.equal(tap(g,"a",0),null);
  assert.equal(tap(g,"a",170,103,110,2),"a");
  assert.equal(tap(g,"a",260),null);
  assert.equal(tap(g,"a",390),"a");
});
test("no cross-message, far-apart or slow double tap",()=>{
  const g=new DoubleTapReaction();
  assert.equal(tap(g,"a",0),null);
  assert.equal(tap(g,"b",160),null);
  assert.equal(tap(g,"a",260),null);
  assert.equal(tap(g,"a",380,135),null);
  assert.equal(tap(g,"a",800,135),null);
  assert.equal(tap(g,"a",910,135),"a");
});
test("swipe, vertical movement, long press, cancellation, different pointer and release target all invalidate the pair",()=>{
  for(const invalidate of [
    g=>{g.down(point("a",100));g.move(1,160,100);g.up(point("a",140));},
    g=>{g.down(point("a",100));g.move(1,100,145);g.up(point("a",140));},
    g=>{g.cancel();},
    g=>{g.down(point("a",100));g.up(point("a",140,100,100,2));},
    g=>{g.down(point("a",100));g.up(point("b",140));},
    g=>{g.down(point("a",100));g.up(point("a",140,115));},
  ]){
    const g=new DoubleTapReaction();
    assert.equal(tap(g,"a",0),null);
    invalidate(g);
    assert.equal(tap(g,"a",180),null);
  }
  const g=new DoubleTapReaction();
  tap(g,"a",0);g.cancel();assert.equal(tap(g,"a",150),null);
  g.cancel();assert.equal(tap(g,"a",0,100,100,1,480),null);assert.equal(tap(g,"a",510),null);
});
test("reaction shortcut uses existing replacement/removal rules and never changes other people's reactions",()=>{
  const others=[{emoji:"🔥",count:2,users:["A","B"]}];
  const initial=applyReaction(others,"👍");
  assert.equal(quickReactionValue(initial,"🔥"),"🔥");
  const changed=applyReaction(initial,quickReactionValue(initial,"🔥"));
  assert.deepEqual(changed,[{emoji:"🔥",count:3,mine:true,users:["You","A","B"]}]);
  assert.equal(quickReactionValue(changed,"🔥"),"");
  assert.deepEqual(applyReaction(changed,""),[{emoji:"🔥",count:2,mine:false,users:["A","B"]}]);
});
test("exclude non-text, system, deleted, unavailable, attachment, card, and view-once content",()=>{
  assert.equal(quickReactEligible({text:"Hi"}),true);
  for(const m of [{text:""},{text:"   "},{text:"deleted",deleted:true},{text:"call",system:"call:x"},
    {text:"encrypted",e2eeError:true},{text:"photo",attachment:{}},{text:"once",attachment:{viewOnce:true}},{text:"card",card:{}}])
    assert.equal(quickReactEligible(m),false);
});
test("favourite preference validates existing emoji and stays scoped to the authenticated account or preview",()=>{
  const data=new Map(),storage={getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v)};
  saveQuickReaction("account-a",{enabled:false,emoji:"🔥"},storage);
  saveQuickReaction(null,{enabled:true,emoji:"😂"},storage);
  assert.deepEqual(readQuickReaction("account-a",storage),{enabled:false,emoji:"🔥"});
  assert.deepEqual(readQuickReaction("account-b",storage),DEFAULT_QUICK_REACTION);
  assert.deepEqual(readQuickReaction(null,storage),{enabled:true,emoji:"😂"});
  data.set(quickReactionStorageKey("account-a"),"{bad JSON");
  assert.deepEqual(readQuickReaction("account-a",storage),DEFAULT_QUICK_REACTION);
  assert.deepEqual(normalizeQuickReaction({enabled:false,emoji:"sticker:abc"}),{enabled:false,emoji:"❤️"});
  assert.deepEqual(readQuickReaction("x",{getItem(){throw Error("blocked");}}),DEFAULT_QUICK_REACTION);
  assert.doesNotThrow(()=>saveQuickReaction("x",DEFAULT_QUICK_REACTION,{setItem(){throw Error("blocked");}}));
});
test("keyboard picker promotes the favourite while keeping every emoji and avoiding duplicates",()=>{
  for(const emoji of REACTION_CHOICES){
    const {quick,more}=reactionChoices(emoji);
    assert.equal(quick[0],emoji);
    assert.equal(quick.length,6);
    assert.equal(quick.length+more.length,REACTION_CHOICES.length);
    assert.deepEqual(new Set([...quick,...more]),new Set(REACTION_CHOICES));
  }
});
