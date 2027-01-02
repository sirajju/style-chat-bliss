import { useEffect, useRef, useState } from "react";
import { Bell, BellOff, CalendarClock, Clock3, ExternalLink, LockKeyhole, RefreshCw } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { displayReminderTime, presetReminderTime, reminderKey, type MessageReminder, type ReminderRef } from "@/lib/reminders";
import { localDateTime, scheduleTime } from "@/lib/scheduled";
import type { useMessageReminders } from "@/hooks/use-message-reminders";
import type { Chat } from "@/pages/Index";

export type ReminderView = { kind: "list" } | { kind: "edit"; target: ReminderRef };
type Controller = ReturnType<typeof useMessageReminders>;

export function ReminderListButton({ dueCount, onClick, disabled }: { dueCount: number; onClick: (origin: HTMLElement) => void; disabled?: boolean }) {
  return <button type="button" data-reminder-trigger disabled={disabled} onClick={e=>onClick(e.currentTarget)} className="mb-1 flex min-h-12 w-full items-center gap-3 rounded-xl px-3 py-2 text-left text-foreground hover:bg-sidebar-accent focus-visible:outline focus-visible:outline-2 disabled:opacity-50">
    <span className="grid h-10 w-10 shrink-0 place-items-center rounded-xl bg-primary/10 text-primary"><Bell className="h-5 w-5" aria-hidden="true"/></span>
    <span className="min-w-0 flex-1"><span className="block text-sm font-semibold">Reminders</span><span className="block text-xs text-muted-foreground">{dueCount ? "Ready to review" : "Revisit important messages"}</span></span>
    {dueCount>0 && <span className="rounded-full bg-primary px-2 py-1 text-xs font-semibold text-primary-foreground" aria-label={dueCount+" due"}>{dueCount}</span>}
  </button>;
}

function ReminderEditor({ target, controller, chat, onSaved, onCancel }: {
  target: ReminderRef; controller: Controller; chat?: Chat; onSaved: () => void; onCancel: () => void;
}) {
  const current = controller.items?.find(item => reminderKey(item) === reminderKey(target));
  // Initialize only after the first confirmed list; never overwrite an edited time
  // when a background poll changes a reminder from another device.
  const [when, setWhen] = useState(() => localDateTime(new Date(current && current.due*1000>Date.now()+60000 ? current.due*1000 : Date.now()+3600000)));
  const [previousDue] = useState(current?.due ?? 0);
  const [error, setError] = useState("");
  const valid = scheduleTime(when);
  const save = async () => {
    if (valid===null || controller.busy || controller.failed) return;
    setError("");
    const problem = await controller.change(target, valid, previousDue);
    if (problem) setError(problem); else onSaved();
  };
  return <form className="space-y-4" onSubmit={e=>{e.preventDefault();void save();}}>
    <div className="flex items-center gap-3 rounded-xl border border-border bg-muted/30 p-3">
      <span className="grid h-10 w-10 shrink-0 place-items-center rounded-xl bg-primary/10 text-primary"><CalendarClock className="h-5 w-5" aria-hidden="true"/></span>
      <div className="min-w-0"><p className="truncate font-medium">{chat?.name || "Conversation"}</p><p className="text-xs text-muted-foreground">Private reminder for this message</p></div>
    </div>
    <div className="grid grid-cols-3 gap-2" role="group" aria-label="Suggested times">
      {(["hour","tomorrow","week"] as const).map((preset,i)=><Button key={preset} type="button" variant="outline" className="h-auto min-h-11 whitespace-normal rounded-xl px-2 py-2 text-xs sm:text-sm"
        disabled={controller.busy} onClick={()=>setWhen(localDateTime(presetReminderTime(preset)))}>{["In 1 hour","Tomorrow 9 AM","Next week"][i]}</Button>)}
    </div>
    <label className="block space-y-1.5 text-sm font-medium">Remind me at
      <Input type="datetime-local" className="min-h-11 max-w-full rounded-xl" value={when} onChange={e=>setWhen(e.target.value)} disabled={controller.busy}/>
      <span className="block text-xs font-normal text-muted-foreground">Local time · {Intl.DateTimeFormat().resolvedOptions().timeZone}</span>
    </label>
    {valid!==null && <p className="text-sm text-muted-foreground">{displayReminderTime(valid)}</p>}
    {valid===null && <p className="text-sm text-muted-foreground">Choose a time in the future, up to one year ahead.</p>}
    {error && <p role="alert" className="rounded-xl border border-destructive/30 bg-destructive/5 p-3 text-sm">{error}</p>}
    <div className="flex flex-wrap justify-end gap-2">
      <Button type="button" variant="outline" className="min-h-11" disabled={controller.busy} onClick={onCancel}>Cancel</Button>
      <Button type="submit" className="min-h-11" disabled={valid===null || controller.busy || controller.failed}>{controller.busy?"Saving…":"Save reminder"}</Button>
    </div>
  </form>;
}

export function MessageReminders({ view, onViewChange, controller, chats, onOpenMessage, onRestoreFocus }: {
  view: ReminderView | null; onViewChange: (view: ReminderView | null) => void; controller: Controller; chats: Chat[];
  onOpenMessage: (item: MessageReminder) => Promise<boolean> | boolean; onRestoreFocus: () => void;
}) {
  const [error, setError] = useState("");
  const [status, setStatus] = useState("");
  const [opening, setOpening] = useState(false);
  const openingRef = useRef(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const opened = !!view;
  useEffect(()=>{
    if (!opened) return;
    setError("");setStatus("");void controller.refresh();
    // Opening, rather than each state change, requests current references.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  },[opened]);
  const viewIdentity = view?.kind === "edit" ? reminderKey(view.target) : view?.kind;
  useEffect(()=>{ if (opened) heading.current?.focus({preventScroll:true}); },[opened,viewIdentity]);
  const busy = controller.busy || opening;
  const dismiss = () => { if (!busy) { setError("");setStatus("");onViewChange(null); } };
  const showList = (message?:string) => { setError("");setStatus(message??"");onViewChange({kind:"list"}); };
  const chatName = (item: ReminderRef) => chats.find(c=>c.id===item.chatId)?.name || "Conversation";
  const update = async (item: MessageReminder, due: number) => {
    setError("");setStatus("");
    const problem = await controller.change(item,due,item.due);
    if (problem) setError(problem); else { setStatus(due?"Reminder snoozed.":"Reminder cancelled."); heading.current?.focus({preventScroll:true}); }
  };
  const openMessage = async (item: MessageReminder) => {
    if (openingRef.current || busy) return;
    openingRef.current=true;setOpening(true);setError("");setStatus("");
    try {
      // Revalidate against the server; a deleted/hidden/disallowed message must
      // not open a stale cached conversation or reveal any reminder content.
      const list = await controller.refresh();
      if (!list) {setError("Could not verify this reminder. Reconnect and try again.");return;}
      const latest = list.find(row=>reminderKey(row)===reminderKey(item));
      if (!latest) {setError("The original message or reminder is no longer available.");return;}
      if (await onOpenMessage(latest)) onViewChange(null);
      else setError("Could not open this conversation. Finish any active chat action and try again.");
    } finally {openingRef.current=false;setOpening(false);}
  };
  return <Dialog open={opened} onOpenChange={open=>{if(!open)dismiss();}}>
    <DialogContent className="flex max-h-[92dvh] w-[calc(100%-1.5rem)] max-w-lg flex-col gap-0 overflow-hidden rounded-[28px] p-0"
      closeClassName="grid h-10 w-10 place-items-center right-2 top-2"
      onOpenAutoFocus={e=>{e.preventDefault();heading.current?.focus();}}
      onCloseAutoFocus={e=>{e.preventDefault();onRestoreFocus();}}
      onEscapeKeyDown={e=>{if(busy)e.preventDefault();}} onInteractOutside={e=>{if(busy)e.preventDefault();}}>
      <DialogHeader className="shrink-0 border-b border-border px-4 py-4 pr-12 text-left sm:px-6">
        <DialogTitle ref={heading} tabIndex={-1} className="flex items-center gap-2 focus:outline-none"><Bell className="h-5 w-5 text-primary" aria-hidden="true"/>{view?.kind==="edit"?"Remind me":"Message reminders"}</DialogTitle>
        <DialogDescription>Only you can see these reminders. Your message content stays in the conversation.</DialogDescription>
      </DialogHeader>
      <div className="min-h-0 flex-1 space-y-4 overflow-y-auto overscroll-contain p-4 sm:p-6">
        {controller.failed && <div role="alert" className="rounded-xl border border-destructive/30 p-3 text-sm">Couldn't refresh reminders. <Button type="button" variant="outline" size="sm" onClick={()=>void controller.refresh()}>Retry</Button></div>}
        {view?.kind==="edit" ? (
          controller.items===null ? (!controller.failed&&<p role="status" className="text-sm text-muted-foreground">Loading reminders…</p>) :
          <ReminderEditor key={reminderKey(view.target)} target={view.target} controller={controller} chat={chats.find(c=>c.id===view.target.chatId)}
            onSaved={()=>showList("Reminder saved.")} onCancel={dismiss}/>
        ):<>
          <div className="flex items-start justify-between gap-2 rounded-xl border border-border p-3">
            <div className="min-w-0"><p className="text-sm font-medium">Browser alerts</p><p className="mt-1 text-xs leading-relaxed text-muted-foreground">Reminders appear while you're signed in and Bliss is open. Browser alerts can show while the tab is hidden; closed-app delivery is not supported.</p></div>
            <Button type="button" variant="outline" className="min-h-11 shrink-0" disabled={!controller.desktopAvailable||controller.permissionPending} onClick={()=>void controller.toggleDesktop()} aria-pressed={controller.desktop}>
              {controller.desktop?<BellOff className="mr-1 h-4 w-4" aria-hidden="true"/>:<Bell className="mr-1 h-4 w-4" aria-hidden="true"/>}{controller.desktop?"Turn off":"Enable"}
            </Button>
          </div>
          <div className="flex items-center justify-between gap-2"><h3 className="text-sm font-semibold">Your reminders</h3><Button variant="ghost" size="sm" disabled={busy} onClick={()=>void controller.refresh()}><RefreshCw className="mr-1 h-4 w-4" aria-hidden="true"/>Refresh</Button></div>
          {error&&<p role="alert" className="rounded-xl border border-destructive/30 p-3 text-sm">{error}</p>}
          {status&&<p role="status" className="text-sm font-medium text-primary">{status}</p>}
          {controller.items===null&&!controller.failed ? <p role="status" className="text-sm text-muted-foreground">Loading reminders…</p> :
          !controller.items?.length && !controller.failed ? <div className="flex flex-col items-center gap-2 py-10 text-center">
            <span className="grid h-12 w-12 place-items-center rounded-full bg-primary/10 text-primary"><CalendarClock className="h-6 w-6" aria-hidden="true"/></span><p className="font-medium">No reminders yet</p><p className="max-w-xs text-sm text-muted-foreground">Open a message's actions and choose Remind me.</p>
          </div>: <ul className="divide-y divide-border">
            {controller.items?.map(item=>{
              const due=item.due*1000<=Date.now();
              return <li key={reminderKey(item)} className="space-y-2 py-3">
                <div className="flex items-start gap-3"><span className="grid h-10 w-10 shrink-0 place-items-center rounded-xl bg-muted text-muted-foreground"><Clock3 className="h-5 w-5" aria-hidden="true"/></span>
                  <div className="min-w-0 flex-1"><p className="truncate font-medium">{chatName(item)}</p><p className="text-sm text-muted-foreground">{displayReminderTime(item.due)}</p></div>
                  <span className={due?"rounded-full bg-primary/10 px-2 py-1 text-xs font-medium text-primary":"rounded-full bg-muted px-2 py-1 text-xs text-muted-foreground"}>{due?"Due":"Upcoming"}</span></div>
                <div className="flex flex-wrap gap-1.5">
                  <Button variant="outline" className="min-h-11" disabled={busy||controller.failed} onClick={()=>void openMessage(item)}><ExternalLink className="mr-1 h-4 w-4" aria-hidden="true"/>Open message</Button>
                  {due&&<Button variant="outline" className="min-h-11" disabled={busy||controller.failed} onClick={()=>void update(item,Math.floor(Date.now()/1000)+600)}>Snooze 10 min</Button>}
                  <Button variant="ghost" className="min-h-11" disabled={busy||controller.failed} onClick={()=>{setError("");setStatus("");onViewChange({kind:"edit",target:item});}}>Edit</Button>
                  <Button variant="ghost" className="min-h-11 text-destructive" disabled={busy||controller.failed} onClick={()=>void update(item,0)}>Cancel reminder</Button>
                </div>
              </li>;
            })}</ul>}
          <p className="flex items-start gap-2 text-xs text-muted-foreground"><LockKeyhole className="h-4 w-4 shrink-0" aria-hidden="true"/>Deleted, disappearing and view-once messages cannot have reminders.</p>
        </>}
      </div>
    </DialogContent>
  </Dialog>;
}
