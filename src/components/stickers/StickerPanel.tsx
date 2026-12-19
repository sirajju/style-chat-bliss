import type { BeginOutgoing, SendResult } from "@/lib/outgoing";
import { useCallback, useEffect, useRef, useState } from "react";
import { Download, ImagePlus, Loader2, Search, Sticker, X } from "lucide-react";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { sendFile, type OutgoingFile } from "@/lib/e2ee-send";
import { BUILTIN_STICKERS, builtinStickerPng, pictureToSticker, stickerUrl, svgDataUrl } from "@/lib/stickers";
import { stickersFromFiles } from "@/lib/sticker-import";

const API_BASE: string = (import.meta.env.VITE_API_BASE_URL || "/api").replace(/\/$/, "");

async function imageSize(blob: Blob): Promise<{ width?: number; height?: number }> {
  try {
    const bmp = await createImageBitmap(blob);
    const out = { width: bmp.width, height: bmp.height };
    bmp.close();
    return out;
  } catch {
    return {};
  }
}

type Gif = { id: string; title: string; preview: string; width: number; height: number };
type GifStatus = { enabled: boolean; provider?: string };

/** Composer button: stickers (built-in and your own) and GIF search. */
export function StickerPanel({ chatId, disabled, beginOutgoing }: { chatId?: string; disabled?: boolean; beginOutgoing?: BeginOutgoing }) {
  const [open, setOpen] = useState(false);
  const [tab, setTab] = useState<"stickers" | "gifs">("stickers");
  const [sending, setSending] = useState(false);
  const { toast } = useToast();
  const { fetch } = useAxios();

  // Fetches a file for the encrypted path: the server never sees which one is sent where.
  const download = async (url: string, kind: "sticker" | "gif", name: string, mime: string): Promise<OutgoingFile> => {
    const r = await fetch(url, { responseType: "blob", timeout: 60000 });
    if (r.status !== 200 || !(r.data instanceof Blob)) throw { status: r.status, code: (r.data as { code?: string } | undefined)?.code };
    const h = ("headers" in r ? r.headers : {}) as Record<string, string | undefined>;
    const meta = kind === "gif" ? { width: Number(h["x-gif-width"]) || undefined, height: Number(h["x-gif-height"]) || undefined } : await imageSize(r.data);
    return { data: r.data, name, mime, kind, meta };
  };
  const post = async (path: string, data?: unknown, headers?: Record<string, string>, file?: () => Promise<OutgoingFile>, started?: (result: SendResult) => void) => {
    if (!chatId) { toast({ title: "Sign in to send stickers and GIFs" }); return; }
    setSending(true);
    const finish = started ?? beginOutgoing?.(chatId, path.startsWith("/gifs") ? "GIF" : "Sticker");
    try {
      const plain = () => fetch(`/chats/${encodeURIComponent(chatId)}${path}`, { method: "POST", data, headers, timeout: 60000 });
      const r = file ? await sendFile(fetch, chatId, file, {}, plain) : await plain();
      finish?.(r);
      if (r.status === 201) { setOpen(false); return; }
      const code = (r.data as { code?: string } | undefined)?.code;
      const uncertain = r.status === 0 || r.status >= 500 || r.status === 408 || r.status === 499;
      toast({ title: uncertain ? "Delivery not confirmed" : "Not sent", description: uncertain ? "Check the chat before sending again." : code === "TOO_MANY_REQUESTS" ? "Slow down a little and try again." : code === "GIF_TOO_LARGE" ? "That GIF is too large." : code === "ATTACHMENT_QUOTA" ? "Your storage is full." : "Please try again.", variant: "destructive" });
    } catch {
      finish?.({ status: 0 });
      toast({ title: "Delivery not confirmed", description: "Check the chat before sending again.", variant: "destructive" });
    } finally {
      setSending(false);
    }
  };

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button type="button" variant="ghost" size="icon" className="h-9 w-9 flex-shrink-0" aria-label="Stickers and GIFs" disabled={disabled}>
          <Sticker className="h-4 w-4" />
        </Button>
      </PopoverTrigger>
      <PopoverContent side="top" align="start" className="w-[min(22rem,calc(100vw-1.5rem))] p-0">
        <div className="flex border-b border-border" role="tablist">
          {(["stickers", "gifs"] as const).map(t => (
            <button key={t} type="button" role="tab" aria-selected={tab === t} onClick={() => setTab(t)}
              className={`flex-1 py-2.5 text-sm font-medium ${tab === t ? "border-b-2 border-emerald-600 text-foreground" : "text-muted-foreground hover:text-foreground"}`}>
              {t === "stickers" ? "Stickers" : "GIFs"}
            </button>
          ))}
        </div>
        <div className="relative h-80">
          {tab === "stickers"
            ? <StickerTab signedIn={!!chatId} busy={sending} onSendBuiltin={async svg => { if (!chatId) return; const finish = beginOutgoing?.(chatId, "Sticker"); setSending(true); try { const png = await builtinStickerPng(svg); await post("/stickers", png, { "Content-Type": "image/png" }, async () => ({ data: png, name: "sticker.png", mime: "image/png", kind: "sticker", meta: await imageSize(png) }), finish); } catch { finish?.({status:0,data:{code:"FILE_UNAVAILABLE"}}); toast({ title: "Not sent", variant: "destructive" }); } finally { setSending(false); } }}
                onSendSaved={id => void post("/stickers?" + new URLSearchParams({ id }), undefined, undefined, () => download("/stickers/" + encodeURIComponent(id), "sticker", "sticker.png", "image/png"))} />
            : <GifTab signedIn={!!chatId} busy={sending} onSend={id => void post("/gifs", { id }, undefined, () => download("/gifs/file?" + new URLSearchParams({ id }), "gif", "gif.mp4", "video/mp4"))} />}
          {sending && <div className="absolute inset-0 grid place-items-center bg-background/60" role="status" aria-label="Sending"><Loader2 className="h-6 w-6 animate-spin" /></div>}
        </div>
      </PopoverContent>
    </Popover>
  );
}

function StickerTab({ signedIn, busy, onSendBuiltin, onSendSaved }: { signedIn: boolean; busy: boolean; onSendBuiltin: (svg: string) => void; onSendSaved: (id: string) => void }) {
  const { fetch } = useAxios<string[]>();
  const { toast } = useToast();
  const [mine, setMine] = useState<string[]>([]);
  const [managing, setManaging] = useState(false);
  const [creating, setCreating] = useState(false);
  const [importing, setImporting] = useState<{ done: number; total: number } | null>(null);
  const file = useRef<HTMLInputElement>(null);
  const pack = useRef<HTMLInputElement>(null);

  // WhatsApp stickers: single .webp files or whole .wastickers packs.
  const importStickers = async (picked: File[]) => {
    let items;
    try { items = await stickersFromFiles(picked); } catch (e) {
      toast({ title: "Couldn't import stickers", description: e instanceof Error ? e.message : undefined, variant: "destructive" });
      return;
    }
    if (!items.length) { toast({ title: "No stickers found", description: "Pick .webp stickers or a .wastickers pack.", variant: "destructive" }); return; }
    setImporting({ done: 0, total: items.length });
    let added = 0, failed = 0, full = false;
    for (const [i, item] of items.entries()) {
      try {
        const png = await pictureToSticker(item.file);
        const r = await fetch("/stickers", { method: "POST", data: png, headers: { "Content-Type": "image/png" }, timeout: 60000 });
        const id = (r.data as unknown as { id?: string })?.id;
        if ((r.status === 201 || r.status === 200) && id) { added++; setMine(list => [id, ...list.filter(x => x !== id)]); }
        else if (r.status === 409) { full = true; break; }
        else failed++;
      } catch { failed++; }
      setImporting({ done: i + 1, total: items.length });
    }
    setImporting(null);
    toast({
      title: added ? `Imported ${added} sticker${added === 1 ? "" : "s"}` : "No stickers imported",
      description: full ? "You can keep up to 120 stickers. Remove some to import the rest." : failed ? `${failed} couldn't be read.` : undefined,
      variant: added ? undefined : "destructive",
    });
  };

  useEffect(() => {
    if (!signedIn) return;
    void fetch("/stickers").then(r => { if (r.status === 200 && Array.isArray(r.data)) setMine(r.data); });
  }, [fetch, signedIn]);

  const create = async (picked: File) => {
    setCreating(true);
    try {
      const png = await pictureToSticker(picked);
      const r = await fetch("/stickers", { method: "POST", data: png, headers: { "Content-Type": "image/png" }, timeout: 60000 });
      const id = (r.data as unknown as { id?: string })?.id;
      if ((r.status === 201 || r.status === 200) && id) setMine(list => [id, ...list.filter(x => x !== id)]);
      else toast({ title: "Sticker not saved", description: r.status === 409 ? "You can keep up to 120 stickers. Remove some first." : "Try a different picture.", variant: "destructive" });
    } catch (e) {
      toast({ title: "Sticker not saved", description: e instanceof Error ? e.message : undefined, variant: "destructive" });
    } finally {
      setCreating(false);
    }
  };
  const remove = async (id: string) => {
    const r = await fetch("/stickers/" + encodeURIComponent(id), { method: "DELETE" });
    if (r.status === 200) setMine(list => list.filter(x => x !== id));
  };

  const cell = "relative grid aspect-square place-items-center rounded-lg p-1 hover:bg-muted focus-visible:outline focus-visible:outline-2 disabled:opacity-50";
  return (
    <div className="h-full overflow-y-auto p-2">
      {signedIn && <>
        <div className="mb-1 flex items-center justify-between px-1">
          <h4 className="text-xs font-semibold text-muted-foreground">My stickers</h4>
          {mine.length > 0 && <button type="button" className="text-xs text-emerald-700 hover:underline dark:text-emerald-300" onClick={() => setManaging(m => !m)}>{managing ? "Done" : "Edit"}</button>}
        </div>
        <div className="mb-3 grid grid-cols-4 gap-1">
          <button type="button" className={`${cell} border-2 border-dashed border-border text-muted-foreground`} disabled={creating} onClick={() => file.current?.click()} aria-label="Make a sticker from a picture" title="Make a sticker from a picture">
            {creating ? <Loader2 className="h-5 w-5 animate-spin" /> : <ImagePlus className="h-5 w-5" />}
          </button>
          {mine.map(id => (
            <div key={id} className="relative">
              <button type="button" className={cell + " w-full"} disabled={busy || managing} onClick={() => onSendSaved(id)} aria-label="Send your sticker">
                <img src={stickerUrl(id)} alt="" loading="lazy" className="h-full w-full object-contain" />
              </button>
              {managing && <button type="button" onClick={() => void remove(id)} aria-label="Remove sticker"
                className="absolute -right-1 -top-1 grid h-5 w-5 place-items-center rounded-full bg-foreground text-background shadow"><X className="h-3 w-3" /></button>}
            </div>
          ))}
        </div>
        <button type="button" disabled={!!importing} onClick={() => pack.current?.click()}
          className="mb-3 flex w-full items-center gap-2 rounded-lg border border-border px-3 py-2 text-left text-xs hover:bg-muted focus-visible:outline focus-visible:outline-2 disabled:opacity-60">
          {importing ? <Loader2 className="h-4 w-4 shrink-0 animate-spin text-emerald-600" /> : <Download className="h-4 w-4 shrink-0 text-emerald-600" />}
          <span className="min-w-0 flex-1">
            <span className="block font-medium">{importing ? `Importing ${importing.done} of ${importing.total}…` : "Import from WhatsApp"}</span>
            {!importing && <span className="block text-muted-foreground">.webp stickers or a .wastickers pack</span>}
          </span>
        </button>
        <input ref={file} type="file" hidden accept="image/png,image/jpeg,image/webp,image/gif" onChange={e => { const f = e.target.files?.[0]; e.target.value = ""; if (f) void create(f); }} />
        <input ref={pack} type="file" hidden multiple accept=".webp,.png,.wastickers,.zip,image/webp,image/png,application/zip" onChange={e => { const fs = Array.from(e.target.files || []); e.target.value = ""; if (fs.length) void importStickers(fs); }} />
      </>}
      <h4 className="mb-1 px-1 text-xs font-semibold text-muted-foreground">Blip</h4>
      <div className="grid grid-cols-4 gap-1">
        {BUILTIN_STICKERS.map(s => (
          <button key={s.id} type="button" className={cell} disabled={busy || !signedIn} onClick={() => onSendBuiltin(s.svg)} aria-label={`Send ${s.label} sticker`} title={s.label}>
            <img src={svgDataUrl(s.svg)} alt="" className="h-full w-full" />
          </button>
        ))}
      </div>
      {!signedIn && <p className="mt-3 text-center text-xs text-muted-foreground">Sign in to send stickers.</p>}
    </div>
  );
}

function GifTab({ signedIn, busy, onSend }: { signedIn: boolean; busy: boolean; onSend: (id: string) => void }) {
  const { fetch } = useAxios();
  const [status, setStatus] = useState<GifStatus | null>(null);
  const [query, setQuery] = useState("");
  const [items, setItems] = useState<Gif[]>([]);
  const [next, setNext] = useState("");
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const generation = useRef(0);

  useEffect(() => {
    if (!signedIn) return;
    void fetch("/gifs/status").then(r => setStatus(r.status === 200 ? r.data as GifStatus : { enabled: false }));
  }, [fetch, signedIn]);

  const load = useCallback(async (q: string, pos: string) => {
    const mine = ++generation.current;
    setLoading(true); setFailed(false);
    const r = await fetch("/gifs/search", { params: { q, ...(pos ? { pos } : {}) } });
    if (mine !== generation.current) return;
    setLoading(false);
    if (r.status !== 200) { setFailed(true); return; }
    const page = r.data as { items: Gif[]; next: string };
    setItems(list => pos ? [...list, ...page.items] : page.items);
    setNext(page.next || "");
  }, [fetch]);

  useEffect(() => {
    if (!status?.enabled) return;
    const t = window.setTimeout(() => void load(query.trim(), ""), query ? 350 : 0);
    return () => window.clearTimeout(t);
  }, [status, query, load]);

  if (!signedIn) return <p className="p-6 text-center text-sm text-muted-foreground">Sign in to send GIFs.</p>;
  if (!status) return <div className="grid h-full place-items-center"><Loader2 className="h-5 w-5 animate-spin text-muted-foreground" /></div>;
  if (!status.enabled) return (
    <div className="grid h-full place-items-center p-6 text-center">
      <div><p className="text-sm font-medium">GIFs aren't switched on yet</p><p className="mt-1 text-xs text-muted-foreground">The server owner can enable them by adding a GIPHY or Tenor API key.</p></div>
    </div>
  );
  return (
    <div className="flex h-full flex-col">
      <div className="relative p-2">
        <Search className="pointer-events-none absolute left-4 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
        <Input value={query} onChange={e => setQuery(e.target.value)} placeholder={`Search ${status.provider === "tenor" ? "Tenor" : "GIPHY"}`} aria-label="Search GIFs" className="pl-8" maxLength={100} />
      </div>
      <div className="min-h-0 flex-1 overflow-y-auto px-2">
        {failed && <p className="p-4 text-center text-sm text-muted-foreground">GIFs couldn't load. <button type="button" className="underline" onClick={() => void load(query.trim(), "")}>Retry</button></p>}
        {!failed && !loading && items.length === 0 && <p className="p-4 text-center text-sm text-muted-foreground">No GIFs found.</p>}
        <div className="columns-2 gap-1.5">
          {items.map(g => (
            <button key={g.id} type="button" disabled={busy} onClick={() => onSend(g.id)} aria-label={g.title ? `Send GIF: ${g.title}` : "Send GIF"}
              className="mb-1.5 block w-full overflow-hidden rounded-lg bg-muted focus-visible:outline focus-visible:outline-2" style={g.width && g.height ? { aspectRatio: `${g.width} / ${g.height}` } : undefined}>
              <img src={API_BASE + g.preview} alt="" loading="lazy" className="h-full w-full object-cover" />
            </button>
          ))}
        </div>
        {loading && <div className="grid place-items-center p-3"><Loader2 className="h-5 w-5 animate-spin text-muted-foreground" /></div>}
        {!loading && next && <Button type="button" variant="ghost" size="sm" className="mb-2 w-full" onClick={() => void load(query.trim(), next)}>Load more</Button>}
      </div>
      <p className="border-t border-border px-2 py-1 text-right text-[10px] font-semibold uppercase tracking-wide text-muted-foreground">{status.provider === "tenor" ? "Via Tenor" : "Powered by GIPHY"}</p>
    </div>
  );
}
