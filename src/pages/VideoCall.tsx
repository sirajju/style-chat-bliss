import {useEffect,useRef,useState} from "react";
import {useNavigate,useSearchParams} from "react-router-dom";
import {Mic,MicOff,Video,VideoOff,Phone} from "lucide-react";
import {Button} from "@/components/ui/button";
import {Avatar,AvatarFallback} from "@/components/ui/avatar";
import {useAxios} from "@/hooks/use-axios";

type Call={id:string;caller:string;callee:string;callerName:string;calleeName:string;mode:"audio"|"video";status:string};
type Signal={seq:number;kind:string;data:RTCSessionDescriptionInit|RTCIceCandidateInit};
export default function VideoCall(){
 const [params]=useSearchParams(),id=params.get("id")||"",fallbackName=params.get("contact")||"Contact";
 const navigate=useNavigate(),{fetch}=useAxios();
 const [call,setCall]=useState<Call|null>(null),[uid,setUid]=useState(""),[status,setStatus]=useState("Connecting to signaling…"),[error,setError]=useState(""),[muted,setMuted]=useState(false),[camera,setCamera]=useState(true),[connected,setConnected]=useState(false),[seconds,setSeconds]=useState(0);
 const local=useRef<HTMLVideoElement>(null),remote=useRef<HTMLVideoElement>(null),media=useRef<MediaStream|null>(null),pc=useRef<RTCPeerConnection|null>(null),action=useRef(false);
 const name=call&&uid?(call.caller===uid?call.calleeName:call.callerName)||fallbackName:fallbackName;
 const endpoint="/calls/"+encodeURIComponent(id);
 const closed=useRef(false);
 const active=useRef(false);
 const cleanupTimer=useRef<number|null>(null);
 const signal=async(kind:string,data?:unknown)=>{const result=await fetch(endpoint+"/signals",{method:"POST",data:{kind,...(data?{data}:{})}});if(result.status!==200)throw Error("Signaling failed: "+kind);};
 useEffect(()=>{
  if(!id){setError("No call selected.");return;}
  if(cleanupTimer.current!==null){window.clearTimeout(cleanupTimer.current);cleanupTimer.current=null;}
  closed.current=false;active.current=false;
  let stopped=false,running=false,queued=false,terminal=false,last=0,offered=false;const candidates:RTCIceCandidateInit[]=[];
  let queue=Promise.resolve(),failed=false;
  let restartCount=0, disconnectedAt=0, awaitingAnswer=false;
  let restartTimer:number|undefined;
  const clearRestart=()=>{if(restartTimer!==undefined){window.clearTimeout(restartTimer);restartTimer=undefined;}};
  const send=(kind:string,data?:unknown)=>{
   const job=queue.then(async()=>{
    if(stopped||terminal||failed)throw Error("Signaling closed");
    for(let attempt=0;attempt<3;attempt++){
     if(stopped||terminal)throw Error("Call closed");
     const result=await fetch(endpoint+"/signals",{method:"POST",data:{kind,data},timeout:5000});
     if(result.status===200)return;
     if(result.status!==0&&result.status<500)throw Error("Signaling rejected: "+kind);
     if(attempt<2)await new Promise(resolve=>window.setTimeout(resolve,500*(attempt+1)));
    }
    throw Error("Signaling unavailable: "+kind);
   });
   queue=job.catch(e=>{if(!stopped&&!terminal){failed=true;setError(String(e));setStatus("Signaling failed — end call and retry");}});
   return job;
  };
  const setup=async(c:Call)=>{
   if(pc.current)return pc.current;
   setStatus("Connecting media…");
   if(!navigator.mediaDevices?.getUserMedia)throw Error("Camera and microphone require HTTPS or localhost.");
   const stream=await navigator.mediaDevices.getUserMedia({audio:true,video:c.mode==="video"});
   if(stopped){stream.getTracks().forEach(t=>t.stop());throw Error("Call closed");}
   media.current=stream;if(local.current)local.current.srcObject=stream;
   const iceServers:RTCIceServer[]=import.meta.env.VITE_STUN_URL?[{urls:import.meta.env.VITE_STUN_URL}]:[];
   const relay=await fetch("/ice-servers",{timeout:5000});
   if(stopped)throw Error("Call closed");
   if(relay.status===200&&Array.isArray(relay.data))iceServers.push(...relay.data);
   const peer=new RTCPeerConnection({iceServers});pc.current=peer;
   stream.getTracks().forEach(t=>peer.addTrack(t,stream));
   peer.ontrack=e=>{if(remote.current)remote.current.srcObject=e.streams[0]||new MediaStream([e.track]);};
   let foundCandidate=false;
   peer.onicegatheringstatechange=()=>{
     if (!stopped && !terminal && !foundCandidate && peer.iceGatheringState==="complete") {
       setStatus("No media connection available");
       setError("Check your network and TURN relay, then end the call and retry.");
     }
   };
   peer.onicecandidate=e=>{if(e.candidate){foundCandidate=true;void send("ice",e.candidate.toJSON()).catch(()=>{});}};
   peer.onconnectionstatechange=()=>{
    if(stopped||terminal||failed)return;
    const state=peer.connectionState;
    setConnected(state==="connected");
    if(state==="connected"){disconnectedAt=0;clearRestart();setError("");setStatus("Connected");return;}
    if(state==="failed"||state==="disconnected"){
     if(!disconnectedAt)disconnectedAt=Date.now();
     setStatus("Reconnecting…");
     if(c.caller===me&&restartTimer===undefined)restartTimer=window.setTimeout(()=>{restartTimer=undefined;void tick();},state==="failed"?0:5000);
    }else setStatus("Connecting media…");
   };
   return peer;
  };
  let me="";
  const tick=async()=>{
   if(stopped||terminal||failed)return;if(running){queued=true;return;}running=true;
   try{
    if(!me){const session=await fetch("/auth/get-session");if(session.status!==200)throw Error("Session unavailable");me=session.data.id;if(!stopped)setUid(me);}
    const result=await fetch(endpoint);if(stopped)return;
    if(result.status===404){terminal=true;closed.current=true;active.current=false;setStatus("Call ended or expired");setConnected(false);pc.current?.close();media.current?.getTracks().forEach(t=>t.stop());return;}
    if(result.status!==200)throw Error("Call service unavailable");
    const c:Call=result.data.call;setCall(c);active.current=c.status!=="ended";
    if(c.status==="ended"){terminal=true;closed.current=true;setStatus("Call ended");setConnected(false);pc.current?.close();media.current?.getTracks().forEach(t=>t.stop());return;}
    if(c.status==="ringing"){setStatus(c.callee===me?"Incoming call…":"Calling…");return;}
    const peer=await setup(c);if(stopped)return;
    if(c.caller===me&&!offered){const offer=await peer.createOffer();await peer.setLocalDescription(offer);await send("offer",offer);offered=true;awaitingAnswer=true;}
    for(const s of result.data.signals as Signal[]){
     if(s.seq<=last)continue;
     if(s.kind==="offer"||s.kind==="answer"){await peer.setRemoteDescription(s.data as RTCSessionDescriptionInit);for(const ice of candidates.splice(0))await peer.addIceCandidate(ice);if(s.kind==="offer"){const answer=await peer.createAnswer();await peer.setLocalDescription(answer);await send("answer",answer);}}
     else if(s.kind==="ice"){if(peer.remoteDescription)await peer.addIceCandidate(s.data as RTCIceCandidateInit);else candidates.push(s.data as RTCIceCandidateInit);}
     last=s.seq;
     if(s.kind==="answer")awaitingAnswer=false;
    }
    if(c.caller===me&&offered&&!awaitingAnswer&&peer.signalingState==="stable"&&disconnectedAt&&(peer.connectionState==="failed"||Date.now()-disconnectedAt>=5000)){
     if(restartCount>=2){setStatus("Connection failed — end call and retry");return;}
     restartCount++;disconnectedAt=Date.now();
     const offer=await peer.createOffer({iceRestart:true});await peer.setLocalDescription(offer);await send("offer",offer);awaitingAnswer=true;
    }
   }catch(e){if(!stopped)setError(e instanceof Error?e.message:String(e));}finally{running=false;if(queued&&!stopped&&!terminal){queued=false;void tick();}}
  };
  const base=(import.meta.env.VITE_API_BASE_URL || "/api").replace(/\/$/,"");
  const stream=new EventSource(base+"/events",{withCredentials:true});
  stream.addEventListener("change",tick);stream.addEventListener("open",tick);
  const timer=window.setInterval(()=>{if(stream.readyState!==EventSource.OPEN)void tick();},1000);
  // A slow reconciliation also detects server-side expiry, which does not emit an event.
  const reconcile=window.setInterval(tick,15000);
  const endOnLeave=()=>{if(!active.current||closed.current)return;closed.current=true;active.current=false;void window.fetch(base+endpoint+"/signals",{method:"POST",credentials:"include",headers:{"Content-Type":"application/json"},body:JSON.stringify({kind:"end"}),keepalive:true}).catch(()=>{});};
  const onPageHide=(event:PageTransitionEvent)=>{if(!event.persisted)endOnLeave();};
  window.addEventListener("pagehide",onPageHide);
  void tick();
  return()=>{window.removeEventListener("pagehide",onPageHide);cleanupTimer.current=window.setTimeout(endOnLeave,0);stopped=true;clearRestart();stream.close();window.clearInterval(reconcile);window.clearInterval(timer);pc.current?.close();pc.current=null;media.current?.getTracks().forEach(t=>t.stop());media.current=null;};
 },[id,fetch]);
 useEffect(()=>{if(!connected)return;const t=window.setInterval(()=>setSeconds(s=>s+1),1000);return()=>window.clearInterval(t);},[connected]);
 const act=async(kind:string,leave=false)=>{if(action.current)return;action.current=true;try{await signal(kind);if(leave){closed.current=true;active.current=false;navigate("/chat");}}catch(e){setError(String(e));}finally{action.current=false;}};
 const incoming=call?.status==="ringing"&&call.callee===uid;
 return <div className="h-[100dvh] overflow-hidden relative bg-gradient-to-br from-gray-900 via-gray-800 to-black text-white flex flex-col items-center justify-between p-4 sm:p-8">
 <video ref={remote} autoPlay playsInline className="absolute inset-0 w-full h-full object-contain"/>
 <div className="relative z-10 text-center mt-8 bg-black/30 rounded-2xl p-4"><Avatar className="w-20 h-20 mx-auto border-4 border-white/20"><AvatarFallback>{name.slice(0,2).toUpperCase()}</AvatarFallback></Avatar><h1 className="text-2xl font-semibold mt-3">{name}</h1><p role="status">{status}{connected?" · "+Math.floor(seconds/60)+":"+String(seconds%60).padStart(2,"0"):""}</p>{error&&<p role="alert" className="text-red-200 max-w-sm">{error}</p>}</div>
 <video ref={local} muted autoPlay playsInline className={"absolute top-4 right-4 w-24 sm:w-40 aspect-[3/4] object-cover rounded-2xl border-2 border-white/20 "+(call?.mode==="video"&&camera?"":"hidden")}/>
 <div className="relative z-20 flex flex-wrap justify-center gap-3 pb-[env(safe-area-inset-bottom)]">
 {incoming?<><Button aria-label="Decline call" onClick={()=>void act("decline",true)} className="rounded-full bg-red-600 h-14 w-14"><Phone className="rotate-135"/></Button><Button aria-label="Accept call" onClick={()=>void act("accept")} className="rounded-full bg-emerald-600 h-14 w-14"><Phone/></Button></>:<>
 <Button aria-label="Toggle microphone" disabled={!connected} onClick={()=>{media.current?.getAudioTracks().forEach(t=>t.enabled=muted);setMuted(!muted);}} variant="secondary" className="rounded-full h-14 w-14">{muted?<MicOff/>:<Mic/>}</Button>
 {call?.mode==="video"&&<Button aria-label="Toggle camera" disabled={!connected} onClick={()=>{media.current?.getVideoTracks().forEach(t=>t.enabled=!camera);setCamera(!camera);}} variant="secondary" className="rounded-full h-14 w-14">{camera?<Video/>:<VideoOff/>}</Button>}
 <Button aria-label="End call" onClick={()=>call&&call.status!=="ended"&&!status.startsWith("Call ended")?void act("end",true):navigate("/chat")} className="rounded-full bg-red-600 h-14 w-14"><Phone className="rotate-135"/></Button></>}
 {error&&<Button variant="secondary" onClick={()=>navigate("/chat")}>Return to chat</Button>}</div></div>;
}
