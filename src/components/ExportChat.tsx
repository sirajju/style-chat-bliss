import { useEffect, useRef, useState } from "react";
import { Download, FileArchive, Loader2, ShieldAlert } from "lucide-react";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { Progress } from "@/components/ui/progress";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { ExportCancelled, exportAll, exportChat, MEDIA_LIMIT, type ExportProgress, type ExportTarget } from "@/lib/chat-export";

function describe(p: ExportProgress | null): string {
  if (!p) return "Starting…";
  const where = p.chat ? `${p.chat}: ` : "";
  if (p.stage === "messages") return `${where}loaded ${p.done} messages…`;
  if (p.stage === "media") return `${where}media ${Math.min(p.done + 1, p.total ?? 0)} of ${p.total}…`;
  if (p.stage === "choosing") return "Choose where to save…";
  if (p.stage === "saving") return p.total ? `Saving file · ${Math.floor(100 * p.done / p.total)}%` : "Saving file…";
  return "Building the file…";
}

function useExport() {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [progress, setProgress] = useState<ExportProgress | null>(null);
  const [running, setRunning] = useState(false);
  const abort = useRef<AbortController | null>(null);
  useEffect(() => () => abort.current?.abort(), []);

  const run = async (work: (me: string, signal: AbortSignal, onProgress: (p: ExportProgress) => void) => Promise<{ messages: number; media: number; skipped: number }>) => {
    const controller = new AbortController();
    abort.current = controller;
    setRunning(true); setProgress(null);
    try {
      const profile = await fetch("/profile");
      const me = profile.status === 200 && profile.data?.name ? String(profile.data.name) : "You";
      const out = await work(me, controller.signal, setProgress);
      toast({
        title: "Export ready",
        description: `${out.messages} messages${out.media ? `, ${out.media} media files` : ""}${out.skipped ? `. ${out.skipped} files were left out (see chat.txt).` : "."}`,
      });
      return true;
    } catch (e) {
      if (!(e instanceof ExportCancelled)) toast({ title: "Export failed", description: e instanceof Error ? e.message : "Check your connection and try again.", variant: "destructive" });
      return false;
    } finally {
      setRunning(false); abort.current = null;
    }
  };
  return { run, running, progress, cancel: () => abort.current?.abort() };
}

const percent = (p: ExportProgress | null) => (p?.stage === "media" || p?.stage === "saving") && p.total ? Math.round(100 * p.done / p.total) : p?.stage === "zip" ? 100 : undefined;

function Warning() {
  return (
    <p className="flex gap-2 rounded-lg bg-amber-50 p-3 text-xs text-amber-900 dark:bg-amber-950/40 dark:text-amber-200">
      <ShieldAlert className="h-4 w-4 shrink-0" aria-hidden="true" />
      Messages are decrypted on this device to make the export. The file isn't encrypted: anyone who gets it can read it.
    </p>
  );
}

function MediaOption({ value, onChange, disabled }: { value: boolean; onChange: (v: boolean) => void; disabled: boolean }) {
  return (
    <label className="flex cursor-pointer items-start gap-3 rounded-lg border border-border p-3 has-[:checked]:border-emerald-600">
      <input type="checkbox" className="mt-1 accent-emerald-600" checked={value} disabled={disabled} onChange={e => onChange(e.target.checked)} />
      <span>
        <span className="block text-sm font-medium">Include media</span>
        <span className="block text-xs text-muted-foreground">Photos, videos, voice messages and documents, up to {MEDIA_LIMIT / 1024 / 1024} MB in total. View once media is never exported.</span>
      </span>
    </label>
  );
}

/** ⋮ → Export chat: one conversation as a ZIP (chat.txt, chat.json, media). */
export function ExportChatDialog({ chat, open, onOpenChange }: { chat: ExportTarget; open: boolean; onOpenChange: (open: boolean) => void }) {
  const [media, setMedia] = useState(false);
  const { run, running, progress, cancel } = useExport();
  const start = async () => {
    if (await run((me, signal, onProgress) => exportChat(chat, { media, me, signal, onProgress }))) onOpenChange(false);
  };
  return (
    <Dialog open={open} onOpenChange={o => { if (!o) cancel(); onOpenChange(o); }}>
      <DialogContent className="max-w-sm">
        <DialogHeader className="text-left">
          <span className="mb-1 grid h-11 w-11 place-items-center rounded-full bg-emerald-100 text-emerald-700 dark:bg-emerald-900/50 dark:text-emerald-300"><FileArchive className="h-5 w-5" /></span>
          <DialogTitle>Export chat</DialogTitle>
          <DialogDescription className="break-words">Download your chat with {chat.name} as a ZIP with a readable text file and a JSON copy.</DialogDescription>
        </DialogHeader>
        <MediaOption value={media} onChange={setMedia} disabled={running} />
        <Warning />
        {running && (
          <div className="space-y-2" role="status">
            <p className="text-sm text-muted-foreground">{describe(progress)}</p>
            {percent(progress) !== undefined && <Progress value={percent(progress)} />}
          </div>
        )}
        <DialogFooter className="gap-2 sm:gap-0">
          {running && <Button variant="outline" onClick={cancel}>Cancel</Button>}
          <Button className="bg-emerald-600 hover:bg-emerald-700" disabled={running} onClick={() => void start()}>
            {running ? <Loader2 className="mr-2 h-4 w-4 animate-spin" /> : <Download className="mr-2 h-4 w-4" />}Export
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/** Settings › Chat backup: every chat in one ZIP, a folder per chat. */
export function ChatBackupSetting({ disabled = false }: { disabled?: boolean }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [media, setMedia] = useState(false);
  const { run, running, progress, cancel } = useExport();
  const start = async () => {
    const r = await fetch("/chats");
    if (r.status !== 200 || !Array.isArray(r.data)) { toast({ title: "Couldn't load your chats", variant: "destructive" }); return; }
    const chats = (r.data as { id: string; name: string; group?: boolean }[]).map(c => ({ id: c.id, name: c.name, group: c.group }));
    if (!chats.length) { toast({ title: "You have no chats to back up" }); return; }
    await run(async (me, signal, onProgress) => { const out = await exportAll(chats, { media, me, signal, onProgress }); return out; });
  };
  return (
    <div className="space-y-3">
      <div>
        <h3 className="text-sm font-semibold">Back up all chats</h3>
        <p className="text-xs text-muted-foreground">Downloads every chat into one ZIP, a folder per chat, each with chat.txt and chat.json. Messages from before this browser was linked can only be included if they can be decrypted here (see Recovery key).</p>
      </div>
      <MediaOption value={media} onChange={setMedia} disabled={running || disabled} />
      <Warning />
      {running && (
        <div className="space-y-2" role="status">
          <p className="text-sm text-muted-foreground">{describe(progress)}</p>
          {percent(progress) !== undefined && <Progress value={percent(progress)} />}
        </div>
      )}
      <div className="flex gap-2">
        <Button className="bg-emerald-600 hover:bg-emerald-700" disabled={running || disabled} onClick={() => void start()}>
          {running ? <Loader2 className="mr-2 h-4 w-4 animate-spin" /> : <Download className="mr-2 h-4 w-4" />}Download backup
        </Button>
        {running && <Button variant="outline" onClick={cancel}>Cancel</Button>}
      </div>
      {disabled && <p className="text-xs text-muted-foreground">Sign in to back up your chats.</p>}
    </div>
  );
}
