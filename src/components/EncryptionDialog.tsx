import { QRCodeSVG } from "qrcode.react";
import { useEffect, useState } from "react";
import { AlertTriangle, Lock, LockOpen, ShieldCheck } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { e2ee, type ChatKeys } from "@/lib/e2ee-client";
import type { Chat } from "@/pages/Index";

const verifiedKey = (chatId: string, userId: string) => `bliss-verified:${chatId}:${userId}`;

function Digits({ value }: { value: string }) {
  const groups = value.match(/.{5}/g) || [];
  return (
    <div className="grid grid-cols-4 gap-x-4 gap-y-1.5 rounded-xl bg-muted/60 p-4 font-mono text-[15px] tracking-wider text-foreground" aria-label={"Safety number " + groups.join(" ")}>
      {groups.map((g, i) => <span key={i}>{g}</span>)}
    </div>
  );
}

function MemberNumber({ chatId, member }: { chatId: string; member: ChatKeys["members"][number] }) {
  const [number, setNumber] = useState<string | null | undefined>(undefined);
  const [verified, setVerified] = useState(() => localStorage.getItem(verifiedKey(chatId, member.userId)));
  useEffect(() => { void e2ee.safetyNumberWith(chatId, member.userId).then(setNumber); }, [chatId, member.userId]);
  if (number === undefined) return <p className="text-sm text-muted-foreground">Calculating…</p>;
  if (number === null) return <p className="text-sm text-muted-foreground">{member.name} hasn't opened Bliss since encryption was added.</p>;
  const changed = verified && verified !== number;
  const mark = (on: boolean) => {
    if (on) localStorage.setItem(verifiedKey(chatId, member.userId), number); else localStorage.removeItem(verifiedKey(chatId, member.userId));
    setVerified(on ? number : null);
    window.dispatchEvent(new Event("bliss:e2ee-keys"));
  };
  return (
    <div className="space-y-3">
      {changed && (
        <p className="flex gap-2 rounded-lg border border-amber-500/40 bg-amber-50 p-3 text-sm text-amber-900 dark:bg-amber-950/40 dark:text-amber-100">
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          {member.name}'s safety number changed since you verified it. This happens when they link or remove a browser. Compare it again.
        </p>
      )}
      <QRCodeSVG className="mx-auto" size={168} value={number} marginSize={4} title="Safety number QR code"/>
      <p className="text-xs text-muted-foreground">Scan with a QR reader and compare all 60 digits on both devices before marking verified.</p>
      <Digits value={number} />
      <div className="flex items-center justify-between gap-2">
        <span className={`flex items-center gap-1.5 text-sm ${verified === number ? "text-emerald-700 dark:text-emerald-400" : "text-muted-foreground"}`}>
          {verified === number ? <><ShieldCheck className="h-4 w-4" aria-hidden="true" />Verified</> : "Not verified"}
        </span>
        <Button size="sm" variant={verified === number ? "outline" : "default"} onClick={() => mark(verified !== number)}>
          {verified === number ? "Clear verification" : "Mark as verified"}
        </Button>
      </div>
    </div>
  );
}

/** Encryption status for a chat and the safety numbers to compare. */
export function EncryptionDialog({ chat, open, onOpenChange }: { chat: Chat; open: boolean; onOpenChange: (open: boolean) => void }) {
  const [keys, setKeys] = useState<ChatKeys | null | undefined>(undefined);
  useEffect(() => {
    if (!open) return;
    setKeys(undefined);
    void e2ee.chatKeys(chat.id, true).then(setKeys);
  }, [open, chat.id]);
  const others = keys?.members.filter(m => !m.me) || [];
  const missing = keys ? e2ee.missing(keys).filter(m => !m.me) : [];
  const encrypted = !!keys?.encrypted || chat.encrypted;
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90dvh] max-w-md overflow-y-auto">
        <DialogHeader className="text-left">
          <span className={`mb-1 grid h-11 w-11 place-items-center rounded-full ${encrypted ? "bg-emerald-100 text-emerald-700 dark:bg-emerald-900/50 dark:text-emerald-300" : "bg-muted text-muted-foreground"}`}>
            {encrypted ? <Lock className="h-5 w-5" /> : <LockOpen className="h-5 w-5" />}
          </span>
          <DialogTitle>{encrypted ? "End-to-end encrypted" : "Not encrypted yet"}</DialogTitle>
          <DialogDescription>
            {encrypted
              ? chat.self ? "Messages are encrypted for your own authorized devices. The Bliss server cannot read them." : "Messages in this chat are locked on your device and can only be unlocked by the people in it. The Bliss server can't read them."
              : missing.length
                ? `Messages will be encrypted automatically once ${missing.map(m => m.name).join(", ")} ${missing.length > 1 ? "open" : "opens"} Bliss.`
                : "Your next message will turn on end-to-end encryption for this chat."}
          </DialogDescription>
        </DialogHeader>
        {keys === undefined ? <p className="text-sm text-muted-foreground">Loading…</p>
          : keys === null ? <p className="text-sm text-muted-foreground">Couldn't load encryption details. Try again.</p>
          : (
            <div className="space-y-5">
              <p className="text-sm text-muted-foreground">
                {chat.self ? "Newly linked devices may need your recovery key to read earlier saved messages. Manage linked devices in Settings › Privacy." : <>To be sure no one is intercepting, compare the safety number with {chat.group ? "each person" : chat.name} in person or on a call. If the numbers match, mark them as verified.</>}
              </p>
              {others.map(m => (
                <section key={m.userId} className="space-y-2">
                  {chat.group && <h3 className="text-sm font-semibold">{m.name}</h3>}
                  <MemberNumber chatId={chat.id} member={m} />
                </section>
              ))}
              <p className="text-xs text-muted-foreground">
                Photos, videos, voice notes, files, stickers and GIFs are end-to-end encrypted too. Anyone can still screenshot what they see.
              </p>
            </div>
          )}
      </DialogContent>
    </Dialog>
  );
}
