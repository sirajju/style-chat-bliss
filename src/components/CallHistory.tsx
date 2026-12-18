import { useEffect, useState } from "react";
import { Phone, Video } from "lucide-react";
import { useNavigate } from "react-router-dom";
import { useAxios } from "@/hooks/use-axios";
import { Button } from "./ui/button";
type Entry = {
  id: string;
  chat: string;
  name: string;
  started: number;
  outcome: string;
  mode: "audio" | "video";
  outgoing: boolean;
};
export function CallHistory() {
  const { fetch, loading } = useAxios();
  const navigate = useNavigate();
  const [calls, setCalls] = useState<Entry[]>([]);
  const [error, setError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    void fetch("/call-history", { signal: controller.signal }).then((r) => {
      if (controller.signal.aborted) return;
      if (r.status === 200) setCalls(r.data);
      else setError("Could not load calls.");
    });
    return () => controller.abort();
  }, [fetch]);
  async function call(entry: Entry) {
    setError("");
    const r = await fetch(
      "/chats/" + encodeURIComponent(entry.chat) + "/calls",
      { method: "POST", data: { mode: entry.mode } },
    );
    if (r.status === 201)
      navigate(
        "/call?" + new URLSearchParams({ id: r.data.id, contact: entry.name }),
      );
    else
      setError(
        r.status === 409
          ? "Line busy. Try again later."
          : "This call is unavailable.",
      );
  }
  return (
    <div>
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
      {!calls.length && !error && (
        <p className="text-sm text-muted-foreground">
          {loading ? "Loading calls…" : "No recent calls"}
        </p>
      )}
      <ul className="divide-y">
        {calls.map((c) => (
          <li key={c.id} className="flex items-center gap-3 py-3">
            <div className="min-w-0 flex-1">
              <p className="truncate font-medium">{c.name}</p>
              <p className="text-sm text-muted-foreground">
                {c.outgoing ? "Outgoing" : "Incoming"} {c.mode} ·{" "}
                <span
                  className={c.outcome === "missed" ? "text-destructive" : ""}
                >
                  {c.outgoing && c.outcome === "missed"
                    ? "unanswered"
                    : c.outcome}
                </span>
              </p>
              <time className="text-xs text-muted-foreground">
                {new Date(c.started * 1000).toLocaleString()}
              </time>
            </div>
            <Button
              disabled={loading}
              size="icon"
              variant="outline"
              aria-label={"Call " + c.name + " again"}
              onClick={() => call(c)}
            >
              {c.mode === "audio" ? <Phone size={17} /> : <Video size={17} />}
            </Button>
          </li>
        ))}
      </ul>
    </div>
  );
}
