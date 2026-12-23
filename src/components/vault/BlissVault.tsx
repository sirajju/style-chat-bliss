import { saveLocalBlob } from "@/lib/native-file-save";
import { useCallback, useEffect, useRef, useState } from "react";
import { Download, Lock, Plus, ShieldCheck, Trash2, Unlock, Upload } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import {
  decryptVaultNote,
  encryptVaultNote,
  makeVaultNoteId,
  MAX_VAULT_BODY_CHARS,
  MAX_VAULT_TITLE_CHARS,
  parseVaultBackup,
  serializeVaultBackup,
  validateVaultPassphrase,
  type VaultEncryptedNote,
  type VaultNotePlain,
} from "@/lib/vault";

/** P3.1 — Bliss Vault: passphrase-locked encrypted notes inside the Settings Vault dialog. */
export function BlissVault({ ownerId }: { ownerId: string }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const restoreInput = useRef<HTMLInputElement>(null);
  const [rows, setRows] = useState<VaultEncryptedNote[]>([]);
  const [notes, setNotes] = useState<VaultNotePlain[]>([]);
  const [passphrase, setPassphrase] = useState("");
  const [unlockedKey, setUnlockedKey] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [confirmWipe, setConfirmWipe] = useState(false);
  const [editing, setEditing] = useState<{ id: string; title: string; body: string } | null>(null);

  const loadEncrypted = useCallback(async () => {
    setLoading(true);
    try {
      const r = await fetch("/vault");
      if (r.status === 200 && Array.isArray(r.data)) {
        const list = r.data as VaultEncryptedNote[];
        setRows(list);
        return list;
      }
      return [] as VaultEncryptedNote[];
    } finally {
      setLoading(false);
    }
  }, [fetch]);

  useEffect(() => {
    void loadEncrypted();
  }, [loadEncrypted]);

  const unlock = async () => {
    const check = validateVaultPassphrase(passphrase);
    if (!check.ok) {
      toast({ title: check.error || "Invalid passphrase.", variant: "destructive" });
      return;
    }
    setBusy(true);
    try {
      const latest = await loadEncrypted();
      const decrypted: VaultNotePlain[] = [];
      let failed = 0;
      for (const row of latest) {
        try {
          decrypted.push(await decryptVaultNote(ownerId, passphrase, row));
        } catch {
          failed++;
        }
      }
      if (latest.length > 0 && decrypted.length === 0) {
        toast({ title: "Wrong passphrase", description: "Couldn't decrypt your existing vault notes.", variant: "destructive" });
        return;
      }
      setUnlockedKey(passphrase);
      setPassphrase("");
      setNotes(decrypted);
      if (failed > 0) {
        toast({ title: `${failed} note${failed === 1 ? "" : "s"} couldn't be decrypted`, description: "They may use a different passphrase.", variant: "destructive" });
      }
    } finally {
      setBusy(false);
    }
  };

  const lock = () => {
    setUnlockedKey(null);
    setNotes([]);
    setEditing(null);
    setConfirmWipe(false);
  };

  const saveNote = async () => {
    if (!unlockedKey || !editing) return;
    setBusy(true);
    try {
      const encrypted = await encryptVaultNote(ownerId, unlockedKey, editing);
      const r = await fetch(`/vault/${encodeURIComponent(encrypted.id)}`, {
        method: "PUT",
        data: {
          salt: encrypted.salt,
          iterations: encrypted.iterations,
          nonce: encrypted.nonce,
          ciphertext: encrypted.ciphertext,
        },
      });
      if (r.status === 200 || r.status === 201) {
        const saved = r.data as VaultEncryptedNote;
        setRows(list => [saved, ...list.filter(x => x.id !== saved.id)]);
        setNotes(list => [
          { id: editing.id, title: editing.title.trim() || "Untitled note", body: editing.body, updatedAt: saved.updated || Date.now() },
          ...list.filter(x => x.id !== editing.id),
        ]);
        setEditing(null);
        toast({ title: "Saved to Bliss Vault" });
      } else {
        toast({ title: r.status === 409 ? "Vault is full (200 notes)" : "Couldn't save note", variant: "destructive" });
      }
    } catch (e) {
      toast({ title: e instanceof Error ? e.message : "Couldn't save note", variant: "destructive" });
    } finally {
      setBusy(false);
    }
  };

  const removeNote = async (id: string) => {
    setBusy(true);
    try {
      const r = await fetch(`/vault/${encodeURIComponent(id)}`, { method: "DELETE" });
      if (r.status === 200) {
        setRows(list => list.filter(x => x.id !== id));
        setNotes(list => list.filter(x => x.id !== id));
        if (editing?.id === id) setEditing(null);
      } else {
        toast({ title: "Couldn't delete note", variant: "destructive" });
      }
    } finally {
      setBusy(false);
    }
  };

  const exportBackup = async () => {
    if (!rows.length) {
      toast({ title: "Vault is empty" });
      return;
    }
    const blob = new Blob([serializeVaultBackup(rows)], { type: "application/json" });
    setBusy(true);
    try {
      const result = await saveLocalBlob(blob, "bliss-vault-backup.json");
      if (result !== "cancelled") toast({ title: "Encrypted backup exported", description: "Keep your vault passphrase safe to restore it later." });
    } catch (err) {
      toast({ title: "Backup save failed", description: err instanceof Error ? err.message : undefined, variant: "destructive" });
    } finally { setBusy(false); }
  };

  const restoreBackup = async (file: File) => {
    setBusy(true);
    try {
      const text = await file.text();
      const parsed = parseVaultBackup(text);
      if (!parsed.ok || !parsed.value) {
        toast({ title: "Couldn't restore backup", description: parsed.error || "Invalid backup file.", variant: "destructive" });
        return;
      }
      let ok = 0, failed = 0;
      for (const note of parsed.value.notes) {
        const r = await fetch(`/vault/${encodeURIComponent(note.id)}`, {
          method: "PUT",
          data: { salt: note.salt, iterations: note.iterations, nonce: note.nonce, ciphertext: note.ciphertext },
        });
        if (r.status === 200 || r.status === 201) ok++;
        else failed++;
      }
      await loadEncrypted();
      lock();
      toast({
        title: ok ? `Restored ${ok} encrypted note${ok === 1 ? "" : "s"}` : "No notes restored",
        description: failed ? `${failed} couldn't be imported. Unlock to view restored notes.` : "Unlock with the backup's passphrase to read them.",
        variant: ok ? undefined : "destructive",
      });
    } catch {
      toast({ title: "Couldn't read backup file", variant: "destructive" });
    } finally {
      setBusy(false);
    }
  };

  const wipeVault = async () => {
    setBusy(true);
    try {
      const r = await fetch("/vault", { method: "DELETE" });
      if (r.status === 200) {
        setRows([]);
        setNotes([]);
        setEditing(null);
        setConfirmWipe(false);
        toast({ title: "Vault wiped" });
      } else {
        toast({ title: "Couldn't wipe vault", variant: "destructive" });
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex items-start gap-3 rounded-xl border border-border bg-muted/40 p-3">
        <ShieldCheck className="mt-0.5 h-5 w-5 shrink-0 text-[var(--bliss-selected-text)]" />
        <div className="min-w-0 flex-1 text-sm">
          <p className="font-medium text-foreground">Zero-knowledge encryption</p>
          <p className="text-xs text-muted-foreground">
            Notes are encrypted in your browser with AES-256-GCM before upload. If you lose your passphrase, Bliss cannot recover them.
          </p>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <Button type="button" variant="outline" size="sm" className="min-h-10" onClick={exportBackup} disabled={!rows.length || busy}>
          <Download className="mr-1.5 h-4 w-4" /> Export backup
        </Button>
        <Button type="button" variant="outline" size="sm" className="min-h-10" onClick={() => restoreInput.current?.click()} disabled={busy}>
          <Upload className="mr-1.5 h-4 w-4" /> Restore backup
        </Button>
        <input ref={restoreInput} type="file" hidden accept=".json,application/json" onChange={e => { const f = e.target.files?.[0]; e.target.value = ""; if (f) void restoreBackup(f); }} />
        {unlockedKey && (
          <Button type="button" variant="ghost" size="sm" className="ml-auto min-h-10" onClick={lock}>
            <Lock className="mr-1.5 h-4 w-4" /> Lock
          </Button>
        )}
      </div>

      {!unlockedKey ? (
        <div className="space-y-3 border-t border-border pt-4">
          <p className="text-sm text-muted-foreground">
            {loading ? "Loading vault…" : `${rows.length} encrypted note${rows.length === 1 ? "" : "s"} stored.`}
          </p>
          <div className="flex flex-col gap-2 sm:flex-row">
            <Input
              type="password"
              value={passphrase}
              onChange={e => setPassphrase(e.target.value)}
              onKeyDown={e => { if (e.key === "Enter") void unlock(); }}
              placeholder={rows.length ? "Enter vault passphrase" : "Choose a passphrase (min 8 chars)"}
              aria-label="Vault passphrase"
              className="h-11 flex-1"
            />
            <Button type="button" className="h-11" disabled={busy || loading} onClick={() => void unlock()}>
              <Unlock className="mr-1.5 h-4 w-4" /> {rows.length ? "Unlock" : "Open vault"}
            </Button>
          </div>
        </div>
      ) : (
        <div className="space-y-3 border-t border-border pt-4">
          <div className="flex items-center justify-between gap-2">
            <span className="text-sm text-muted-foreground">{notes.length} note{notes.length === 1 ? "" : "s"} unlocked in memory</span>
            <Button type="button" size="sm" className="min-h-10" onClick={() => setEditing({ id: makeVaultNoteId(), title: "", body: "" })}>
              <Plus className="mr-1.5 h-4 w-4" /> New note
            </Button>
          </div>
          {editing && (
            <div className="space-y-2.5 rounded-xl border border-border bg-muted/30 p-3">
              <Input
                value={editing.title}
                onChange={e => setEditing(prev => prev ? { ...prev, title: e.target.value } : prev)}
                placeholder="Note title"
                maxLength={MAX_VAULT_TITLE_CHARS}
                aria-label="Note title"
                className="h-10"
              />
              <Textarea
                value={editing.body}
                onChange={e => setEditing(prev => prev ? { ...prev, body: e.target.value } : prev)}
                placeholder="Private note content…"
                maxLength={MAX_VAULT_BODY_CHARS}
                rows={4}
                aria-label="Note content"
              />
              <div className="flex justify-end gap-2">
                <Button type="button" variant="ghost" size="sm" className="min-h-10" onClick={() => setEditing(null)}>Cancel</Button>
                <Button type="button" size="sm" className="min-h-10" disabled={busy} onClick={() => void saveNote()}>Save encrypted</Button>
              </div>
            </div>
          )}
          {notes.length === 0 && !editing ? (
            <p className="rounded-xl border border-dashed border-border p-8 text-center text-sm text-muted-foreground">
              Your vault is empty. Add your first encrypted note above.
            </p>
          ) : (
            <div className="divide-y divide-border rounded-xl border border-border">
              {notes.map(n => (
                <div key={n.id} className="flex items-start justify-between gap-2 p-3">
                  <button
                    type="button"
                    onClick={() => setEditing({ id: n.id, title: n.title, body: n.body })}
                    className="bliss-row-focus min-w-0 flex-1 rounded-md p-1 text-left hover:bg-muted/60"
                  >
                    <p className="truncate text-sm font-medium">{n.title || "Untitled note"}</p>
                    <p className="line-clamp-2 text-xs text-muted-foreground">{n.body}</p>
                  </button>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void removeNote(n.id)}
                    aria-label="Delete vault note"
                    className="grid h-10 w-10 shrink-0 place-items-center rounded-lg text-muted-foreground hover:bg-muted hover:text-destructive"
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </div>
              ))}
            </div>
          )}
          {rows.length > 0 && (
            <div className="border-t border-border pt-3">
              {!confirmWipe ? (
                <Button type="button" variant="ghost" size="sm" className="min-h-10 text-destructive hover:text-destructive" disabled={busy} onClick={() => setConfirmWipe(true)}>
                  Wipe entire vault
                </Button>
              ) : (
                <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-destructive/40 bg-destructive/5 p-3">
                  <p className="text-sm text-foreground">Delete all {rows.length} encrypted note{rows.length === 1 ? "" : "s"}? This cannot be undone.</p>
                  <div className="flex gap-2">
                    <Button type="button" variant="outline" size="sm" className="min-h-10" onClick={() => setConfirmWipe(false)}>Cancel</Button>
                    <Button type="button" variant="destructive" size="sm" className="bliss-danger-button min-h-10" disabled={busy} onClick={() => void wipeVault()}>Confirm wipe</Button>
                  </div>
                </div>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
