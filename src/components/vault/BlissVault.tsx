import { useCallback, useEffect, useState } from "react";
import { Download, Lock, Plus, ShieldCheck, Trash2, Unlock } from "lucide-react";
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
  serializeVaultBackup,
  validateVaultPassphrase,
  type VaultEncryptedNote,
  type VaultNotePlain,
} from "@/lib/vault";

/** P3.1 — Bliss Vault UI: passphrase-locked private notes with encrypted backup & wipe. */
export function BlissVault({ ownerId }: { ownerId: string }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [rows, setRows] = useState<VaultEncryptedNote[]>([]);
  const [notes, setNotes] = useState<VaultNotePlain[]>([]);
  const [passphrase, setPassphrase] = useState("");
  const [unlockedKey, setUnlockedKey] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [editing, setEditing] = useState<{ id: string; title: string; body: string } | null>(null);

  const loadEncrypted = useCallback(async () => {
    const r = await fetch("/vault");
    if (r.status === 200 && Array.isArray(r.data)) {
      const list = r.data as VaultEncryptedNote[];
      setRows(list);
      return list;
    }
    return [] as VaultEncryptedNote[];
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
  };

  const saveNote = async () => {
    if (!unlockedKey || !editing) return;
    setBusy(true);
    try {
      const encrypted = await encryptVaultNote(ownerId, unlockedKey, editing);
      const r = await fetch(`/vault/${encodeURIComponent(encrypted.id)}`, { method: "PUT", data: encrypted });
      if (r.status === 200 || r.status === 201) {
        const saved = r.data as VaultEncryptedNote;
        setRows(list => [saved, ...list.filter(x => x.id !== saved.id)]);
        setNotes(list => [
          { id: editing.id, title: editing.title.trim() || "Untitled note", body: editing.body, updatedAt: saved.updated || Date.now() },
          ...list.filter(x => x.id !== editing.id),
        ]);
        setEditing(null);
        toast({ title: "Saved to Vault" });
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

  const exportBackup = () => {
    if (!rows.length) {
      toast({ title: "Vault is empty" });
      return;
    }
    const blob = new Blob([serializeVaultBackup(rows)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "bliss-vault-backup.json";
    a.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    toast({ title: "Encrypted backup exported", description: "Keep your vault passphrase safe to restore it later." });
  };

  const wipeVault = async () => {
    if (!rows.length) return;
    if (!window.confirm("Permanently delete all encrypted notes in your Bliss Vault? This cannot be undone.")) return;
    setBusy(true);
    try {
      const r = await fetch("/vault", { method: "DELETE" });
      if (r.status === 200) {
        setRows([]);
        setNotes([]);
        setEditing(null);
        toast({ title: "Vault wiped" });
      } else {
        toast({ title: "Couldn't wipe vault", variant: "destructive" });
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-4 rounded-xl border border-border bg-card p-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="flex items-start gap-2">
          <ShieldCheck className="mt-0.5 h-5 w-5 shrink-0 text-emerald-600" />
          <div>
            <h3 className="text-sm font-semibold">Bliss Vault</h3>
            <p className="text-xs text-muted-foreground">
              Zero-knowledge encrypted notes. Encrypted in your browser with AES-256-GCM before upload.
            </p>
          </div>
        </div>
        <div className="flex items-center gap-1.5">
          <Button type="button" variant="outline" size="sm" onClick={exportBackup} disabled={!rows.length}>
            <Download className="mr-1 h-3.5 w-3.5" /> Backup
          </Button>
          {unlockedKey && (
            <Button type="button" variant="ghost" size="sm" onClick={lock}>
              <Lock className="mr-1 h-3.5 w-3.5" /> Lock
            </Button>
          )}
        </div>
      </div>

      {!unlockedKey ? (
        <div className="space-y-2 rounded-lg border border-border bg-muted/30 p-3">
          <p className="text-xs text-muted-foreground">
            {rows.length} encrypted note{rows.length === 1 ? "" : "s"} stored. If you forget your passphrase, Bliss cannot recover them.
          </p>
          <div className="flex gap-2">
            <Input
              type="password"
              value={passphrase}
              onChange={e => setPassphrase(e.target.value)}
              onKeyDown={e => { if (e.key === "Enter") void unlock(); }}
              placeholder="Vault passphrase (min 8 chars)"
              aria-label="Vault passphrase"
              className="h-9"
            />
            <Button type="button" disabled={busy} onClick={() => void unlock()}>
              <Unlock className="mr-1 h-4 w-4" /> Unlock
            </Button>
          </div>
        </div>
      ) : (
        <div className="space-y-3">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs text-muted-foreground">{notes.length} note{notes.length === 1 ? "" : "s"} unlocked in memory</span>
            <Button type="button" size="sm" onClick={() => setEditing({ id: makeVaultNoteId(), title: "", body: "" })}>
              <Plus className="mr-1 h-3.5 w-3.5" /> New note
            </Button>
          </div>
          {editing && (
            <div className="space-y-2 rounded-lg border border-border bg-muted/30 p-3">
              <Input
                value={editing.title}
                onChange={e => setEditing(prev => prev ? { ...prev, title: e.target.value } : prev)}
                placeholder="Note title"
                maxLength={MAX_VAULT_TITLE_CHARS}
                aria-label="Note title"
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
                <Button type="button" variant="ghost" size="sm" onClick={() => setEditing(null)}>Cancel</Button>
                <Button type="button" size="sm" disabled={busy} onClick={() => void saveNote()}>Save encrypted</Button>
              </div>
            </div>
          )}
          {notes.length === 0 && !editing ? (
            <p className="rounded-lg border border-dashed border-border p-6 text-center text-xs text-muted-foreground">
              Your vault is empty. Add your first encrypted note above.
            </p>
          ) : (
            <div className="divide-y divide-border rounded-lg border border-border">
              {notes.map(n => (
                <div key={n.id} className="flex items-start justify-between gap-3 p-3">
                  <button
                    type="button"
                    onClick={() => setEditing({ id: n.id, title: n.title, body: n.body })}
                    className="min-w-0 flex-1 text-left"
                  >
                    <p className="truncate text-sm font-medium">{n.title || "Untitled note"}</p>
                    <p className="line-clamp-2 text-xs text-muted-foreground">{n.body}</p>
                  </button>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void removeNote(n.id)}
                    aria-label="Delete vault note"
                    className="text-muted-foreground hover:text-destructive"
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </div>
              ))}
            </div>
          )}
          {rows.length > 0 && (
            <div className="flex justify-end pt-1">
              <Button type="button" variant="ghost" size="sm" className="text-destructive hover:text-destructive" disabled={busy} onClick={() => void wipeVault()}>
                Wipe entire vault
              </Button>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
