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

function waitForImageReady(img: HTMLImageElement): Promise<void> {
  const decode = () =>
    typeof img.decode === "function"
      ? img.decode().then(() => undefined, () => undefined)
      : Promise.resolve();
  if (img.complete && img.naturalWidth > 0) return decode();
  return new Promise<void>(resolve => {
    const done = () => {
      img.removeEventListener("load", onLoad);
      img.removeEventListener("error", onError);
      resolve();
    };
    const onLoad = () => { void decode().then(done); };
    const onError = () => done();
    img.addEventListener("load", onLoad, { once: true });
    img.addEventListener("error", onError, { once: true });
  });
}

function waitForSheetUrl(url: string): Promise<void> {
  return new Promise<void>(resolve => {
    const img = new Image();
    img.decoding = "async";
    img.src = url;
    void waitForImageReady(img).then(resolve);
  });
}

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
  const mountTimeRef = useRef<number>(performance.now());
  const reportedRef = useRef(false);

  useEffect(() => {
    let active = true;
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

  // Equivalent TTFD criteria to the native Compose prototype:
  // fires only AFTER the 500-message list is rendered scrolled to bottom,
  // visible images and visible Bliss emoji sprite sheets finish decoding,
  // and a post-decode animation frame has presented. Never counts the loading screen.
  useEffect(() => {
    if (!messages.length || reportedRef.current) return;
    let cancelled = false;
    void (async () => {
      await nextFrame();
      if (cancelled) return;
      const viewport = document.querySelector<HTMLElement>("[data-chat-history-viewport]");
      if (viewport) {
        viewport.scrollTop = viewport.scrollHeight;
      }
      await nextFrame();
      if (cancelled || !viewport) return;

      const bounds = viewport.getBoundingClientRect();
      const visibleImgs = Array.from(viewport.querySelectorAll<HTMLImageElement>("img")).filter(img => {
        const r = img.getBoundingClientRect();
        return r.bottom >= bounds.top && r.top <= bounds.bottom && !!img.getAttribute("src");
      });

      const sheetUrls = new Set<string>();
      const visibleGlyphs = Array.from(viewport.querySelectorAll<HTMLElement>("[data-emoji-glyph]")).filter(el => {
        const r = el.getBoundingClientRect();
        return r.bottom >= bounds.top && r.top <= bounds.bottom;
      });
      for (const el of visibleGlyphs) {
        const bg = window.getComputedStyle(el).backgroundImage;
        const match = bg.match(/url\(["']?([^"')]+)["']?\)/);
        if (match?.[1]) sheetUrls.add(match[1]);
      }

      await Promise.all([
        ...visibleImgs.map(waitForImageReady),
        ...Array.from(sheetUrls).map(waitForSheetUrl),
      ]);
      await nextFrame();
      if (cancelled || reportedRef.current) return;

      reportedRef.current = true;
      const fromNav = Math.round(performance.now());
      const fromMount = Math.round(performance.now() - mountTimeRef.current);
      performance.mark("bliss-n0-ttfd");
      setTtfdMs(fromNav);
      console.info(
        `BLISS_TTFD_MS=${fromNav} BLISS_TTFD_MOUNT_MS=${fromMount} media=${visibleImgs.length} emojiSheets=${sheetUrls.size}`,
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
