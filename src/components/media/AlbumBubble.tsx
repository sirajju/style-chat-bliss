import type { Message } from "@/pages/Index";
import { MediaTile } from "./MediaTile";

/** Photos and videos sent together: a 2-column grid, the fourth cell showing +N more. */
export function AlbumBubble({ chatId, messages, onOpen }: { chatId: string; messages: Message[]; onOpen: (id: string) => void }) {
  const last = messages[messages.length - 1];
  const own = last.isOwn;
  const shown = messages.slice(0, 4);
  const extra = messages.length - shown.length;
  return (
    <div className={`flex w-full ${own ? "justify-end" : "justify-start"}`}>
      <div className={`w-[292px] max-w-full min-w-0 rounded-2xl p-1 ${own ? "bg-teal-700 text-white dark:bg-teal-800" : "border border-border bg-card"}`}>
        {!own && last.author && <p className="mb-1 px-1.5 pt-0.5 text-xs font-semibold text-emerald-700 dark:text-emerald-300">{last.author}</p>}
        <div className="grid grid-cols-2 gap-1" role="group" aria-label={`Album of ${messages.length} items`}>
          {shown.map((m, i) => (
            <div key={m.id} data-message={m.id} className={`min-w-0 ${shown.length === 3 && i === 0 ? "col-span-2" : ""}`}>
              <MediaTile chatId={chatId} messageId={m.id} attachment={m.attachment!} onOpen={onOpen}
                box={{ width: "100%", aspectRatio: shown.length === 3 && i === 0 ? "280 / 166" : "1" }}
                metadata={i === shown.length - 1 ? { message: last, showFlags: false } : undefined}
                overlay={i === 3 && extra > 0 ? <span className="absolute inset-0 grid place-items-center bg-black/50 text-2xl font-semibold text-white">+{extra}</span> : <></>} />
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}
