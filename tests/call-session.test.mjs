import test from "node:test";
import assert from "node:assert/strict";
import { createCallSession, CALL_RETURN_DELAY, CALL_FAILURE_RETURN_DELAY } from "../src/lib/call-session.ts";

const flush = async () => { for (let i=0; i<60; i++) await Promise.resolve(); };
function deferred() {
  let resolve, reject;
  const promise = new Promise((yes,no) => { resolve=yes; reject=no; });
  return {promise, resolve, reject};
}
class Clock {
  time = 1000; id = 0; tasks = new Map();
  now = () => this.time;
  timeout = (fn, ms) => this.add(fn,ms,0);
  interval = (fn, ms) => this.add(fn,ms,ms);
  clearTimeout = id => this.tasks.delete(id);
  clearInterval = this.clearTimeout;
  add(fn,ms,repeat) { const id=++this.id; this.tasks.set(id,{fn,next:this.time+ms,repeat}); return id; }
  async advance(ms) {
    const end=this.time+ms;
    for (;;) {
      const next=[...this.tasks.entries()].filter(([,t])=>t.next<=end).sort((a,b)=>a[1].next-b[1].next)[0];
      if(!next)break;
      const [id,t]=next; this.time=t.next;
      if(t.repeat)t.next+=t.repeat;else this.tasks.delete(id);
      t.fn(); await flush();
    }
    this.time=end; await flush();
  }
}
const makeMedia = () => {
  const track = { enabled:true, stops:0, stop(){this.stops++;} };
  const video = { enabled:true, stops:0, stop(){this.stops++;} };
  const media = { getTracks:()=>[track,video], getAudioTracks:()=>[track], getVideoTracks:()=>[video] };
  return { media, track, video };
};
function harness({role="caller", status="accepted", getMedia, id="call-1", relay, signalResponse, fetchCall, appearance="video"}={}) {
  const clock=new Clock(), media=makeMedia(), remote=makeMedia(), peers=[], requests=[], views=[], returned=[], localAttachments=[], remoteAttachments=[];
  const eventHandlers=new Map();
  const events={readyState:1,closed:0,addEventListener(kind,fn){eventHandlers.set(kind,fn);},close(){this.closed++;this.readyState=2;}};
  let serverStatus=status, incoming=[], keepalives=0, calls=0, mediaRequests=0;
  const call=()=>({id,chatId:"authorized-chat",caller:"1",callee:"2",callerName:"Alice",calleeName:"Bob",mode:appearance,status:serverStatus});
  const snapshot=()=>({call:call(),signals:incoming});
  const session=createCallSession({
    id,uid:role==="caller"?"1":"2",clock,events:()=>events,
    request:async(path,cfg={})=>{
      const kind=cfg.data?.kind;
      requests.push({path,kind,signal:cfg.signal});
      if(path==="/ice-servers")return relay ? relay.promise : {status:200,data:[]};
      if(!kind){calls++;return fetchCall ? fetchCall(snapshot,calls) : serverStatus==="expired"?{status:404,data:{}}:{status:200,data:snapshot()};}
      const custom=await signalResponse?.(kind,call);
      if(custom)return custom;
      if(kind==="end"||kind==="decline")serverStatus="ended";
      if(kind==="accept")serverStatus="accepted";
      return {status:200,data:call()};
    },
    getMedia:async constraints=>{mediaRequests++;assert.equal(constraints.audio,true);assert.equal(constraints.video,appearance==="video");return getMedia?getMedia.promise:media.media;},
    createPeer:()=>{
      const p={connectionState:"new",signalingState:"stable",iceGatheringState:"new",remoteDescription:null,closed:0,
        offers:[],answers:0,added:[],addTrack(t){this.added.push(t);},async createOffer(opts){this.offers.push(opts);return {type:"offer",sdp:"offer"};},
        async createAnswer(){this.answers++;return {type:"answer",sdp:"answer"};},async setLocalDescription(){},
        async setRemoteDescription(d){this.remoteDescription=d;},async addIceCandidate(){},
        close(){this.closed++;this.connectionState="closed";this.onconnectionstatechange?.();}
      };peers.push(p);return p;
    },
    local:s=>localAttachments.push(s), remote:s=>remoteAttachments.push(s),
    keepaliveEnd:()=>{keepalives++;},onView:v=>views.push(v),onReturn:chat=>returned.push(chat),
  });
  return {session,clock,media,remote,peers,requests,views,returned,events,localAttachments,remoteAttachments,
    get view(){return views.at(-1);},get keepalives(){return keepalives;},get mediaRequests(){return mediaRequests;},
    setStatus:s=>{serverStatus=s;},setSignals:s=>{incoming=s;},change:async()=>{eventHandlers.get("change")?.();await flush();},
    signals:kind=>requests.filter(x=>x.kind===kind).length,start:async()=>{session.start();await flush();}};
}

for(const role of ["caller","callee"]) {
  test(role+" remote end is terminal, releases both streams, and returns once",async()=>{
    const h=harness({role});
    await h.start();
    const p=h.peers[0];assert.ok(p);p.connectionState="connected";p.onconnectionstatechange();
    p.ontrack({streams:[h.remote.media],track:h.remote.track});
    const lateState=p.onconnectionstatechange;
    const lateIce=p.onicecandidate;
    assert.equal(h.view.connected,true);
    h.session.mute(true);h.session.camera(false);
    assert.equal(h.media.track.enabled,false);assert.equal(h.media.video.enabled,false);
    h.setStatus("ended");await h.change();
    assert.equal(h.view.phase,"terminal");
    assert.equal(h.view.status,"Call ended");assert.equal(h.view.connected,false);
    assert.equal(p.closed,1);assert.equal(h.media.track.stops,1);assert.equal(h.remote.track.stops,1);
    assert.equal(h.localAttachments.at(-1),null);assert.equal(h.remoteAttachments.at(-1),null);
    assert.equal(h.events.closed,1);
    p.connectionState="connected";lateState();lateIce({candidate:{toJSON:()=>({candidate:"late"})}});
    await h.change();assert.equal(h.view.status,"Call ended");
    await h.clock.advance(CALL_RETURN_DELAY-1);assert.deepEqual(h.returned,[]);
    await h.clock.advance(1);assert.deepEqual(h.returned,["authorized-chat"]);
    h.session.abandon();h.session.dispose();h.session.leave();
    await h.clock.advance(60_000);
    assert.equal(h.signals("end"),0);assert.equal(h.signals("ice"),0);assert.equal(h.keepalives,0);
    assert.equal(h.media.track.stops,1);assert.equal(h.returned.length,1);assert.equal(h.clock.tasks.size,0);
  });
}

test("expiry reconciles even without an SSE change and no extra hangup",async()=>{
  const h=harness({status:"ringing",appearance:"audio"});
  await h.start();assert.equal(h.view.status,"Calling…");assert.equal(h.mediaRequests,0);
  h.setStatus("expired");
  await h.clock.advance(15_000);assert.equal(h.view.status,"Call ended or expired");assert.equal(h.view.phase,"terminal");
  h.session.leave();await h.clock.advance(CALL_RETURN_DELAY+1);assert.deepEqual(h.returned,["authorized-chat"]);assert.equal(h.signals("end"),0);assert.equal(h.keepalives,0);
});

test("missing or unknown call returns to list safely",async()=>{
  for(const opts of [{id:""},{status:"expired"}]){
    const h=harness(opts);await h.start();
    assert.equal(h.view.phase,"terminal");await h.clock.advance(CALL_RETURN_DELAY);
    assert.deepEqual(h.returned,[undefined]);assert.equal(h.mediaRequests,0);assert.equal(h.keepalives,0);
    if(opts.id==="") assert.equal(h.requests.length,0);
  }
});

test("remote hangup during pending permission wins; late local stream is stopped without creating a peer",async()=>{
  const pending=deferred(), h=harness({getMedia:pending});
  await h.start();assert.equal(h.mediaRequests,1);assert.equal(h.peers.length,0);
  h.setStatus("ended");await h.change();assert.equal(h.view.phase,"terminal");
  await h.clock.advance(CALL_RETURN_DELAY);
  pending.resolve(h.media.media);await flush();
  assert.equal(h.media.track.stops,1);assert.equal(h.peers.length,0);assert.equal(h.signals("offer"),0);assert.equal(h.view.phase,"terminal");
});

test("end during ICE-server lookup stops media and ignores late relay response",async()=>{
  const relay=deferred(),h=harness({relay});
  await h.start();assert.equal(h.localAttachments.at(-1),h.media.media);assert.equal(h.peers.length,0);
  h.setStatus("ended");await h.change();
  assert.equal(h.media.track.stops,1);assert.equal(h.requests.find(x=>x.path==="/ice-servers").signal.aborted,true);
  relay.resolve({status:200,data:[]});await flush();
  assert.equal(h.peers.length,0);assert.equal(h.view.phase,"terminal");assert.equal(h.signals("offer"),0);
});

test("local end turns off media immediately, prevents duplicate actions, acknowledges then returns",async()=>{
  const ack=deferred(),h=harness({signalResponse:kind=>kind==="end"?ack.promise:null});
  await h.start();
  const ending=h.session.act("end");void h.session.act("end");await flush();
  assert.equal(h.view.phase,"ending");assert.equal(h.media.track.stops,1);assert.equal(h.peers[0].closed,1);
  assert.equal(h.signals("end"),1);assert.deepEqual(h.returned,[]);
  h.setStatus("ended");ack.resolve({status:200,data:{...h.view.call,status:"ended"}});await ending;await flush();
  assert.equal(h.view.phase,"terminal");h.session.leave();await h.clock.advance(CALL_RETURN_DELAY+1);
  assert.deepEqual(h.returned,["authorized-chat"]);h.session.abandon();assert.equal(h.keepalives,0);
});

test("decline sends decline (not end), accept retains existing signaling, and remote hangup wins",async()=>{
  const d=harness({role:"callee",status:"ringing",appearance:"audio"});await d.start();
  assert.equal(d.view.status,"Incoming call…");
  await d.session.act("decline");await flush();assert.equal(d.view.status,"Call declined");
  assert.equal(d.signals("decline"),1);assert.equal(d.signals("end"),0);assert.equal(d.mediaRequests,0);
  await d.clock.advance(CALL_RETURN_DELAY);assert.equal(d.returned.length,1);
  const a=harness({role:"callee",status:"ringing"});await a.start();
  a.setSignals([{seq:1,kind:"offer",data:{type:"offer",sdp:"remote"}}]);
  await a.session.act("accept");await flush();
  assert.equal(a.signals("accept"),1);assert.equal(a.signals("answer"),1);assert.equal(a.peers[0].answers,1);
  a.setStatus("ended");await a.change();assert.equal(a.view.phase,"terminal");
  await a.clock.advance(CALL_RETURN_DELAY);assert.equal(a.returned.length,1);
});

test("lost close acknowledgement keeps local media off, permits explicit retry, and does not claim ended",async()=>{
  let attempts=0;
  const h=harness({signalResponse:kind=>kind==="end"&&++attempts===1?{status:0,data:{}}:null});
  await h.start();await h.session.act("end");await flush();
  assert.equal(h.view.phase,"ending");assert.equal(h.view.pending,null);assert.match(h.view.status,/Could not confirm/);
  assert.equal(h.media.track.stops,1);assert.equal(h.peers[0].closed,1);
  await h.clock.advance(15_000);assert.deepEqual(h.returned,[]);assert.equal(h.mediaRequests,1);
  await h.session.retry();await flush();assert.equal(h.view.phase,"terminal");assert.equal(h.signals("end"),2);
  await h.clock.advance(CALL_RETURN_DELAY);assert.deepEqual(h.returned,["authorized-chat"]);
});

test("remote end can win while the local action acknowledgement is delayed",async()=>{
  const ack=deferred(),h=harness({signalResponse:kind=>kind==="end"?ack.promise:null});
  await h.start();const ending=h.session.act("end");await flush();
  h.setStatus("ended");await h.change();assert.equal(h.view.phase,"terminal");
  ack.resolve({status:500,data:{}});await ending;await flush();assert.equal(h.view.status,"Call ended");
  await h.clock.advance(CALL_RETURN_DELAY);assert.equal(h.returned.length,1);assert.equal(h.signals("end"),1);
});

test("permission failure terminates the server call, exposes reason, returns",async()=>{
  const permission=deferred(),h=harness({getMedia:permission});
  await h.start();permission.reject(Error("NotAllowedError"));await flush();
  assert.equal(h.view.phase,"terminal");assert.equal(h.view.status,"Call could not connect");
  assert.match(h.view.error,/Microphone or camera unavailable/);assert.equal(h.signals("end"),1);assert.equal(h.peers.length,0);
  await h.clock.advance(CALL_FAILURE_RETURN_DELAY);assert.equal(h.returned.length,1);
});

test("connection loss gets a recovery window, then cleans up and ends only if unrecovered",async()=>{
  const h=harness({role:"callee"});await h.start();const p=h.peers[0];
  p.connectionState="connected";p.onconnectionstatechange();
  p.connectionState="disconnected";p.onconnectionstatechange();
  await h.clock.advance(10_000);assert.equal(h.view.status,"Reconnecting…");assert.equal(h.signals("end"),0);
  p.connectionState="connected";p.onconnectionstatechange();
  await h.clock.advance(25_000);assert.equal(h.view.status,"Connected");assert.equal(h.signals("end"),0);
  p.connectionState="failed";p.onconnectionstatechange();
  await h.clock.advance(30_000);assert.equal(h.view.phase,"terminal");assert.equal(h.signals("end"),1);assert.equal(h.media.track.stops,1);
  await h.clock.advance(CALL_FAILURE_RETURN_DELAY);assert.equal(h.returned.length,1);
});

test("signaling uses bounded retries and a terminal 409 race does not send another hangup",async()=>{
  const h=harness({signalResponse:k=>k==="offer"?{status:503,data:{}}:null});await h.start();
  assert.equal(h.signals("offer"),1);await h.clock.advance(1500);
  assert.equal(h.signals("offer"),3);assert.equal(h.view.phase,"terminal");assert.equal(h.signals("end"),1);
  const race=deferred(),r=harness({signalResponse:k=>k==="offer"?race.promise:null});await r.start();
  r.setStatus("ended");race.resolve({status:409,data:{}});await flush();assert.equal(r.view.phase,"terminal");assert.equal(r.signals("end"),0);
});

test("rapid navigation disposes old resources and avoids late navigation or cross-call cleanup",async()=>{
  const permission=deferred(),old=harness({getMedia:permission,id:"old"});await old.start();
  old.session.dispose();old.session.abandon();old.session.abandon();
  const next=harness({id:"new"});await next.start();
  permission.resolve(old.media.media);await flush();
  assert.equal(old.media.track.stops,1);assert.equal(old.keepalives,1);assert.equal(old.peers.length,0);
  await old.clock.advance(60_000);assert.deepEqual(old.returned,[]);assert.equal(old.clock.tasks.size,0);
  assert.equal(next.peers[0].closed,0);assert.equal(next.media.track.stops,0);
  next.session.dispose();next.session.abandon();assert.equal(next.peers[0].closed,1);
});

test("navigation during a close in flight does not duplicate the explicit action",async()=>{
  const ack=deferred(),h=harness({signalResponse:k=>k==="end"?ack.promise:null});await h.start();
  const ending=h.session.act("end");await flush();h.session.dispose();h.session.abandon();
  ack.resolve({status:200,data:{...h.view.call,status:"ended"}});await ending;await flush();
  await h.clock.advance(60_000);assert.equal(h.keepalives,0);assert.equal(h.signals("end"),1);assert.deepEqual(h.returned,[]);
});

test("local hangup during permission prompt stops late media and returns once",async()=>{
  const permission=deferred(), h=harness({getMedia:permission});await h.start();
  await h.session.act("end");await flush();assert.equal(h.view.phase,"terminal");
  permission.resolve(h.media.media);await flush();assert.equal(h.media.track.stops,1);
  assert.equal(h.peers.length,0);assert.equal(h.signals("end"),1);assert.equal(h.signals("offer"),0);
  await h.clock.advance(CALL_RETURN_DELAY);assert.equal(h.returned.length,1);
});

test("transient call-service failures never masquerade as ended",async()=>{
  let offline=true;const h=harness({status:"ringing",fetchCall:snapshot=>offline?{status:503,data:{}}:{status:200,data:snapshot()}});
  await h.start();assert.equal(h.view.phase,"running");assert.match(h.view.error,/unavailable/);
  await h.clock.advance(30_000);assert.equal(h.returned.length,0);assert.equal(h.signals("end"),0);
  offline=false;await h.change();assert.equal(h.view.status,"Calling…");assert.equal(h.view.error,"");
  h.setStatus("ended");await h.change();assert.equal(h.view.phase,"terminal");
  await h.clock.advance(CALL_RETURN_DELAY);assert.equal(h.returned.length,1);
});

test("navigation with a failed in-flight close makes one idempotent fallback, no stale view",async()=>{
  const ack=deferred(),h=harness({signalResponse:k=>k==="end"?ack.promise:null});await h.start();
  const ending=h.session.act("end");await flush();h.session.dispose();h.session.abandon();
  assert.equal(h.keepalives,0);
  ack.resolve({status:0,data:{}});await ending;await flush();
  h.session.abandon();assert.equal(h.keepalives,1);assert.equal(h.signals("end"),1);
  await h.clock.advance(60_000);assert.deepEqual(h.returned,[]);assert.equal(h.media.track.stops,1);
});
