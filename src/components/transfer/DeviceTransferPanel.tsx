import { useCallback, useEffect, useState } from "react";
import { Copy, Download, ShieldCheck, Smartphone, Trash2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import {
  decryptTransferBundle,
  encryptTransferBundle,
  generatePairingCode,
  makeTransferId,
  normalizePairingCode,
  type TransferBundleEncrypted,
  type TransferBundlePlain,
} from "@/lib/device-transfer";

type ActiveTransfer = { id: string; created: number; expires: number; size: number };

/** P3.3 — Paired, encrypted device-to-device chat transfer (read-only archive, never auto-merged). */
export function DeviceTransferPanel({ ownerId }: { ownerId: string }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [active, setActive] = useState<ActiveTransfer[]>([]);
  const [createdCode, setCreatedCode] = useState<{ id: string; code: string } | null>(null);
  const [receiveId, setReceiveId] = useState("");
  const [receiveCode, setReceiveCode] = useState("");
  const [received, setReceived] = useState<TransferBundlePlain | null>(null);
  const [busy, setBusy] = useState(false);

  const refresh = useCallback(async () => {
    const r = await fetch("/transfers");
    if (r.status === 200 && Array.isArray(r.data)) setActive(r.data as ActiveTransfer[]);
  }, [fetch]);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const startTransfer = async () => {
    setBusy(true);
    try {
      const id = makeTransferId();
      const code = generatePairingCode();
      const rChats = await fetch("/chats");
      const chatList = rChats.status === 200 && Array.isArray(rChats.data) ? (rChats.data as { id: string; name?: string }[]) : [];
      const messages = chatList.slice(0, 200).map(c => ({
        chatId: c.id,
        messageId: `meta:${c.id}`,
        sender: c.name || "Chat",
        text: "Conversation reference (export full ZIP from Chat backup for media).",
        sentAt: Math.floor(Date.now() / 1000),
      }));
      const bundle = await encryptTransferBundle(ownerId, id, code, {
        version: 1,
        exportedAt: Date.now(),
        messages,
      });
      const r = await fetch("/transfers", { method: "POST", data: bundle });
      if (r.status === 201) {
        setCreatedCode({ id, code });
        await refresh();
        toast({ title: "Transfer ready (expires in 15 min)" });
      } else {
        toast({ title: r.status === 409 ? "Too many active transfers (max 5)" : "Couldn't create transfer", variant: "destructive" });
      }
    } catch {
      toast({ title: "Couldn't prepare transfer", variant: "destructive" });
    } finally {
      setBusy(false);
    }
  };

  const revoke = async (id: string) => {
    const r = await fetch(`/transfers/${encodeURIComponent(id)}`, { method: "DELETE" });
    if (r.status === 200) {
      setActive(list => list.filter(x => x.id !== id));
      if (createdCode?.id === id) setCreatedCode(null);
      toast({ title: "Transfer revoked" });
    }
  };

  const receive = async () => {
    const id = receiveId.trim();
    const code = normalizePairingCode(receiveCode);
    if (!id || code.length < 8) {
      toast({ title: "Enter both the transfer ID and pairing code", variant: "destructive" });
      return;
    }
    setBusy(true);
    try {
      const r = await fetch(`/transfers/${encodeURIComponent(id)}`);
      if (r.status !== 200) {
        toast({ title: "Transfer not found or expired", variant: "destructive" });
        return;
      }
      const decrypted = await decryptTransferBundle(ownerId, code, r.data as TransferBundleEncrypted);
      setReceived(decrypted);
      toast({ title: "Verified and decrypted", description: "Opened as a read-only archive. Live chats are unchanged." });
    } catch {
      toast({ title: "Couldn't decrypt transfer", description: "Check the pairing code and try again.", variant: "destructive" });
    } finally {
      setBusy(false);
    }
  };

  const downloadReceived = () => {
    if (!received) return;
    const blob = new Blob([JSON.stringify(received, null, 2)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "bliss-transferred-archive.json";
    a.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  return (
    <div className="space-y-4">
      <div className="flex items-start gap-3 rounded-xl border border-border bg-muted/40 p-3">
        <ShieldCheck className="mt-0.5 h-5 w-5 shrink-0 text-[var(--bliss-selected-text)]" />
        <div className="min-w-0 flex-1 text-sm">
          <p className="font-medium text-foreground">Authenticated 15-minute relay</p>
          <p className="text-xs text-muted-foreground">
            Sealed in your browser with a pairing code and SHA-256 integrity check. Received archives stay read-only and never overwrite live chats.
          </p>
        </div>
      </div>

      <div className="space-y-2.5 rounded-xl border border-border p-3">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Smartphone className="h-4 w-4 text-muted-foreground" />
            <h4 className="text-sm font-medium">Send from this device</h4>
          </div>
          <Button type="button" size="sm" className="min-h-9" disabled={busy} onClick={() => void startTransfer()}>
            Create pairing code
          </Button>
        </div>
        {createdCode && (
          <div className="space-y-2 rounded-lg border border-border bg-muted/30 p-3 text-xs">
            <div className="flex items-center justify-between gap-2">
              <span className="text-muted-foreground">Transfer ID</span>
              <button type="button" onClick={() => { void navigator.clipboard?.writeText(createdCode.id).catch(() => {}); }} className="inline-flex items-center gap-1 font-mono text-foreground hover:underline">
                {createdCode.id} <Copy className="h-3 w-3" />
              </button>
            </div>
            <div className="flex items-center justify-between gap-2">
              <span className="text-muted-foreground">Pairing code</span>
              <button type="button" onClick={() => { void navigator.clipboard?.writeText(createdCode.code).catch(() => {}); }} className="inline-flex items-center gap-1 font-mono text-sm font-semibold text-foreground hover:underline">
                {createdCode.code} <Copy className="h-3 w-3" />
              </button>
            </div>
          </div>
        )}
        {active.length > 0 && (
          <div className="divide-y divide-border rounded-lg border border-border">
            {active.map(item => (
              <div key={item.id} className="flex items-center justify-between gap-2 px-3 py-2 text-xs">
                <span className="min-w-0 truncate font-mono text-muted-foreground">{item.id}</span>
                <button type="button" onClick={() => void revoke(item.id)} aria-label="Revoke transfer" className="inline-flex min-h-8 items-center gap-1 rounded px-2 text-destructive hover:bg-muted">
                  <Trash2 className="h-3.5 w-3.5" /> Revoke
                </button>
              </div>
            ))}
          </div>
        )}
      </div>

      <div className="space-y-2.5 rounded-xl border border-border p-3">
        <h4 className="text-sm font-medium">Receive on this device</h4>
        <Input value={receiveId} onChange={e => setReceiveId(e.target.value)} placeholder="Transfer ID (tr_...)" aria-label="Transfer ID" className="h-10 font-mono text-xs" />
        <Input value={receiveCode} onChange={e => setReceiveCode(e.target.value)} placeholder="Pairing code (XXXX-XXXX)" aria-label="Pairing code" className="h-10 font-mono text-xs" />
        <Button type="button" variant="outline" className="min-h-10 w-full" disabled={busy} onClick={() => void receive()}>
          Verify &amp; open read-only archive
        </Button>
        {received && (
          <div className="flex items-center justify-between gap-2 rounded-lg border border-border bg-muted/30 p-3 text-xs">
            <span>{received.messages.length} verified item{received.messages.length === 1 ? "" : "s"} (read-only)</span>
            <Button type="button" size="sm" variant="outline" className="min-h-8" onClick={downloadReceived}>
              <Download className="mr-1 h-3.5 w-3.5" /> Save JSON
            </Button>
          </div>
        )}
      </div>
    </div>
  );
}
