import { VIDEO_CHUNK, CHUNKED_VIDEO_TYPES, readVideoChunk, type ChunkedKey } from "./video-chunks.ts";

type Descriptor = { url: string; key: ChunkedKey; size: number; mime: string };
/** The worker only routes bytes. Keys and authenticated fetches stay in
 * this page; the unguessable token is scoped to its requesting client. */
export async function openVideoStream(media: Descriptor, signal: AbortSignal): Promise<string | null> {
  if (media.key.v !== 2 || !CHUNKED_VIDEO_TYPES.has(media.mime) || !("serviceWorker" in navigator) || signal.aborted) return null;
  const worker = navigator.serviceWorker.controller;
  if (!worker) return null;
  const channel = new MessageChannel();
  const supported = await new Promise<boolean>(resolve => {
    const finish = (ok: boolean) => { clearTimeout(timer); channel.port1.close(); resolve(ok); };
    const timer = window.setTimeout(() => finish(false), 1000);
    channel.port1.onmessage = event => finish(event.data === "bliss-video-v2");
    try { worker.postMessage({ type: "bliss-video-probe" }, [channel.port2]); } catch { finish(false); }
  });
  if (!supported || signal.aborted) return null;
  const token = crypto.randomUUID();
  let pending = 0;
  const listener = (event: MessageEvent) => {
    const data = event.data;
    const port = event.ports?.[0];
    if (!port || event.source !== navigator.serviceWorker.controller || data?.type !== "bliss-video-read" || data.token !== token) return;
    if (signal.aborted || pending >= 8) { port.postMessage({ error: true }); port.close(); return; }
    if (data.index === -1) {
      port.postMessage({ size: media.size, mime: media.mime, chunk: VIDEO_CHUNK });port.close();return;
    }
    pending++;
    const request = new AbortController();
    const abort = () => request.abort();
    signal.addEventListener("abort", abort, { once: true });
    const timeout = window.setTimeout(abort, 30000);
    void readVideoChunk(media.url, media.key, media.size, data.index, request.signal).then(buffer => {
      if (signal.aborted) throw Error("Video closed");
      port.postMessage({ buffer }, [buffer]);
    }).catch(() => { try { port.postMessage({ error: true }); } catch { /* client left */ } }).finally(() => {
      pending--; clearTimeout(timeout); signal.removeEventListener("abort", abort); port.close();
    });
  };
  const close = () => navigator.serviceWorker.removeEventListener("message", listener);
  navigator.serviceWorker.addEventListener("message", listener);
  signal.addEventListener("abort", close, { once: true });
  return "/bliss-video/" + token;
}
