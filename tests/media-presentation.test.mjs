import {test} from "node:test";
import assert from "node:assert/strict";
import {galleryPreviewPlan, mediaLoadPhase} from "../src/lib/media-presentation.ts";
import {fileURLToPath} from "node:url";
import React from "react";
import {renderToStaticMarkup} from "react-dom/server";
import {createServer} from "vite";

test("media readiness distinguishes preparing, absent, decoding, failed and stale sources", () => {
  const decoded = {source:"blob:old",phase:"ready"};
  assert.equal(mediaLoadPhase("",decoded),"loading");
  assert.equal(mediaLoadPhase(null,decoded),"error");
  assert.equal(mediaLoadPhase("",decoded,false),"no-preview");
  assert.equal(mediaLoadPhase("blob:new",decoded),"loading");
  assert.equal(mediaLoadPhase("blob:old",decoded),"ready");
  assert.equal(mediaLoadPhase("blob:old",{...decoded,phase:"error"}),"error");
});
test("only eligible visual media can request thumbnails or contact photo fallback", () => {
  const photo={name:"photo",inline:true,mime:"image/png",size:1};
  const video={...photo,mime:"video/webm",width:300,height:200};
  const plan=(a,allow=false)=>galleryPreviewPlan(a,allow);
  assert.deepEqual(plan(photo,true),{enabled:true,thumb:false,video:false});
  assert.deepEqual(plan(photo),{enabled:false,thumb:false,video:false});
  assert.deepEqual(plan({...photo,thumb:true}),{enabled:true,thumb:true,video:false});
  for (const allow of [true,false]) {
    assert.deepEqual(plan(video,allow),{enabled:false,thumb:false,video:true});
    assert.deepEqual(plan({...video,thumb:true},allow),{enabled:true,thumb:true,video:true});
    for (const a of [undefined,{...photo,viewOnce:true,thumb:true},{...video,viewOnce:true},
      {...photo,kind:"sticker",thumb:true},{...video,kind:"gif",thumb:true},{...photo,inline:false},
      {...photo,mime:"application/pdf"},{...video,mime:"audio/wav"}])
      assert.equal(plan(a,allow).enabled,false);
  }
});
test("actual media markup reserves neutral surfaces, hides undecoded content, and exposes failure and no-preview states", async t => {
  const server=await createServer({root:fileURLToPath(new URL("..",import.meta.url)),mode:"test",
    server:{middlewareMode:true,hmr:false,watch:null},appType:"custom"});
  t.after(()=>server.close());
  const {LoadingMediaImage}=await server.ssrLoadModule("/src/components/media/LoadingMediaImage.tsx");
  const {TrackedVideo}=await server.ssrLoadModule("/src/components/media/TrackedVideo.tsx");
  const image=props=>renderToStaticMarkup(React.createElement(LoadingMediaImage,{alt:"Fixture",...props}));
  for(const [src,expected,phase] of [["",true,"loading"],[null,true,"error"],["",false,"no-preview"]]){
    const output=image({src,expected,thumbnailOnly:true});
    assert.match(output,new RegExp('data-media-thumbnail-state="'+phase+'"'));
    assert.match(output,/bg-muted/);
    assert.doesNotMatch(output,/<img/);
  }
  const layered=image({src:"blob:full",preview:"data:image/png;base64,AAAA",poster:"blob:poster",surface:"viewer"});
  assert.match(layered,/bg-zinc-900/);
  assert.match(layered,/data-media-load-state="loading"/);
  assert.match(layered,/src="blob:poster"/);
  assert.match(layered,/src="blob:full"[^>]+opacity-0/);
  const video=renderToStaticMarkup(React.createElement(TrackedVideo,{src:"blob:video",poster:"blob:poster",name:"Example video",surface:"theme"}));
  assert.match(video,/data-media-loading-surface/);
  assert.match(video,/<video[^>]+opacity-0/);
  assert.match(video,/src="blob:poster"/);
  assert.match(video,/Loading video/);
});
