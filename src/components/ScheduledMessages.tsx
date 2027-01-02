import { useCallback, useEffect, useRef, useState } from "react";
import { CalendarClock, Clock3, LockKeyhole, Pencil, RefreshCw, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { useAxios } from "@/hooks/use-axios";
import { e2ee } from "@/lib/e2ee-client";
import type { Envelope } from "@/lib/e2ee";
import { localDateTime, scheduleTime } from "@/lib/scheduled";
import type { Chat } from "@/pages/Index";

type Item = {
  id: string; due: number; revision: number; state: "pending" | "review" | "sent" | "cancelled";
  reason?: string; e2ee?: Envelope; text: string; e2eeError?: boolean;
};
type SavedRequest = {
  method: "POST" | "PUT"; path: string;
  data: { id?: string; revision?: number; due: number; e2ee: Envelope };
};
const reasons: Record<string,string> = {
  DEVICE_REVIEW: "The chat's devices changed or encryption could not be verified. Review and reschedule.",
  BLOCKED: "This conversation is blocked. The message was not sent.",
  READ_ONLY_CHAT: "Only Bliss can send messages.",
  MISSED_WINDOW: "The server missed the delivery window. Choose a new time.",
  CHAT_NOT_FOUND: "This conversation is no longer available.",
  INVALID_SCHEDULE_TIME: "Choose a future date within the next year (at least 30 seconds away).",
  SCHEDULE_CHANGED: "The schedule has changed. Refresh the list before trying again.",
  SCHEDULE_LIMIT: "The scheduling limit was reached. Cancel old pending items and try later.",
  SCHEDULING_DISABLED: "Scheduled messages are not enabled on this server.",
};
const errorText = (code?: string) => reasons[code || ""] || "Unable to save the schedule. Check your connection and try again.";
const initialTime = () => localDateTime(new Date(Date.now()+3600000));

export function ScheduledMessages({ chat, open, onOpenChange }: {
  chat: Chat; open: boolean; onOpenChange: (open:boolean)=>void;
}) {
  const {fetch}=useAxios();
  const path="/chats/"+encodeURIComponent(chat.id)+"/scheduled";
  const [items,setItems]=useState<Item[]>([]);
  const [loading,setLoading]=useState(false);
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState("");
  const [success,setSuccess]=useState("");
  const [loaded,setLoaded]=useState(false);
  const [text,setText]=useState("");
  const [when,setWhen]=useState(initialTime);
  const [editing,setEditing]=useState<Item|null>(null);
  const [cancel,setCancel]=useState<Item|null>(null);
  const [uncertain,setUncertain]=useState(false);
  const savedRequest=useRef<SavedRequest|null>(null);
  const saving=useRef(false);
  const generation=useRef(0);
  const refresh=useCallback(async()=>{
    const n=++generation.current;setLoading(true);
    const r=await fetch(path);
    if(n!==generation.current)return;
    if(r.status!==200||!Array.isArray(r.data)){
      setError(errorText(r.data?.code));setLoading(false);return;
    }
    try{
      const list=await e2ee.decryptMessages(chat.id,(r.data as Omit<Item,"text">[]).map(m=>({...m,text:""})));
      if(n===generation.current){setItems(list);setLoaded(true);setLoading(false);}
    }catch{
      if(n===generation.current){setError("Could not read your scheduled messages on this device.");setLoading(false);}
    }
  },[chat.id,fetch,path]);
  useEffect(()=>{
    if(!open)return;
    setError("");setSuccess("");void refresh();
    const id=window.setInterval(()=>{if(!document.hidden&&!saving.current)void refresh();},15000);
    return()=>{window.clearInterval(id);generation.current++;};
  },[open,refresh]);
  const reset=()=>{setText("");setWhen(initialTime());setEditing(null);setUncertain(false);savedRequest.current=null;};
  const save=async()=>{
    if(saving.current||chat.blocked)return;
    setError("");setSuccess("");
    saving.current=true;setBusy(true);
    try{
      let request=savedRequest.current;
      if(!request){
        const due=scheduleTime(when);
        if(due===null){setError(reasons.INVALID_SCHEDULE_TIME);return;}
        if(!text.trim()||new TextEncoder().encode(text.trim()).length>16000){setError("Enter a message up to 16,000 UTF-8 bytes.");return;}
        const env=await e2ee.encrypt(chat.id,{t:text.trim()},true);
        if(!env){setError("Encryption is not ready in this conversation. No message was scheduled.");return;}
        request=editing?
          {method:"PUT",path:path+"/"+encodeURIComponent(editing.id),data:{due,revision:editing.revision,e2ee:env}}:
          {method:"POST",path,data:{id:crypto.randomUUID(),due,e2ee:env}};
        savedRequest.current=request;
      }
      const r=await fetch(request.path,{method:request.method,data:request.data});
      if(r.status===200||r.status===201){
        setSuccess(r.data?.state==="pending"?"Message scheduled.":"Schedule already exists; see its current status below.");
        reset();await refresh();
      }else if(r.status===0 || r.status>=500){
        setUncertain(true);setError("The server did not confirm the result. Retry this exact request or check the list before scheduling anything else.");
      }else{
        if(uncertain&&request.method==="PUT"&&r.status===409){
          reset();setError("The schedule may already have changed. Check the list before editing again.");await refresh();return;
        }
        savedRequest.current=null;setUncertain(false);setError(errorText(r.data?.code));await refresh();
      }
    }catch{setError("Could not prepare the encrypted message. Review encryption and try again.");}
    finally{setBusy(false);saving.current=false;}
  };
  const remove=async()=>{
    if(!cancel||saving.current)return;
    saving.current=true;setBusy(true);setError("");setSuccess("");
    try{
      const r=await fetch(path+"/"+encodeURIComponent(cancel.id),{method:"DELETE",data:{revision:cancel.revision}});
      if(r.status===200){
        if(editing?.id===cancel.id)reset();setCancel(null);setSuccess("Schedule cancelled.");
      }else {setError(errorText(r.data?.code));}
      await refresh();
    }finally{setBusy(false);saving.current=false;}
  };
  const edit=(m:Item)=>{
    setEditing(m);setText(m.text);setWhen(m.due*1000>Date.now()+60000?localDateTime(new Date(m.due*1000)):initialTime());
    setError("");setSuccess("");
  };
  return <Dialog open={open} onOpenChange={v=>{if(!busy){if(!v){reset();setCancel(null);}onOpenChange(v);}}}>
    <DialogContent className="flex w-[calc(100%-1.5rem)] max-w-xl max-h-[94dvh] flex-col gap-0 overflow-hidden rounded-[28px] p-0" closeClassName="grid h-10 w-10 place-items-center right-2 top-2" onEscapeKeyDown={e=>{if(busy)e.preventDefault();}}>
      <DialogHeader className="shrink-0 border-b border-border px-4 py-4 pr-12 text-left sm:px-6">
        <div className="mb-1 grid h-10 w-10 place-items-center rounded-xl bg-primary/10 text-primary"><CalendarClock className="h-5 w-5"/></div>
        <DialogTitle>Scheduled messages</DialogTitle>
        <DialogDescription>Only you can view pending messages. Bliss stores them encrypted and sends them at the chosen time when the server is online.</DialogDescription>
      </DialogHeader>
      <div className="min-h-0 flex-1 space-y-3 overflow-y-auto overscroll-contain p-4 sm:p-6">
        <form className="space-y-3 rounded-xl border border-border p-3" onSubmit={e=>{e.preventDefault();void save();}}>
          <h3 className="font-semibold text-sm">{editing?"Edit schedule":"Schedule a text message"}</h3>
          <label className="block space-y-1 text-sm font-medium">Message
            <Textarea value={text} onChange={e=>setText(e.target.value)} disabled={busy||uncertain||chat.blocked||!loaded} placeholder="Write a message…" rows={3} maxLength={16000}/>
          </label>
          <label className="block space-y-1 text-sm font-medium">Send date and time
            <Input type="datetime-local" value={when} onChange={e=>setWhen(e.target.value)} disabled={busy||uncertain||chat.blocked||!loaded} />
            <span className="block text-xs text-muted-foreground">Local time · {Intl.DateTimeFormat().resolvedOptions().timeZone}</span>
          </label>
          <p className="flex items-start gap-2 text-xs text-muted-foreground"><LockKeyhole className="mt-0.5 h-4 w-4 shrink-0"/>If a recipient’s devices change or this chat becomes blocked before delivery, the message will need your review.</p>
          {chat.blocked&&<p className="text-sm text-muted-foreground">Unblock this contact before scheduling or editing messages.</p>}
          <div className="flex justify-end gap-2">
            {editing&&!uncertain&&<Button type="button" variant="ghost" disabled={busy} onClick={reset}>Discard edit</Button>}
            <Button type="submit" disabled={busy||!loaded||chat.blocked||(!uncertain&&(!text.trim()||!scheduleTime(when)))}>{busy?"Saving…":uncertain?"Retry same request":editing?"Save changes":"Schedule message"}</Button>
          </div>
        </form>
        {error&&<p role="alert" className="rounded-lg border border-destructive/30 bg-destructive/5 p-2 text-sm">{error}</p>}
        {success&&<p role="status" className="text-sm text-primary">{success}</p>}
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-semibold">Your schedules</h3>
          <Button variant="ghost" size="sm" onClick={()=>void refresh()} disabled={loading||busy}><RefreshCw className="mr-1 h-4 w-4"/>Refresh</Button>
        </div>
        {loading&&!loaded?<p role="status" className="text-sm text-muted-foreground">Loading schedules…</p>:
          !items.length?<p className="rounded-xl bg-muted/50 p-4 text-center text-sm text-muted-foreground">No scheduled messages.</p>:
          <ul className="divide-y divide-border rounded-xl border border-border">
            {items.map(m=><li key={m.id} className="space-y-2 p-3">
              <div className="flex items-start gap-2 text-sm"><Clock3 className="mt-0.5 h-4 w-4 shrink-0 text-muted-foreground"/><span className="flex-1 font-medium">{new Date(m.due*1000).toLocaleString([], {dateStyle:"medium",timeStyle:"short"})}</span><span className="rounded-md bg-muted px-2 py-0.5 text-xs">{m.state==="review"?"Needs review":m.state==="pending"?"Pending":m.state==="sent"?"Sent":"Cancelled"}</span></div>
              {m.text&&<p className="whitespace-pre-wrap break-words text-sm">{m.text}</p>}
              {m.reason&&<p className="text-xs text-muted-foreground">{reasons[m.reason]||"Review required before delivery."}</p>}
              {(m.state==="pending"||m.state==="review")&&(
                cancel?.id===m.id?<div className="flex flex-wrap items-center gap-2 text-sm"><span className="flex-1">Cancel this scheduled message?</span><Button size="sm" variant="ghost" disabled={busy} onClick={()=>setCancel(null)}>Keep</Button><Button size="sm" variant="destructive" disabled={busy} onClick={()=>void remove()}>Cancel schedule</Button></div>:
                <div className="flex justify-end gap-2">
                  <Button size="sm" variant="ghost" disabled={busy||uncertain||chat.blocked||!!m.e2eeError} onClick={()=>edit(m)}><Pencil className="mr-1 h-3.5 w-3.5"/>Edit</Button>
                  <Button size="sm" variant="ghost" disabled={busy||uncertain} onClick={()=>setCancel(m)}><X className="mr-1 h-3.5 w-3.5"/>Cancel</Button>
                </div>)}
            </li>)}
          </ul>}
      </div>
    </DialogContent>
  </Dialog>;
}
