import {test} from "node:test";
import assert from "node:assert/strict";
import {mediaKind,decodeWaveform,formatDuration} from "../src/lib/media.ts";
test("voice notes and waveform rendering",()=>{
 for(const mime of ["video/webm","audio/webm","application/ogg","audio/ogg","audio/mp4"]){
   assert.equal(mediaKind({mime,inline:true}),"audio");
   assert.equal(mediaKind({mime,inline:false}),"document");
 }
 assert.deepEqual(decodeWaveform("AP8"),[0,1]);
 assert.deepEqual(decodeWaveform("!?"),[]);
 assert.equal(formatDuration(61000),"1:01");
});
