import { useCallback, useEffect, useRef, useState } from "react";
import type { AxiosRequestConfig } from "axios";
import type { OutgoingMessage } from "@/lib/outgoing";
import { e2ee } from "@/lib/e2ee-client";
import { openOutbox, oldestPerChat, sealOutbox, validOutboxText, type OutboxPayload, type StoredOutbox } from "@/lib/outbox-core";
import { deliverOutbox } from "@/lib/outbox-delivery";
import { openOutboxStore, outboxLock, outboxSupported, type OutboxStore } from "@/lib/outbox-store";
import type { MessageFx } from "@/lib/message-fx";

type Api = (path:string, config?:AxiosRequestConfig) => Promise<{status:number;data?:unknown}>;
interface Options {
  owner: string | null;
  api: Api;
  paused: () => boolean;
  notify: (title:string, description?:string) => void;
  sent: (message:OutgoingMessage) => void;
}

export function useOutbox(options: Options) {
  const { owner }=options;
  const latest=useRef(options);latest.current=options;
  const [enabled,setEnabled]=useState(false);
  const [rows,setRows]=useState<OutgoingMessage[]>([]);
  const storeRef=useRef<OutboxStore|null>(null);
  const activeRef=useRef(false);
  const enabledRef=useRef(false);
  const worker=useRef<(() => Promise<void>)|null>(null);
  const runningId=useRef<string|null>(null);
  const scope=useRef<string|null>(null);
  const refreshVersion=useRef(0);

  const refresh=useCallback(async(store:OutboxStore) => {
    const version=++refreshVersion.current;
    const jobs=await store.list();
    const next=await Promise.all(jobs.map(async job=>{
      let text:string;
      try{text=(await openOutbox(job,store.key)).text;}catch{text="Encrypted local message (unavailable)";}
      const state=job.id===runningId.current && job.state!=="cancelling"?"sending":job.state;
      return {id:job.id,chatId:job.chatId,text,timestamp:new Date(job.created).toLocaleTimeString([],{hour:"2-digit",minute:"2-digit"}),
        state,durable:true,notice:!enabledRef.current?"Offline queue disabled on server — retained locally":job.notice,canRetry:job.state==="review"||job.state==="failed"} satisfies OutgoingMessage;
    }));
    if(activeRef.current && storeRef.current===store && version===refreshVersion.current)
      setRows(previous=>previous.length===next.length&&previous.every((row,i)=>
        row.id===next[i].id&&row.state===next[i].state&&row.text===next[i].text&&row.notice===next[i].notice&&row.canRetry===next[i].canRetry)?previous:next);
  },[]);

  const run=useCallback(async(store:OutboxStore,job:StoredOutbox,interactive=false)=>{
    if(!owner)return;
    runningId.current=job.id;
    try {
      await refresh(store);
      let text="Encrypted message";
      try{text=(await openOutbox(job,store.key)).text;}catch{/* status/cancellation still possible */}
      await deliverOutbox(job,{
        key:store.key,update:store.update,remove:store.remove,prepare:(payload,review,fresh)=>e2ee.encryptOutbox(owner,job.chatId,payload,review,fresh),
        api:(path,config)=>latest.current.api(path,config),
        active:()=>activeRef.current&&storeRef.current===store&&e2ee.currentUser()===owner&&enabledRef.current&&!document.hidden&&!latest.current.paused(),
        now:()=>Date.now(),
        settled:(_,outcome)=>{
          if(!activeRef.current||storeRef.current!==store)return;
          setRows(previous=>previous.filter(row=>row.id!==job.id));
          if(outcome.state==="sent"){
            latest.current.sent({id:job.id,chatId:job.chatId,text,timestamp:new Date(outcome.timestamp*1000).toLocaleTimeString([],{hour:"2-digit",minute:"2-digit"}),state:"sent",serverId:outcome.id});
            if(job.state==="cancelling")latest.current.notify("Message was already sent","Use the existing message deletion options if needed.");
          }
        },
      },interactive);
    } finally {
      runningId.current=null;
      await refresh(store);
    }
  },[owner,refresh]);

  useEffect(()=>{
    if(!owner)return;
    let active=true, initializing=false;
    scope.current=owner;activeRef.current=true;
    enabledRef.current=false;
    setEnabled(false);setRows([]);
    let store:OutboxStore|null=null;
    let working=false, lastReport=0, followTimer:number|undefined;
    const report=()=>{if(active&&Date.now()-lastReport>30000){lastReport=Date.now();latest.current.notify("Offline queue unavailable","Your message draft is not cleared if secure storage fails.");}};
    const initialize=async()=>{
      if(initializing||!active)return;
      initializing=true;
      try {
        const res=await latest.current.api("/outbox/capability");
        if(!active)return;
        const body=res.data as {enabled?:unknown;version?:unknown}|undefined;
        if(res.status===200&&body?.enabled===true&&body.version===1){
          enabledRef.current=true;setEnabled(true);
        } else if(res.status===200||res.status===404){enabledRef.current=false;setEnabled(false);}
        if(!outboxSupported())return;
        // Open existing data even if the backend gate was switched off. No key
        // is created for accounts that have never used the enabled feature.
        if(!store){
          const opened=await openOutboxStore(owner,enabledRef.current);
          if(!active){opened?.close();return;}
          store=opened;storeRef.current=opened;
        }
        if(store)await refresh(store);
      } catch {report();}
      finally {initializing=false;}
    };
    const tick=async()=>{
      if(!active||working||!store)return;
      working=true;
      let processed=false;
      const current=store;
      try {
        await refresh(current);
        if(!enabledRef.current||!navigator.onLine||document.hidden||e2ee.currentUser()!==owner||latest.current.paused())return;
        await navigator.locks.request(outboxLock(owner),{ifAvailable:true},async lock=>{
          if(!lock||!active||latest.current.paused())return;
          const job=oldestPerChat(await current.list(),Date.now());
          if(job){await run(current,job);processed=true;}
        });
      } catch {report();}
      finally {
        working=false;
        // Release the Web Lock between jobs; do not impose the idle poll delay
        // on a backlog of acknowledged messages. Give cancel/retry a chance.
        if(processed&&active){window.clearTimeout(followTimer);followTimer=window.setTimeout(()=>void tick(),50);}
      }
    };
    // Keep queue rows in sync across tabs; only the lock holder can send.
    worker.current=tick;
    const wake=()=>{void initialize().then(tick);};
    const timer=window.setInterval(()=>void tick(),3000);
    const capabilityTimer=window.setInterval(()=>{if(navigator.onLine&&!document.hidden)void initialize();},60000);
    window.addEventListener("online",wake);
    document.addEventListener("visibilitychange",wake);
    void initialize().then(tick);
    return()=>{
      active=false;activeRef.current=false;enabledRef.current=false;scope.current=null;
      worker.current=null;storeRef.current=null;
      window.clearInterval(timer);window.clearInterval(capabilityTimer);window.clearTimeout(followTimer);
      window.removeEventListener("online",wake);document.removeEventListener("visibilitychange",wake);
      store?.close();
    };
  },[owner,refresh,run]);

  const submit=async(chatId:string,text:string,replyId?:string,fx?:MessageFx)=>{
    const store=storeRef.current;
    if(!owner||!store||!enabledRef.current||!validOutboxText(text)||!activeRef.current)return false;
    try{
      const device=await e2ee.currentDeviceId();
      if(!device||!activeRef.current||storeRef.current!==store||e2ee.currentUser()!==owner)return false;
      const payload:OutboxPayload={text,replyId,fx,device,recipients:e2ee.outboxRecipients(owner,chatId)};
      const job=await sealOutbox({owner,id:crypto.randomUUID(),chatId,created:Date.now(),state:"queued",attempted:false,attempts:0,nextTry:0},payload,store.key);
      await store.add(job);
      // Once the durable write commits, the send is accepted even if UI refresh
      // fails; returning false here could prompt the user to resubmit the draft.
      void refresh(store).catch(()=>latest.current.notify("Message queued","Refresh Bliss to see it."));
      void worker.current?.();
      return true;
    }catch{return false;}
  };

  const retry=async(id:string)=>{
    const store=storeRef.current;
    if(!owner||!store||!navigator.onLine||!enabledRef.current){latest.current.notify("Reconnect to review and retry");return;}
    try{
      await navigator.locks.request(outboxLock(owner),async()=>{
        if(!activeRef.current||storeRef.current!==store||latest.current.paused())return;
        const jobs=await store.list();
        const job=jobs.find(x=>x.id===id);
        if(!job||!(job.state==="failed"||job.state==="review"))return;
        if(jobs.some(x=>x.chatId===job.chatId&&x.id!==id&&(x.created<job.created||(x.created===job.created&&x.id<id)))){
          latest.current.notify("Resolve the earlier queued message first");return;
        }
        await run(store,{...job,nextTry:0},true);
      });
    }catch{latest.current.notify("Retry not confirmed","Your local queue item has been retained.");}
  };

  const cancel=async(id:string)=>{
    const store=storeRef.current;
    if(!owner||!store)return;
    try{
      await navigator.locks.request(outboxLock(owner),async()=>{
        if(!activeRef.current||storeRef.current!==store)return;
        const job=(await store.list()).find(x=>x.id===id);
        if(!job){latest.current.notify("Queue item already resolved","Check the conversation for the delivery result.");return;}
        if(!job.attempted){await store.remove(id);await refresh(store);return;}
        await store.update({...job,state:"cancelling",nextTry:0,notice:"Waiting for cancellation confirmation"});
        await refresh(store);
      });
      void worker.current?.();
    }catch{latest.current.notify("Cancellation not confirmed","The queue item has been retained.");}
  };
  return {enabled:!!owner&&scope.current===owner&&enabled,rows:owner&&scope.current===owner?rows:[],submit,retry,cancel};
}
