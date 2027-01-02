import { useCallback, useEffect, useRef, useState } from "react";
import { ArrowUp } from "lucide-react";
import { MessagesArea } from "@/components/MessagesArea";
import { useTheme, type Accent } from "@/contexts/ThemeContext";
import { EMOJI_PACKS, splitPackedText, emojiSprite } from "@/lib/emoji/packs";
import type { Message } from "@/pages/Index";
import { verifySequence, withinDeadline } from "@/lib/n0-readiness";
import { REVEAL_MESSAGE } from "@/lib/message-sync";

interface BenchmarkMediaEntry {
  name: string;
  width: number;
  height: number;
  bytes: number;
}

interface BenchmarkMessageRow {
  id: number;
  text: string;
  isOwn: boolean;
  time: string;
  day: string;
  status: "sent" | "delivered" | "read";
  media: string | null;
}

interface BenchmarkDataset {
  version: number;
  messageCount: number;
  mediaMessageCount: number;
  mediaFiles: BenchmarkMediaEntry[];
  messages: BenchmarkMessageRow[];
}

const BENCHMARK_MEDIA = import.meta.glob<string>("../../shared/assets/benchmark-media/*.png", {
  eager: true,
  query: "?url",
  import: "default",
});

const ACCENTS: { id: Accent; label: string }[] = [
  { id: "emerald", label: "Emerald" },
  { id: "blue", label: "Blue" },
  { id: "violet", label: "Violet" },
  { id: "rose", label: "Rose" },
  { id: "amber", label: "Amber" },
  { id: "slate", label: "Slate" },
];

const noop = () => {};
function reportComposerFocus(state: 'gained' | 'lost') {
  const bridge = (window as unknown as { Capacitor?: { Plugins?: { BlissN0Benchmark?: { reportFocus(input: { state: string }): Promise<void> } } } }).Capacitor?.Plugins?.BlissN0Benchmark;
  if (bridge) void bridge.reportFocus({state}).catch(() => {});
}

function parseSentAtSeconds(day: string, time: string, fallbackIndex: number): number {
  const parsed = Date.parse(`${day} ${time}`);
  if (Number.isFinite(parsed)) return Math.floor(parsed / 1000);
  return 1797584400 + fallbackIndex * 420;
}

function waitForImageReady(img: HTMLImageElement, label: string): Promise<void> {
  const verifyDecode = (): Promise<void> => {
    if (img.naturalWidth <= 0) {
      return Promise.reject(new Error(`Image failed to load (${label})`));
    }
    if (typeof img.decode !== "function") return Promise.resolve();
    return img.decode().then(() => {
      if (img.naturalWidth <= 0) throw new Error(`Image decoded empty (${label})`);
    });
  };
  if (img.complete) return verifyDecode();
  return new Promise<void>((resolve, reject) => {
    const cleanup = () => {
      img.removeEventListener("load", onLoad);
      img.removeEventListener("error", onError);
    };
    const onLoad = () => {
      cleanup();
      verifyDecode().then(resolve, reject);
    };
    const onError = () => {
      cleanup();
      reject(new Error(`Image error event (${label})`));
    };
    img.addEventListener("load", onLoad, { once: true });
    img.addEventListener("error", onError, { once: true });
  });
}

function waitForSheetUrl(url: string): Promise<void> {
  const img = new Image();
  img.decoding = "async";
  img.src = url;
  return waitForImageReady(img, url);
}

const READINESS_TIMEOUT_MS = 10_000;

function nextFrame(): Promise<void> {
  return new Promise(resolve => window.requestAnimationFrame(() => resolve()));
}

/**
 * Isolated N0 Capacitor benchmark harness (only reachable when built with
 * VITE_N0_BENCHMARK=1). Consumes the exact shared 500-message JSON dataset,
 * 6 real PNGs, and Bliss production rendering components (MessagesArea,
 * MessageBubble, MediaTile, LoadingMediaImage, PackedEmojiText).
 */
export default function N0Benchmark() {
  const { dark, setTheme, appearance, updateAppearance, emojiPack, setEmojiPack } = useTheme();
  const [messages, setMessages] = useState<Message[]>([]);
  const [expectedRows, setExpectedRows] = useState<BenchmarkMessageRow[]>([]);
  const [draft, setDraft] = useState("");
  const composerRef = useRef<HTMLInputElement>(null);
  const [ttfdMs, setTtfdMs] = useState<number | null>(null);
  const [ttfdError, setTtfdError] = useState<string | null>(null);
  const mountTimeRef = useRef<number>(performance.now());
  const datasetStartRef = useRef<number>(0);
  const reportedRef = useRef(false);

  useEffect(() => {
    let active = true;
    datasetStartRef.current = performance.now();
    void import("../../shared/protocol/benchmark-dataset-v1.json").then(mod => {
      if (!active) return;
      const dataset = (mod.default ?? mod) as BenchmarkDataset;
      const mediaMeta = new Map(dataset.mediaFiles.map(file => [file.name, file]));
      if (dataset.version !== 1 || dataset.messageCount !== 500 || dataset.messages.length !== 500 ||
          new Set(dataset.messages.map(row => row.id)).size !== 500 ||
          dataset.messages.filter(row => row.media !== null).length !== dataset.mediaMessageCount) {
        throw new Error("Unexpected benchmark dataset");
      }
      const mapped: Message[] = dataset.messages.map((row, idx) => {
        const mediaUrl = row.media ? BENCHMARK_MEDIA[`../../shared/assets/benchmark-media/${row.media}`] : undefined;
        const info = row.media ? mediaMeta.get(row.media) : undefined;
        if (row.media && (!mediaUrl || !info)) throw new Error(`Missing dataset media: ${row.media}`);
        const attachment = row.media && mediaUrl && info
          ? ({
              name: info.name,
              size: info.bytes,
              mime: "image/png",
              inline: true,
              width: info.width,
              height: info.height,
              benchmarkSrc: mediaUrl,
            } as unknown as Message["attachment"])
          : undefined;
        return {
          id: String(row.id),
          text: row.text,
          timestamp: row.time,
          sentAt: parseSentAtSeconds(row.day, row.time, idx),
          isOwn: row.isOwn,
          status: row.status,
          attachment,
        };
      });
      setExpectedRows(dataset.messages);
      setMessages(mapped);
    }).catch(err => {
      if (!active || reportedRef.current) return;
      reportedRef.current = true;
      setTtfdError("dataset-failed");
      console.error("BLISS_TTFD_FAILED reason=dataset-failed", err);
    });
    return () => { active = false; };
  }, []);

  // The non-virtualized production list must contain every dataset row in order.
  // Only then derive the decode workload from intersecting rows, using the
  // original JSON (not the existence of rendered media or glyph elements).
  useEffect(() => {
    if (!expectedRows.length || reportedRef.current) return;
    const controller = new AbortController();
    const { signal } = controller;
    const deadline = performance.now() + READINESS_TIMEOUT_MS;
    const remaining = () => Math.max(0, deadline - performance.now());
    const bounded = <T,>(promise: Promise<T>) => withinDeadline(promise, remaining(), signal);
    const fail = (reason: string, detail?: unknown) => {
      if (signal.aborted || reportedRef.current) return;
      reportedRef.current = true;
      setTtfdError(reason);
      const msg = detail instanceof Error ? detail.message : String(detail ?? "");
      console.error(`BLISS_TTFD_FAILED reason=${reason}${msg ? ` detail=${msg}` : ""}`);
    };
    const expectedIds = expectedRows.map(row => String(row.id));
    const expectedById = new Map(expectedRows.map(row => [String(row.id), row]));
    // Dataset v1 uses plain text and captions (no formatting or links).
    const expectedGlyphs = new Map(expectedRows.map(row => [
      String(row.id), splitPackedText(row.text, emojiPack).filter(part => part.packed).map(part => part.text),
    ]));

    void (async () => {
      let stage = "missing-expected-rows";
      try {
        await bounded(nextFrame());
        const viewport = document.querySelector<HTMLElement>("[data-chat-history-viewport]");
        if (!viewport) throw new Error("missing viewport");
        // The chat shows its newest rows first. Ask for the whole history, as a jump to the oldest message does.
        window.dispatchEvent(new CustomEvent(REVEAL_MESSAGE, { detail: { id: expectedIds[0] } }));
        while (viewport.querySelectorAll("[data-message]").length < expectedIds.length) await bounded(nextFrame());
        viewport.scrollTop = viewport.scrollHeight;
        await bounded(nextFrame());

        const collect = () => {
          stage = "missing-expected-rows";
          const rows = Array.from(viewport.querySelectorAll<HTMLElement>("[data-message]"));
          verifySequence(expectedIds, rows.map(row => row.dataset.message ?? ""), "message rows");
          const bounds = viewport.getBoundingClientRect();
          const visible = rows.filter(el => {
            const r = el.getBoundingClientRect();
            return r.width > 0 && r.height > 0 && r.bottom > bounds.top && r.top < bounds.bottom;
          });
          if (!visible.length || visible.at(-1)?.dataset.message !== expectedIds.at(-1)) {
            throw new Error("last dataset row not visible");
          }
          stage = "missing-expected-media-or-glyph";
          const imgs: { id: string; img: HTMLImageElement }[] = [];
          const sheets = new Set<string>();
          const glyphElements: HTMLElement[] = [];
          for (const el of visible) {
            const id = el.dataset.message!;
            const row = expectedById.get(id)!;
            if (row.media) {
              const expectedUrl = BENCHMARK_MEDIA[`../../shared/assets/benchmark-media/${row.media}`];
              const img = el.querySelector<HTMLImageElement>("[data-media-frame] img");
              if (!img || !expectedUrl || img.src !== new URL(expectedUrl, document.baseURI).href) {
                throw new Error(`missing/wrong media for ${id}`);
              }
              imgs.push({ id, img });
            }
            const glyphs = Array.from(el.querySelectorAll<HTMLElement>("[data-emoji-glyph]"));
            const expected = expectedGlyphs.get(id)!;
            verifySequence(expected, glyphs.map(glyph => glyph.textContent ?? ""), `glyphs for ${id}`);
            for (let i = 0; i < expected.length; i++) {
              const glyph = glyphs[i];
              const style = emojiSprite(expected[i], emojiPack);
              const bg = getComputedStyle(glyph).backgroundImage;
              const expectedImage = style?.backgroundImage.match(/url\(["']?([^"')]+)["']?\)/)?.[1];
              const actualImage = bg.match(/url\(["']?([^"')]+)["']?\)/)?.[1];
              if (!expectedImage || !actualImage || glyph.dataset.emojiPack !== emojiPack ||
                  new URL(expectedImage, document.baseURI).href !== new URL(actualImage, document.baseURI).href ||
                  glyph.getBoundingClientRect().width <= 0 || glyph.getBoundingClientRect().height <= 0) {
                throw new Error(`missing/wrong emoji sheet for ${id}:${expected[i]}`);
              }
              sheets.add(new URL(actualImage, document.baseURI).href);
              glyphElements.push(glyph);
            }
          }
          return { ids: visible.map(el => el.dataset.message!), imgs, sheets, glyphElements };
        };

        let result: ReturnType<typeof collect>;
        while (true) {
          if (signal.aborted) return;
          try { result = collect(); }
          catch (err) {
            if (remaining() <= 0) throw err;
            await bounded(nextFrame());
            continue;
          }
          stage = "decode-failed-or-timeout";
          await bounded(Promise.all([
            ...result.imgs.map(({ id, img }) => waitForImageReady(img, `msg-${id}`)),
            ...Array.from(result.sheets).map(waitForSheetUrl),
          ]));
          await bounded(nextFrame());
          // Images can resize rows. Recompute the visible workload on the
          // post-decode frame; never report for a stale viewport or replaced node.
          let after: ReturnType<typeof collect>;
          try { after = collect(); }
          catch (err) {
            if (remaining() <= 0) throw err;
            continue;
          }
          if (result.ids.join(",") === after.ids.join(",") &&
              result.imgs.length === after.imgs.length &&
              result.imgs.every((item, i) => item.img === after.imgs[i].img && item.img.naturalWidth > 0 &&
                getComputedStyle(item.img).opacity === "1" && !item.img.closest("[data-media-frame]")?.querySelector("[data-media-load-state], [data-media-thumbnail-state]")) &&
              result.glyphElements.every((glyph, i) => glyph === after.glyphElements[i])) break;
          if (remaining() <= 0) throw new Error("viewport did not stabilize");
          await bounded(nextFrame());
        }
        if (signal.aborted || reportedRef.current) return;
        reportedRef.current = true;
        const now = performance.now();
        const fromNav = Math.round(now);
        const fromMount = Math.round(now - mountTimeRef.current);
        const fromDataset = Math.round(now - datasetStartRef.current);
        performance.mark("bliss-n0-ttfd");
        setTtfdMs(fromNav);
        console.info(`BLISS_TTFD_MS=${fromNav} BLISS_TTFD_MOUNT_MS=${fromMount} BLISS_TTFD_DATA_MS=${fromDataset} media=${result.imgs.length} emojiSheets=${result.sheets.size}`);
        // Native OS startup clock is separate from the JavaScript diagnostic.
        const capacitor = (window as unknown as { Capacitor?: {
          getPlatform?: () => string;
          Plugins?: { BlissN0Benchmark?: { reportReady(): Promise<void> } };
        } }).Capacitor;
        if (capacitor?.getPlatform?.() === "android") {
          try {
            const bridge = capacitor.Plugins?.BlissN0Benchmark;
            if (!bridge) throw new Error("benchmark-only bridge missing");
            await withinDeadline(bridge.reportReady(), 5000, signal);
            console.info("BLISS_N0_OS_READY");
          } catch (err) {
            if (!signal.aborted) console.error("BLISS_N0_OS_FAILED", err);
          }
        }
      } catch (err) { fail(stage, err); }
    })();
    return () => controller.abort();
  }, [expectedRows, emojiPack]);

  // Edge-only telemetry for the isolated ADB workload. Never log each
  // frame or scroll offset; the runner requires actual first/last rows.
  useEffect(() => {
    if (ttfdMs === null || ttfdError || messages.length !== 500) return;
    const viewport = document.querySelector<HTMLElement>("[data-chat-history-viewport]");
    if (!viewport) return;
    const capacitor = (window as unknown as { Capacitor?: {
      Plugins?: { BlissN0Benchmark?: { reportEdge(input: {edge: string; pack: string; theme: string; accent: string}): Promise<void> } };
    } }).Capacitor;
    const bridge = capacitor?.Plugins?.BlissN0Benchmark;
    let last = "";
    let frame: number | null = null;
    const update = () => {
      frame = null;
      const rect = viewport.getBoundingClientRect();
      const intersects = (id: string) => {
        const row = viewport.querySelector<HTMLElement>(`[data-message="${id}"]`);
        const bounds = row?.getBoundingClientRect();
        return !!bounds && bounds.height > 0 && bounds.bottom > rect.top && bounds.top < rect.bottom;
      };
      const edge = viewport.scrollTop <= 2 && intersects("1") ? "top" :
        viewport.scrollHeight - viewport.clientHeight - viewport.scrollTop <= 2 && intersects("500") ? "bottom" : "";
      if (edge === last) return;
      last = edge;
      if (edge) {
        if (bridge) void bridge.reportEdge({edge, pack: emojiPack, theme: dark ? "dark" : "light", accent: appearance.accent}).catch(() => {});
        else console.info(`BLISS_N0_SCROLL_EDGE=${edge} pack=${emojiPack} theme=${dark ? "dark" : "light"} accent=${appearance.accent}`);
      }
    };
    const schedule = () => { if (frame === null) frame = requestAnimationFrame(update); };
    viewport.addEventListener("scroll", schedule, { passive: true });
    schedule();
    return () => {
      viewport.removeEventListener("scroll", schedule);
      if (frame !== null) cancelAnimationFrame(frame);
    };
  }, [ttfdMs, ttfdError, messages.length, emojiPack, dark, appearance.accent]);

  const cycleEmojiPack = useCallback(() => {
    const idx = EMOJI_PACKS.findIndex(p => p.id === emojiPack);
    setEmojiPack(EMOJI_PACKS[(idx + 1) % EMOJI_PACKS.length].id);
  }, [emojiPack, setEmojiPack]);

  const cycleAccent = useCallback(() => {
    const idx = ACCENTS.findIndex(a => a.id === appearance.accent);
    updateAppearance({ accent: ACCENTS[(idx + 1) % ACCENTS.length].id });
  }, [appearance.accent, updateAppearance]);

  const sendMessage = useCallback(() => {
    const text = draft.trim();
    if (!text) return;
    setMessages(prev => [
      ...prev,
      {
        id: String(prev.length ? Number(prev[prev.length - 1].id) + 1 : 1),
        text,
        timestamp: "Now",
        sentAt: Math.floor(Date.now() / 1000),
        isOwn: true,
        status: "sent",
      },
    ]);
    setDraft("");
  }, [draft]);

  const activePackLabel = EMOJI_PACKS.find(p => p.id === emojiPack)?.label ?? emojiPack;
  const activeAccentLabel = ACCENTS.find(a => a.id === appearance.accent)?.label ?? appearance.accent;

  return (
    <div
      data-n0-benchmark
      data-n0-ttfd-ms={ttfdMs ?? undefined}
      data-n0-ttfd-error={ttfdError ?? undefined}
      className="flex h-[100dvh] w-full flex-col bg-background text-foreground pt-[env(safe-area-inset-top)] pb-[env(safe-area-inset-bottom)]"
    >
      <header className="flex shrink-0 items-center gap-2 border-b border-border bg-background px-3 py-2.5">
        <div className="grid h-10 w-10 shrink-0 place-items-center rounded-full bg-gradient-to-br from-emerald-500 to-teal-700 text-base font-bold text-white">
          B
        </div>
        <div className="min-w-0 flex-1">
          <h1 className="truncate text-[18px] font-semibold leading-tight">Bliss N0 Web</h1>
          <p className="truncate text-xs text-muted-foreground">
            {messages.length ? `3A · ${activePackLabel} · ${messages.length} msgs` : "Loading dataset…"}
          </p>
        </div>
        <button
          type="button"
          aria-label={`N0 pack ${emojiPack}`}
          onClick={cycleEmojiPack}
          className="h-[34px] shrink-0 rounded-[10px] bg-muted px-2 text-[11px] font-medium text-foreground"
        >
          {activePackLabel}
        </button>
        <button
          type="button"
          aria-label={`N0 accent ${appearance.accent}`}
          onClick={cycleAccent}
          className="h-[34px] shrink-0 rounded-[10px] bg-[var(--bliss-selected)] px-2 text-[11px] font-medium text-[var(--bliss-selected-text)]"
        >
          {activeAccentLabel}
        </button>
        <button
          type="button"
          aria-label={`N0 theme ${dark ? "dark" : "light"}`}
          onClick={() => setTheme(dark ? "light" : "dark")}
          className="h-[34px] shrink-0 rounded-[10px] bg-muted px-2 text-[11px] font-medium text-foreground"
        >
          {dark ? "Light" : "Dark"}
        </button>
      </header>

      {!messages.length ? (
        <div className="grid flex-1 place-items-center text-sm text-muted-foreground">
          Loading 500-message benchmark dataset…
        </div>
      ) : (
        <MessagesArea
          selection={null}
          toggle={noop}
          messages={messages}
          chatId="n0-benchmark"
          encrypted={false}
          onEditMessage={noop}
          onDeleteMessage={noop}
          onRestoreMessage={noop}
          onCopyMessage={noop}
          onReplyMessage={noop}
          onForwardMessage={noop}
          onPinMessage={noop}
          onShareMessage={noop}
          onBookmarkMessage={noop}
          onReportMessage={noop}
          onMessageInfo={noop}
          onDownloadMessage={noop}
          onPreviewMessage={noop}
        />
      )}

      <footer className="flex shrink-0 items-center gap-2 border-t border-border bg-background px-2.5 py-2">
        <input
          ref={composerRef}
          type="text"
          value={draft}
          onChange={e => setDraft(e.target.value)}
          onFocus={() => reportComposerFocus('gained')}
          onBlur={() => reportComposerFocus('lost')}
          onKeyDown={e => { if (e.key === "Enter") sendMessage(); }}
          placeholder="Message"
          aria-label="N0 composer"
          className="h-11 min-w-0 flex-1 rounded-full bg-muted px-4 text-sm text-foreground placeholder:text-muted-foreground focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring"
        />
        <button
          type="button"
          aria-label="N0 send"
          disabled={!draft.trim() || !messages.length}
          onPointerDown={e => { if (document.activeElement === composerRef.current) e.preventDefault(); }}
          onClick={sendMessage}
          className="grid h-11 w-11 shrink-0 place-items-center rounded-full bg-[var(--bliss-focus)] text-white disabled:bg-muted disabled:text-muted-foreground"
        >
          <ArrowUp className="h-5 w-5" aria-hidden="true" />
        </button>
      </footer>
    </div>
  );
}
