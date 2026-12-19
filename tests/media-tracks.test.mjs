import {test} from "node:test";
import assert from "node:assert/strict";
import {mediaKind,isVisual} from "../src/lib/media.ts";
test("WebM voice notes and video tracks render differently",()=>{
 const attachment={inline:true,mime:"video/webm",width:640};
 assert.equal(mediaKind(attachment),"video");
 assert.equal(isVisual({attachment}),true);
 assert.equal(mediaKind({...attachment,width:undefined}),"audio");
 assert.equal(mediaKind({...attachment,mime:"text/html"}),"document");
});
