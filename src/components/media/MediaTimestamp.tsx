import type { Message } from "@/pages/Index";
import { MetadataItems } from "../MessageMetadata";

export type MediaMetadata = { message: Message; showFlags?: boolean };

/** A compact, high-contrast overlay, outside the media button's accessible name.
 * During inline playback it moves above the native controls. */
export function MediaTimestamp({ message, showFlags = true, playing = false }: MediaMetadata & { playing?: boolean }) {
  return (
    <div data-media-timestamp className={`pointer-events-none absolute z-10 flex flex-wrap items-center gap-x-1 gap-y-0.5 rounded-md bg-black/80 px-1.5 py-0.5 text-xs font-medium leading-4 text-white tabular-nums ${playing ? "left-1.5 top-1.5 max-w-[calc(100%-3rem)]" : "bottom-1.5 right-1.5 max-w-[calc(100%-0.75rem)] justify-end"}`}>
      <MetadataItems message={message} showFlags={showFlags} />
    </div>
  );
}
