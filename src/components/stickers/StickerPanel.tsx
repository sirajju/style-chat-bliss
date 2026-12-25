import { saveLocalBlob } from "@/lib/native-file-save";
import type { BeginOutgoing, SendResult } from "@/lib/outgoing";
import { useCallback, useEffect, useRef, useState } from "react";
import { ArrowLeft, ArrowRight, ChevronLeft, Download, FolderPlus, ImagePlus, Loader2, Pencil, Search, Sticker, Trash2, Upload, X } from "lucide-react";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { sendFile, type OutgoingFile } from "@/lib/e2ee-send";
import { BUILTIN_STICKERS, builtinStickerPng, stickerUpload, stickerUrl, svgDataUrl } from "@/lib/stickers";
import { stickerPackFromArchive, stickersFromFiles } from "@/lib/sticker-import";
import { animatedWebpSize } from "@/lib/webp";
import {
  exportStickerPackZip,
  formatPackAttribution,
  MAX_STICKER_PACKS,
  moveStickerInOrder,
  safePackFilename,
  validatePackMeta,
  type StickerPack,
} from "@/lib/sticker-packs";

import { API_BASE } from "@/lib/api-base";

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

/** Composer button: stickers (built-in, your own, and custom packs) and GIF search. */
export function StickerPanel({ chatId, disabled, beginOutgoing }: { chatId?: string; disabled?: boolean; beginOutgoing?: BeginOutgoing }) {
  const [open, setOpen] = useState(false);
  const [tab, setTab] = useState<"stickers" | "gifs">("stickers");
  const [sending, setSending] = useState(false);
  const { toast } = useToast();
  const { fetch } = useAxios();

  const download = async (url: string, kind: "sticker" | "gif", name: string, mime: string): Promise<OutgoingFile> => {
    const r = await fetch(url, { responseType: "blob", timeout: 60000 });
    if (r.status !== 200 || !(r.data instanceof Blob)) throw { status: r.status, code: (r.data as { code?: string } | undefined)?.code };
    const h = ("headers" in r ? r.headers : {}) as Record<string, string | undefined>;
    const meta = kind === "gif" ? { width: Number(h["x-gif-width"]) || undefined, height: Number(h["x-gif-height"]) || undefined } : await imageSize(r.data);
    // Saved stickers may be animated WebP; keep their real type.
    if (kind === "sticker" && animatedWebpSize(new Uint8Array(await r.data.arrayBuffer()))) {
      return { data: new Blob([r.data], { type: "image/webp" }), name: "sticker.webp", mime: "image/webp", kind, meta };
    }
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
      <PopoverContent side="top" align="start" className="w-[min(23rem,calc(100vw-1.5rem))] overflow-hidden rounded-2xl p-0">
        <div className="flex border-b border-border" role="tablist">
          {(["stickers", "gifs"] as const).map(t => (
            <button key={t} type="button" role="tab" aria-selected={tab === t} onClick={() => setTab(t)}
              className={`min-h-10 flex-1 text-sm font-medium transition-colors ${tab === t ? "border-b-2 border-[var(--bliss-focus)] text-foreground" : "text-muted-foreground hover:text-foreground"}`}>
              {t === "stickers" ? "Stickers" : "GIFs"}
            </button>
          ))}
        </div>
        <div className="relative h-[23rem] max-h-[68vh]">
          {tab === "stickers"
            ? <StickerTab signedIn={!!chatId} busy={sending} onSendBuiltin={async svg => { if (!chatId) return; const finish = beginOutgoing?.(chatId, "Sticker"); setSending(true); try { const png = await builtinStickerPng(svg); await post("/stickers", png, { "Content-Type": "image/png" }, async () => ({ data: png, name: "sticker.png", mime: "image/png", kind: "sticker", meta: await imageSize(png) }), finish); } catch { finish?.({ status: 0, data: { code: "FILE_UNAVAILABLE" } }); toast({ title: "Not sent", variant: "destructive" }); } finally { setSending(false); } }}
                onSendSaved={id => void post("/stickers?" + new URLSearchParams({ id }), undefined, undefined, () => download("/stickers/" + encodeURIComponent(id), "sticker", "sticker.png", "image/png"))} />
            : <GifTab signedIn={!!chatId} busy={sending} onSend={id => void post("/gifs", { id }, undefined, () => download("/gifs/file?" + new URLSearchParams({ id }), "gif", "gif.mp4", "video/mp4"))} />}
          {sending && <div className="absolute inset-0 grid place-items-center bg-background/60" role="status" aria-label="Sending"><Loader2 className="h-6 w-6 animate-spin" /></div>}
        </div>
      </PopoverContent>
    </Popover>
  );
}

function StickerTab({ signedIn, busy, onSendBuiltin, onSendSaved }: { signedIn: boolean; busy: boolean; onSendBuiltin: (svg: string) => void; onSendSaved: (id: string) => void }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [mine, setMine] = useState<string[]>([]);
  const [packs, setPacks] = useState<StickerPack[]>([]);
  const [activePack, setActivePack] = useState<string>("all");
  const [managing, setManaging] = useState(false);
  const [creating, setCreating] = useState(false);
  const [exporting, setExporting] = useState(false);
  const [confirmDeletePack, setConfirmDeletePack] = useState<string | null>(null);
  const [assignStickerId, setAssignStickerId] = useState<string | null>(null);
  const [importing, setImporting] = useState<{ done: number; total: number } | null>(null);
  const [packForm, setPackForm] = useState<{ mode: "create" | "edit"; id?: string; name: string; author: string; license: string } | null>(null);
  const [savingPack, setSavingPack] = useState(false);
  const file = useRef<HTMLInputElement>(null);
  const pack = useRef<HTMLInputElement>(null);

  const selectedPack = activePack === "all" ? null : packs.find(p => p.id === activePack) ?? null;
  const visibleIds = selectedPack ? selectedPack.stickerIds : mine;

  const refreshPacks = useCallback(async () => {
    const r = await fetch("/sticker-packs");
    if (r.status === 200 && Array.isArray(r.data)) setPacks(r.data as StickerPack[]);
  }, [fetch]);

  useEffect(() => {
    if (!signedIn) return;
    void fetch("/stickers").then(r => { if (r.status === 200 && Array.isArray(r.data)) setMine(r.data as string[]); });
    void refreshPacks();
  }, [fetch, signedIn, refreshPacks]);

  const importStickers = async (picked: File[]) => {
    let items;
    let archiveMeta: { name: string; author: string; license: string } | null = null;
    try {
      if (picked.length === 1 && /\.(wastickers|zip)$/i.test(picked[0].name)) {
        const parsed = await stickerPackFromArchive(picked[0]);
        items = parsed.items;
        archiveMeta = {
          name: parsed.name || picked[0].name.replace(/\.(wastickers|zip)$/i, "").slice(0, 80) || "Imported pack",
          author: parsed.author,
          license: parsed.license,
        };
      } else {
        items = await stickersFromFiles(picked);
      }
    } catch (e) {
      toast({ title: "Couldn't import stickers", description: e instanceof Error ? e.message : undefined, variant: "destructive" });
      return;
    }
    if (!items.length) { toast({ title: "No stickers found", description: "Pick .webp stickers or a .wastickers pack.", variant: "destructive" }); return; }
    let targetPackId: string | null = selectedPack?.id ?? null;
    if (!targetPackId && archiveMeta) {
      if (packs.length >= MAX_STICKER_PACKS) {
        toast({ title: "Couldn't create pack", description: `You can keep up to ${MAX_STICKER_PACKS} packs. Delete one before importing.`, variant: "destructive" });
        return;
      }
      const check = validatePackMeta(archiveMeta);
      if (!check.ok || !check.value) {
        toast({ title: "Couldn't import pack", description: check.error || "Invalid pack details.", variant: "destructive" });
        return;
      }
      const cr = await fetch("/sticker-packs", { method: "POST", data: check.value });
      if (cr.status !== 201 || !(cr.data as StickerPack)?.id) {
        toast({ title: "Couldn't create pack", description: cr.status === 409 ? `You can keep up to ${MAX_STICKER_PACKS} packs.` : "Import stopped so attribution isn't lost.", variant: "destructive" });
        return;
      }
      const created = cr.data as StickerPack;
      setPacks(list => [created, ...list]);
      setActivePack(created.id);
      targetPackId = created.id;
    }
    setImporting({ done: 0, total: items.length });
    let added = 0, failed = 0, full = false;
    for (const [i, item] of items.entries()) {
      try {
        const up = await stickerUpload(item.file);
        const endpoint = targetPackId ? `/sticker-packs/${encodeURIComponent(targetPackId)}/stickers` : "/stickers";
        const r = await fetch(endpoint, { method: "POST", data: up.blob, headers: { "Content-Type": up.type }, timeout: 60000 });
        const id = (r.data as unknown as { id?: string })?.id;
        if ((r.status === 201 || r.status === 200) && id) {
          added++;
          setMine(list => [id, ...list.filter(x => x !== id)]);
        } else if (r.status === 409) { full = true; break; }
        else failed++;
      } catch { failed++; }
      setImporting({ done: i + 1, total: items.length });
    }
    if (targetPackId) await refreshPacks();
    setImporting(null);
    toast({
      title: added ? `Imported ${added} sticker${added === 1 ? "" : "s"}` : "No stickers imported",
      description: full ? "Sticker or pack limit reached. Remove some to import the rest." : failed ? `${failed} couldn't be read.` : undefined,
      variant: added ? undefined : "destructive",
    });
  };

  const create = async (picked: File) => {
    setCreating(true);
    try {
      const up = await stickerUpload(picked);
      const endpoint = selectedPack ? `/sticker-packs/${encodeURIComponent(selectedPack.id)}/stickers` : "/stickers";
      const r = await fetch(endpoint, { method: "POST", data: up.blob, headers: { "Content-Type": up.type }, timeout: 60000 });
      const id = (r.data as unknown as { id?: string })?.id;
      if ((r.status === 201 || r.status === 200) && id) {
        setMine(list => [id, ...list.filter(x => x !== id)]);
        if (selectedPack) {
          setPacks(list => list.map(p => p.id === selectedPack.id && !p.stickerIds.includes(id) ? { ...p, stickerIds: [...p.stickerIds, id] } : p));
        }
      } else {
        const code = (r.data as { code?: string } | undefined)?.code;
        toast({ title: "Sticker not saved", description: code === "STICKER_PACK_FULL" ? "This pack can hold up to 60 stickers." : r.status === 409 ? "You can keep up to 120 stickers. Remove some first." : "Try a different picture.", variant: "destructive" });
      }
    } catch (e) {
      toast({ title: "Sticker not saved", description: e instanceof Error ? e.message : undefined, variant: "destructive" });
    } finally {
      setCreating(false);
    }
  };

  const remove = async (id: string) => {
    if (selectedPack) {
      const r = await fetch(`/sticker-packs/${encodeURIComponent(selectedPack.id)}/stickers/${encodeURIComponent(id)}`, { method: "DELETE" });
      if (r.status === 200) setPacks(list => list.map(p => p.id === selectedPack.id ? { ...p, stickerIds: p.stickerIds.filter(x => x !== id) } : p));
      return;
    }
    const r = await fetch("/stickers/" + encodeURIComponent(id), { method: "DELETE" });
    if (r.status === 200) {
      setMine(list => list.filter(x => x !== id));
      setPacks(list => list.map(p => ({ ...p, stickerIds: p.stickerIds.filter(x => x !== id) })));
    }
  };

  const addExistingToPack = async (packId: string, stickerId: string) => {
    const r = await fetch(`/sticker-packs/${encodeURIComponent(packId)}/stickers`, { method: "POST", data: { stickerId } });
    if (r.status === 200 || r.status === 201) {
      setPacks(list => list.map(p => p.id === packId && !p.stickerIds.includes(stickerId) ? { ...p, stickerIds: [...p.stickerIds, stickerId] } : p));
      toast({ title: "Added to pack" });
      setAssignStickerId(null);
    } else {
      toast({ title: r.status === 409 ? "Pack is full (60 stickers)" : "Couldn't add to pack", variant: "destructive" });
    }
  };

  const moveInPack = async (id: string, delta: -1 | 1) => {
    if (!selectedPack) return;
    const next = moveStickerInOrder(selectedPack.stickerIds, id, delta);
    if (next === selectedPack.stickerIds) return;
    setPacks(list => list.map(p => p.id === selectedPack.id ? { ...p, stickerIds: next } : p));
    const r = await fetch(`/sticker-packs/${encodeURIComponent(selectedPack.id)}`, { method: "PATCH", data: { stickerIds: next } });
    if (r.status === 200 && (r.data as StickerPack)?.id) {
      const updated = r.data as StickerPack;
      setPacks(list => list.map(p => p.id === updated.id ? updated : p));
    } else {
      await refreshPacks();
    }
  };

  const savePackForm = async () => {
    if (!packForm) return;
    const checked = validatePackMeta(packForm);
    if (!checked.ok || !checked.value) { toast({ title: checked.error || "Invalid pack details.", variant: "destructive" }); return; }
    setSavingPack(true);
    try {
      if (packForm.mode === "create") {
        const r = await fetch("/sticker-packs", { method: "POST", data: checked.value });
        if (r.status === 201 && (r.data as StickerPack)?.id) {
          const created = r.data as StickerPack;
          setPacks(list => [created, ...list]);
          setActivePack(created.id);
          setPackForm(null);
        } else {
          toast({ title: "Couldn't create pack", description: r.status === 409 ? "You can keep up to 24 packs." : "Try again.", variant: "destructive" });
        }
      } else if (packForm.id) {
        const r = await fetch(`/sticker-packs/${encodeURIComponent(packForm.id)}`, { method: "PATCH", data: checked.value });
        if (r.status === 200 && (r.data as StickerPack)?.id) {
          const updated = r.data as StickerPack;
          setPacks(list => list.map(p => p.id === updated.id ? updated : p));
          setPackForm(null);
        } else {
          toast({ title: "Couldn't update pack", variant: "destructive" });
        }
      }
    } finally {
      setSavingPack(false);
    }
  };

  const deletePack = async (p: StickerPack) => {
    const r = await fetch(`/sticker-packs/${encodeURIComponent(p.id)}`, { method: "DELETE" });
    if (r.status === 200) {
      setPacks(list => list.filter(x => x.id !== p.id));
      if (activePack === p.id) setActivePack("all");
      setManaging(false);
      setConfirmDeletePack(null);
      toast({ title: `Deleted "${p.name}"`, description: "Your stickers remain in All." });
    } else {
      toast({ title: "Couldn't delete pack", variant: "destructive" });
    }
  };

  const exportPack = async (p: StickerPack) => {
    if (!p.stickerIds.length) { toast({ title: "Pack is empty" }); return; }
    setExporting(true);
    try {
      const files: Uint8Array[] = [];
      let missing = 0;
      for (const id of p.stickerIds) {
        const r = await fetch("/stickers/" + encodeURIComponent(id), { responseType: "blob", timeout: 60000 });
        if (r.status === 200 && r.data instanceof Blob) files.push(new Uint8Array(await r.data.arrayBuffer()));
        else missing++;
      }
      if (!files.length) throw new Error("No stickers could be read.");
      if (missing > 0) throw new Error(`${missing} sticker${missing === 1 ? "" : "s"} couldn't be downloaded. Export cancelled.`);
      const zip = exportStickerPackZip({ name: p.name, author: p.author, license: p.license }, files);
      const saved = await saveLocalBlob(zip, safePackFilename(p.name));
      if (saved === "cancelled") return;
      toast({ title: `Exported "${p.name}"`, description: "Share it in an encrypted chat as a file." });
    } catch (e) {
      toast({ title: "Couldn't export pack", description: e instanceof Error ? e.message : undefined, variant: "destructive" });
    } finally {
      setExporting(false);
    }
  };

  // Dedicated full-panel subview for creating or editing a pack (no cramped inline inputs).
  if (packForm) {
    return (
      <div className="flex h-full flex-col p-4">
        <div className="mb-4 flex items-center gap-2">
          <button type="button" onClick={() => setPackForm(null)} aria-label="Back to stickers"
            className="grid h-8 w-8 place-items-center rounded-lg text-muted-foreground hover:bg-muted hover:text-foreground">
            <ChevronLeft className="h-4 w-4" />
          </button>
          <h4 className="text-sm font-semibold">{packForm.mode === "create" ? "New sticker pack" : "Edit pack details"}</h4>
        </div>
        <div className="space-y-3">
          <label className="block space-y-1">
            <span className="text-xs font-medium text-muted-foreground">Pack name</span>
            <Input value={packForm.name} onChange={e => setPackForm(f => f ? { ...f, name: e.target.value } : f)} placeholder="e.g. Daily Moods" maxLength={80} className="h-10" />
          </label>
          <label className="block space-y-1">
            <span className="text-xs font-medium text-muted-foreground">Author (optional)</span>
            <Input value={packForm.author} onChange={e => setPackForm(f => f ? { ...f, author: e.target.value } : f)} placeholder="Creator name" maxLength={80} className="h-10" />
          </label>
          <label className="block space-y-1">
            <span className="text-xs font-medium text-muted-foreground">License or source (optional)</span>
            <Input value={packForm.license} onChange={e => setPackForm(f => f ? { ...f, license: e.target.value } : f)} placeholder="e.g. CC-BY-4.0" maxLength={120} className="h-10" />
          </label>
        </div>
        <div className="mt-auto flex justify-end gap-2 pt-4">
          <Button type="button" variant="ghost" className="min-h-10" onClick={() => setPackForm(null)}>Cancel</Button>
          <Button type="button" className="min-h-10" disabled={savingPack} onClick={() => void savePackForm()}>
            {savingPack ? "Saving…" : packForm.mode === "create" ? "Create pack" : "Save changes"}
          </Button>
        </div>
      </div>
    );
  }

  // Dedicated full-panel picker for adding an existing saved sticker into a pack.
  if (assignStickerId) {
    return (
      <div className="flex h-full flex-col p-4">
        <div className="mb-3 flex items-center gap-2">
          <button type="button" onClick={() => setAssignStickerId(null)} aria-label="Back to stickers"
            className="grid h-8 w-8 place-items-center rounded-lg text-muted-foreground hover:bg-muted hover:text-foreground">
            <ChevronLeft className="h-4 w-4" />
          </button>
          <h4 className="text-sm font-semibold">Add sticker to pack</h4>
        </div>
        <div className="min-h-0 flex-1 space-y-1 overflow-y-auto">
          {packs.map(p => (
            <button key={p.id} type="button" onClick={() => void addExistingToPack(p.id, assignStickerId)}
              className="bliss-row-focus flex min-h-11 w-full items-center justify-between rounded-lg border border-border px-3 text-left text-sm hover:bg-muted">
              <span className="truncate font-medium">{p.name}</span>
              <span className="text-xs text-muted-foreground">{p.stickerIds.length}</span>
            </button>
          ))}
        </div>
      </div>
    );
  }

  const cell = "relative grid aspect-square place-items-center rounded-lg p-1 hover:bg-muted focus-visible:outline focus-visible:outline-2 disabled:opacity-50";
  const attribution = selectedPack ? formatPackAttribution(selectedPack) : "";
  return (
    <div className="h-full overflow-y-auto p-3">
      {signedIn && <>
        <div className="mb-2.5 flex items-center gap-1.5 overflow-x-auto pb-1">
          <button type="button" onClick={() => { setActivePack("all"); setManaging(false); setConfirmDeletePack(null); }}
            className={`min-h-8 shrink-0 rounded-full px-3 text-xs font-medium transition-colors ${activePack === "all" ? "bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]" : "bg-muted text-muted-foreground hover:text-foreground"}`}>
            All
          </button>
          {packs.map(p => (
            <button key={p.id} type="button" onClick={() => { setActivePack(p.id); setManaging(false); setConfirmDeletePack(null); }}
              className={`min-h-8 max-w-[9rem] shrink-0 truncate rounded-full px-3 text-xs font-medium transition-colors ${activePack === p.id ? "bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]" : "bg-muted text-muted-foreground hover:text-foreground"}`}
              title={p.name}>
              {p.name}
            </button>
          ))}
          {packs.length < MAX_STICKER_PACKS && (
            <button type="button" onClick={() => setPackForm({ mode: "create", name: "", author: "", license: "" })}
              aria-label="New sticker pack" title="New sticker pack"
              className="grid h-8 w-8 shrink-0 place-items-center rounded-full border border-dashed border-border text-muted-foreground hover:bg-muted hover:text-foreground">
              <FolderPlus className="h-4 w-4" />
            </button>
          )}
        </div>
        <div className="mb-2 flex items-center justify-between gap-2 px-0.5">
          <div className="min-w-0">
            <h4 className="truncate text-xs font-semibold text-muted-foreground">{selectedPack ? selectedPack.name : "My stickers"}</h4>
            {attribution && <p className="truncate text-[11px] text-muted-foreground">{attribution}</p>}
          </div>
          <div className="flex shrink-0 items-center gap-1">
            {selectedPack && (
              <>
                <button type="button" disabled={exporting || !selectedPack.stickerIds.length} onClick={() => void exportPack(selectedPack)}
                  aria-label="Export pack" title="Export pack (.zip)" className="grid h-8 w-8 place-items-center rounded-lg text-muted-foreground hover:bg-muted hover:text-foreground disabled:opacity-40">
                  {exporting ? <Loader2 className="h-4 w-4 animate-spin" /> : <Upload className="h-4 w-4" />}
                </button>
                <button type="button" onClick={() => setPackForm({ mode: "edit", id: selectedPack.id, name: selectedPack.name, author: selectedPack.author, license: selectedPack.license })}
                  aria-label="Edit pack details" title="Edit pack details" className="grid h-8 w-8 place-items-center rounded-lg text-muted-foreground hover:bg-muted hover:text-foreground">
                  <Pencil className="h-4 w-4" />
                </button>
                <button type="button" onClick={() => setConfirmDeletePack(selectedPack.id)}
                  aria-label="Delete pack" title="Delete pack (keeps stickers)" className="grid h-8 w-8 place-items-center rounded-lg text-muted-foreground hover:bg-muted hover:text-destructive">
                  <Trash2 className="h-4 w-4" />
                </button>
              </>
            )}
            {visibleIds.length > 0 && (
              <button type="button" className="min-h-8 rounded-lg px-2 text-xs font-medium text-[var(--bliss-selected-text)] hover:bg-muted" onClick={() => setManaging(m => !m)}>
                {managing ? "Done" : "Edit"}
              </button>
            )}
          </div>
        </div>
        {selectedPack && confirmDeletePack === selectedPack.id && (
          <div className="mb-2.5 flex flex-wrap items-center justify-between gap-2 rounded-xl border border-destructive/40 bg-destructive/5 p-2.5 text-xs">
            <span className="font-medium">Delete &ldquo;{selectedPack.name}&rdquo;? Stickers stay in All.</span>
            <div className="flex gap-1.5">
              <Button type="button" variant="outline" size="sm" className="h-7 px-2 text-xs" onClick={() => setConfirmDeletePack(null)}>Cancel</Button>
              <Button type="button" variant="destructive" size="sm" className="bliss-danger-button h-7 px-2 text-xs" onClick={() => void deletePack(selectedPack)}>Delete</Button>
            </div>
          </div>
        )}
        <div className="mb-3 grid grid-cols-4 gap-1.5">
          <button type="button" className={`${cell} border-2 border-dashed border-border text-muted-foreground`} disabled={creating} onClick={() => file.current?.click()} aria-label="Make a sticker from a picture" title="Make a sticker from a picture">
            {creating ? <Loader2 className="h-5 w-5 animate-spin" /> : <ImagePlus className="h-5 w-5" />}
          </button>
          {visibleIds.map((id, idx) => (
            <div key={id} className="relative">
              <button type="button" className={cell + " w-full"} disabled={busy || managing} onClick={() => onSendSaved(id)} aria-label="Send your sticker">
                <img src={stickerUrl(id)} alt="" loading="lazy" className="h-full w-full object-contain" />
              </button>
              {managing && (
                <>
                  <button type="button" onClick={() => void remove(id)} aria-label={selectedPack ? "Remove from pack" : "Remove sticker"}
                    className="absolute -right-1 -top-1 grid h-6 w-6 place-items-center rounded-full bg-foreground text-background shadow"><X className="h-3.5 w-3.5" /></button>
                  {!selectedPack && packs.length > 0 && (
                    <button type="button" onClick={() => setAssignStickerId(id)} aria-label="Add to pack" title="Add to pack"
                      className="absolute -left-1 -top-1 grid h-6 w-6 place-items-center rounded-full bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)] shadow"><FolderPlus className="h-3.5 w-3.5" /></button>
                  )}
                  {selectedPack && visibleIds.length > 1 && (
                    <div className="absolute inset-x-0 bottom-0 flex justify-between px-0.5">
                      <button type="button" disabled={idx === 0} onClick={() => void moveInPack(id, -1)} aria-label="Move sticker earlier"
                        className="grid h-6 w-6 place-items-center rounded-full bg-background/95 text-foreground shadow disabled:opacity-30"><ArrowLeft className="h-3 w-3" /></button>
                      <button type="button" disabled={idx === visibleIds.length - 1} onClick={() => void moveInPack(id, 1)} aria-label="Move sticker later"
                        className="grid h-6 w-6 place-items-center rounded-full bg-background/95 text-foreground shadow disabled:opacity-30"><ArrowRight className="h-3 w-3" /></button>
                    </div>
                  )}
                </>
              )}
            </div>
          ))}
        </div>
        <button type="button" disabled={!!importing} onClick={() => pack.current?.click()}
          className="mb-3 flex min-h-11 w-full items-center gap-2.5 rounded-xl border border-border px-3 py-2 text-left text-xs hover:bg-muted focus-visible:outline focus-visible:outline-2 disabled:opacity-60">
          {importing ? <Loader2 className="h-4 w-4 shrink-0 animate-spin text-[var(--bliss-selected-text)]" /> : <Download className="h-4 w-4 shrink-0 text-[var(--bliss-selected-text)]" />}
          <span className="min-w-0 flex-1">
            <span className="block font-medium text-foreground">{importing ? `Importing ${importing.done} of ${importing.total}…` : "Import from WhatsApp"}</span>
            {!importing && <span className="block text-muted-foreground">.webp stickers or a .wastickers pack</span>}
          </span>
        </button>
        <input ref={file} type="file" hidden accept="image/png,image/jpeg,image/webp,image/gif" onChange={e => { const f = e.target.files?.[0]; e.target.value = ""; if (f) void create(f); }} />
        <input ref={pack} type="file" hidden multiple accept=".webp,.png,.wastickers,.zip,image/webp,image/png,application/zip" onChange={e => { const fs = Array.from(e.target.files || []); e.target.value = ""; if (fs.length) void importStickers(fs); }} />
      </>}
      <h4 className="mb-1 px-0.5 text-xs font-semibold text-muted-foreground">Blip</h4>
      <div className="grid grid-cols-4 gap-1.5">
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
      <div><p className="text-sm font-medium">GIFs aren&apos;t switched on yet</p><p className="mt-1 text-xs text-muted-foreground">The server owner can enable them by adding a GIPHY or Tenor API key.</p></div>
    </div>
  );
  return (
    <div className="flex h-full flex-col">
      <div className="relative p-2">
        <Search className="pointer-events-none absolute left-4 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
        <Input value={query} onChange={e => setQuery(e.target.value)} placeholder={`Search ${status.provider === "tenor" ? "Tenor" : "GIPHY"}`} aria-label="Search GIFs" className="pl-8" maxLength={100} />
      </div>
      <div className="min-h-0 flex-1 overflow-y-auto px-2">
        {failed && <p className="p-4 text-center text-sm text-muted-foreground">GIFs couldn&apos;t load. <button type="button" className="underline" onClick={() => void load(query.trim(), "")}>Retry</button></p>}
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
