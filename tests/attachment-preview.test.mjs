import {test} from "node:test";
import assert from "node:assert/strict";
import {isVisual,mediaKind} from "../src/lib/media.ts";
test("only inline images can join an album",()=>{
 const attachment={mime:"image/png",inline:true};
 assert.equal(isVisual({attachment}),true);
 assert.equal(isVisual({attachment,deleted:true}),false);
 assert.equal(isVisual({attachment:{...attachment,viewOnce:true}}),false);
 assert.equal(isVisual({attachment:{...attachment,kind:"sticker"}}),false);
 assert.equal(mediaKind({...attachment,inline:false}),"document");
});
