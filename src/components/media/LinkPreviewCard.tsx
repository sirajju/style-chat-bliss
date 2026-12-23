import { useEffect, useRef, useState } from "react";
import { useAxios } from "@/hooks/use-axios";

export interface LinkPreview {
  url: string;
  title?: string;
  description?: string;
  site?: string;
  image?: string;
}

// One request per message per page load; null means no preview.
const cache = new Map<string, Promise<LinkPreview | null>>();

/** Title, description and image of the first link in a text message, fetched by the server once visible. */
export function LinkPreviewCard({ chatId, messageId, isOwn }: { chatId: string; messageId: string; isOwn: boolean }) {
  const { fetch } = useAxios();
  const ref = useRef<HTMLDivElement>(null);
  const [preview, setPreview] = useState<LinkPreview | null>(null);

  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    let live = true;
    const key = chatId + "/" + messageId;
    const load = () => {
      let job = cache.get(key);
      if (!job) {
        job = fetch("/chats/" + encodeURIComponent(chatId) + "/messages/" + encodeURIComponent(messageId) + "/link-preview")
          .then(r => (r.status === 200 && r.data?.url ? (r.data as LinkPreview) : null), () => null);
        cache.set(key, job);
      }
      void job.then(p => { if (live) setPreview(p); });
    };
    const io = new IntersectionObserver(entries => {
      if (entries.some(e => e.isIntersecting)) { io.disconnect(); load(); }
    }, { rootMargin: "200px" });
    io.observe(el);
    return () => { live = false; io.disconnect(); };
  }, [chatId, messageId, fetch]);

  return (
    <div ref={ref}>
      {preview && (
        <a href={preview.url} target="_blank" rel="noopener noreferrer nofollow"
          className={`mb-1.5 block overflow-hidden rounded-lg border-l-4 ${isOwn ? "border-[var(--bliss-own-border)] bliss-own-inset bliss-own-hover" : "border-emerald-500 bg-muted/70 hover:bg-muted"} focus-visible:outline focus-visible:outline-2`}>
          {preview.image && <img src={preview.image} alt="" className="max-h-40 w-full object-cover" />}
          <span className="block px-2.5 py-2">
            {preview.site && <span className={`block truncate text-[11px] uppercase tracking-wide ${isOwn ? "bliss-own-muted" : "text-muted-foreground"}`}>{preview.site}</span>}
            {preview.title && <span className="line-clamp-2 block text-sm font-semibold">{preview.title}</span>}
            {preview.description && <span className={`line-clamp-2 block text-xs ${isOwn ? "bliss-own-muted" : "text-muted-foreground"}`}>{preview.description}</span>}
          </span>
        </a>
      )}
    </div>
  );
}
