import {test} from "node:test";
import assert from "node:assert/strict";
import {inspectRaster} from "../src/lib/attachment-preview.mjs";
function png(w,h,animated=false) {
 const b=new Uint8Array(animated?69:57),v=new DataView(b.buffer);
 b.set([137,80,78,71,13,10,26,10]);v.setUint32(8,13);v.setUint32(12,0x49484452);v.setUint32(16,w);v.setUint32(20,h);
 let pos=33;if(animated){v.setUint32(pos+4,0x6163544c);pos+=12;}v.setUint32(pos+4,0x49444154);v.setUint32(pos+16,0x49454e44);return b;
}
function jpg(w,h) {const b=new Uint8Array(24);b.set([255,216,255,192,0,11,8,h>>8,h&255,w>>8,w&255]);b.set([255,217],22);return b;}
const cases=[["png",png(640,480),"image/png"],["oversized png",png(5000,1),null],["pixel cap",png(4096,4096),null],["animated png",png(640,480,true),null],["truncated png",png(640,480).slice(0,-1),null],["jpeg",jpg(640,480),"image/jpeg"],["oversized jpeg",jpg(8192,480),null],["svg text",new Uint8Array(100).fill(60),null],["encoded size",new Uint8Array(2*1024*1024+1),null]];
for(const [name,bytes,want] of cases) test(name,()=>assert.equal(inspectRaster(bytes),want));
