import { useCallback, useEffect, useRef, useState } from "react";
import { ArrowUp } from "lucide-react";
import { MessagesArea } from "@/components/MessagesArea";
import { useTheme, type Accent } from "@/contexts/ThemeContext";
import { EMOJI_PACKS } from "@/lib/emoji/packs";
import type { Message } from "@/pages/Index";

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

const EXPECTED_MEDIA_TIMEOUT_MS = 10_000;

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
  const [draft, setDraft] = useState("");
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
      const mapped: Message[] = dataset.messages.map((row, idx) => {
        const mediaUrl = row.media ? BENCHMARK_MEDIA[`../../shared/assets/benchmark-media/${row.media}`] : undefined;
        const info = row.media ? mediaMeta.get(row.media) : undefined;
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
      setMessages(mapped);
    });
    return () => { active = false; };
  }, []);

  // Strict TTFD criteria aligned with the native Compose prototype:
  // 1) Wait for dataset render & scroll to bottom.
  // 2) Verify ALL expected visible media messages actually mounted an <img> with src.
  // 3) Require every expected visible image & emoji sprite sheet to decode cleanly
  //    (errors/missing assets FAIL the measurement instead of reporting readiness).
  // 4) Present one post-decode frame before emitting BLISS_TTFD_*.
  useEffect(() => {
    if (!messages.length || reportedRef.current) return;
    let cancelled = false;
    const messageById = new Map(messages.map(m => [m.id, m]));

    const fail = (reason: string, detail?: unknown) => {
      if (cancelled || reportedRef.current) return;
      reportedRef.current = true;
      const msg = detail instanceof Error ? detail.message : String(detail ?? "");
      setTtfdError(reason);
      console.error(`BLISS_TTFD_FAILED reason=${reason}${msg ? ` detail=${msg}` : ""}`);
    };

    void (async () => {
      await nextFrame();
      if (cancelled) return;
      const viewport = document.querySelector<HTMLElement>("[data-chat-history-viewport]");
      if (!viewport) {
        fail("missing-viewport");
        return;
      }
      viewport.scrollTop = viewport.scrollHeight;
      await nextFrame();
      if (cancelled) return;

      const deadline = performance.now() + EXPECTED_MEDIA_TIMEOUT_MS;
      let expectedMediaImgs: { id: string; img: HTMLImageElement }[] = [];
      let visibleRowsCount = 0;
      let sheetUrls = new Set<string>();

      while (!cancelled) {
        const bounds = viewport.getBoundingClientRect();
        const visibleRows = Array.from(viewport.querySelectorAll<HTMLElement>("[data-message]")).filter(el => {
          const r = el.getBoundingClientRect();
          return r.bottom >= bounds.top && r.top <= bounds.bottom;
        });
        visibleRowsCount = visibleRows.length;

        const expectedMediaIds = visibleRows
          .map(el => el.dataset.message ?? "")
          .filter(id => !!messageById.get(id)?.attachment);

        const resolved: { id: string; img: HTMLImageElement }[] = [];
        const missingIds: string[] = [];
        for (const id of expectedMediaIds) {
          const row = viewport.querySelector<HTMLElement>(`[data-message="${id}"]`);
          const img = row?.querySelector<HTMLImageElement>("img");
          if (img && img.getAttribute("src")) {
            resolved.push({ id, img });
          } else {
            missingIds.push(id);
          }
        }

        sheetUrls = new Set<string>();
        const visibleGlyphs = Array.from(viewport.querySelectorAll<HTMLElement>("[data-emoji-glyph]")).filter(el => {
          const r = el.getBoundingClientRect();
          return r.bottom >= bounds.top && r.top <= bounds.bottom;
        });
        for (const el of visibleGlyphs) {
          const bg = window.getComputedStyle(el).backgroundImage;
          const match = bg.match(/url\(["']?([^"')]+)["']?\)/);
          if (match?.[1]) sheetUrls.add(match[1]);
        }

        if (visibleRowsCount > 0 && missingIds.length === 0) {
          expectedMediaImgs = resolved;
          break;
        }
        if (performance.now() >= deadline) {
          fail("missing-expected-media", missingIds.join(",") || "no-visible-rows");
          return;
        }
        await nextFrame();
      }
      if (cancelled) return;

      try {
        await Promise.all([
          ...expectedMediaImgs.map(({ id, img }) => waitForImageReady(img, `msg-${id}`)),
          ...Array.from(sheetUrls).map(waitForSheetUrl),
        ]);
      } catch (err) {
        fail("decode-failed", err);
        return;
      }

      await nextFrame();
      if (cancelled || reportedRef.current) return;

      reportedRef.current = true;
      const now = performance.now();
      const fromNav = Math.round(now);
      const fromMount = Math.round(now - mountTimeRef.current);
      const fromDataset = Math.round(now - datasetStartRef.current);
      performance.mark("bliss-n0-ttfd");
      setTtfdMs(fromNav);
      console.info(
        `BLISS_TTFD_MS=${fromNav} BLISS_TTFD_MOUNT_MS=${fromMount} BLISS_TTFD_DATA_MS=${fromDataset} media=${expectedMediaImgs.length} emojiSheets=${sheetUrls.size}`,
      );
    })();
    return () => { cancelled = true; };
  }, [messages]);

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
          onClick={cycleEmojiPack}
          className="h-[34px] shrink-0 rounded-[10px] bg-muted px-2 text-[11px] font-medium text-foreground"
        >
          {activePackLabel}
        </button>
        <button
          type="button"
          onClick={cycleAccent}
          className="h-[34px] shrink-0 rounded-[10px] bg-[var(--bliss-selected)] px-2 text-[11px] font-medium text-[var(--bliss-selected-text)]"
        >
          {activeAccentLabel}
        </button>
        <button
          type="button"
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
          type="text"
          value={draft}
          onChange={e => setDraft(e.target.value)}
          onKeyDown={e => { if (e.key === "Enter") sendMessage(); }}
          placeholder="Message"
          aria-label="Message"
          className="h-11 min-w-0 flex-1 rounded-full bg-muted px-4 text-sm text-foreground placeholder:text-muted-foreground focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring"
        />
        <button
          type="button"
          aria-label="Send message"
          disabled={!draft.trim() || !messages.length}
          onClick={sendMessage}
          className="grid h-11 w-11 shrink-0 place-items-center rounded-full bg-[var(--bliss-focus)] text-white disabled:bg-muted disabled:text-muted-foreground"
        >
          <ArrowUp className="h-5 w-5" aria-hidden="true" />
        </button>
      </footer>
    </div>
  );
}
