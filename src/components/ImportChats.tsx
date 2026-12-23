import { useContext, useEffect, useState } from "react";
import { AccountIdContext } from "@/auth/Protected";
import { archiveStore, readArchive, seal, unlock } from "@/lib/archive";
import { download } from "@/lib/chat-export";
import { useToast } from "@/hooks/use-toast";
import { Button } from "./ui/button";
import { Input } from "./ui/input";

export function ImportChats() {
  const owner = useContext(AccountIdContext);
  const { toast } = useToast();
  const [saved, setSaved] = useState(false),
    [busy, setBusy] = useState(false);
  const [password, setPassword] = useState(""),
    [error, setError] = useState("");
  const [file, setFile] = useState<File>();
  const [chats, setChats] = useState<Awaited<ReturnType<typeof readArchive>>>(
    [],
  );
  const [index, setIndex] = useState(0),
    [limit, setLimit] = useState(100);
  useEffect(() => {
    if (owner)
      void archiveStore(owner, "exists")
        .then((n) => setSaved(!!n))
        .catch(() => setError("Browser storage unavailable."));
  }, [owner]);
  if (!owner) return null;
  const chat = chats[index];
  async function load(remove = false) {
    if (!owner) return;
    setBusy(true);
    setError("");
    try {
      if (remove) {
        if (!confirm("Delete this browser’s imported archive?")) return;
        await archiveStore(owner, "delete");
        setSaved(false);
        setChats([]);
        return;
      }
      if (file) {
        if (saved && !confirm("Replace your saved import on this browser?"))
          return;
        const next = await readArchive(file);
        await archiveStore(owner, "save", await seal(file, password));
        setSaved(true);
        setChats(next);
      } else {
        const stored = await archiveStore(owner, "get");
        if (!stored || typeof stored === "number") throw Error();
        setChats(await unlock(stored, password));
      }
      setIndex(0);
      setLimit(100);
      setPassword("");
      setFile(undefined);
    } catch {
      setError(
        file
          ? "Could not save this ZIP. Check the Bliss format, file size and browser storage."
          : "Unable to unlock. Check the archive passphrase.",
      );
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="space-y-3 border-t pt-4">
      <h3 className="font-semibold">Imported chats</h3>
      <p className="text-sm text-muted-foreground">
        Restore a Bliss ZIP as a read-only archive on this browser. One import
        per account. Messages stay separate from live chats. Keep your original
        ZIP and passphrase.
      </p>
      {chat ? (
        <>
          <select
            aria-label="Imported chat"
            className="w-full rounded-lg bg-background border p-2"
            value={index}
            onChange={(e) => {
              setIndex(Number(e.target.value));
              setLimit(100);
            }}
          >
            {chats.map((c, i) => (
              <option key={i} value={i}>
                {c.name} ({c.messages.length})
              </option>
            ))}
          </select>
          {limit < chat.messages.length && (
            <Button variant="outline" onClick={() => setLimit(limit + 100)}>
              Earlier messages
            </Button>
          )}
          <ol className="max-h-64 overflow-auto space-y-2">
            {chat.messages.slice(-limit).map((m, i) => (
              <li
                className="bg-muted rounded-lg p-3 text-sm break-words"
                key={i}
              >
                <strong>{m.sender}</strong>{" "}
                <time className="text-xs text-muted-foreground">
                  {new Date(m.time).toLocaleString()}
                </time>
                <p className="whitespace-pre-wrap">{m.text}</p>
                {m.blob && (
                  <button
                    className="underline break-all"
                    onClick={() => void download(m.blob!, m.name).then(result => {
                      if (result === "saved") toast({ title: "File saved" });
                    }).catch(err => toast({ title: "Save failed", description: err instanceof Error ? err.message : undefined, variant: "destructive" }))}
                  >
                    Download {m.name}
                  </button>
                )}
              </li>
            ))}
          </ol>
          <Button onClick={() => setChats([])}>Lock archive</Button>
        </>
      ) : (
        <>
          <Input
            disabled={busy}
            aria-label="Bliss ZIP"
            type="file"
            accept=".zip"
            onChange={(e) => setFile(e.target.files?.[0])}
          />
          <Input
            disabled={busy}
            type="password"
            autoComplete="off"
            aria-label="Archive passphrase"
            placeholder={
              file || !saved
                ? "New archive passphrase (12+ characters)"
                : "Archive passphrase"
            }
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          <Button
            disabled={busy || (!file && !saved) || password.length < 12}
            onClick={() => load()}
          >
            {busy
              ? "Working…"
              : file || !saved
                ? "Import ZIP"
                : "Unlock archive"}
          </Button>
          {saved && (
            <Button variant="ghost" disabled={busy} onClick={() => load(true)}>
              Delete import
            </Button>
          )}
        </>
      )}
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
    </div>
  );
}
