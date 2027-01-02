import {GroupReports} from "./MessageReports";
import { useState } from "react";
import { Users } from "lucide-react";
import { useAxios } from "@/hooks/use-axios";
import { Button } from "./ui/button";
import { Input } from "./ui/input";
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "./ui/dialog";
import type { Chat } from "@/pages/Index";
import { Avatar, AvatarFallback, AvatarImage } from "./ui/avatar";
import { ProfilePhoto } from "./ProfilePhoto";

type Member = { id: string; name: string; admin: boolean; self: boolean; avatar?: string };
export function GroupSettings({
  chat,
  onBack,
  onMember,
}: {
  chat: Chat;
  onBack: () => void;
  /** Opens a member's Contact info. */
  onMember?: (userId: string) => void;
}) {
  const { fetch, loading } = useAxios();
  const [open, setOpen] = useState(false);
  const [members, setMembers] = useState<Member[]>([]);
  const [error, setError] = useState("");
  const admin = members.some((m) => m.self && m.admin);
  const [photo, setPhoto] = useState<string | null>(null);
  async function savePhoto(data: string) {
    setError("");
    const r = await fetch(path + "/photo", { method: "PUT", data: { photo: data.split(",").pop() || "" } });
    if (r.status === 200) setPhoto(data ? data : "");
    else setError(r.status === 403 ? "Only admins can do that." : "That photo could not be used.");
  }
  const path = "/groups/" + encodeURIComponent(chat.id);
  async function load() {
    const r = await fetch(path);
    if (r.status === 200) setMembers(r.data);
    else setError("Unable to load group members.");
  }
  async function update(action: string, target?: string, fields?: FormData) {
    if (
      (action === "leave" || action === "remove" || action === "demote") &&
      !window.confirm(
        action === "leave"
          ? "Leave this group? You will lose access to its history."
          : action === "remove"
            ? "Remove this member?"
            : "Revoke administrator access?",
      )
    )
      return;
    setError("");
    const r = await fetch(path, {
      method: "PATCH",
      data: {
        action,
        target,
        name: fields?.get("name"),
        emails: String(fields?.get("emails") || "").split(","),
      },
    });
    if (r.status !== 200) {
      setError(
        r.status === 409
          ? "Promote another admin first."
          : r.status === 403
            ? "Only admins can do that."
            : "Check the name and registered emails. Members must be unique, up to 100 total.",
      );
      return;
    }
    if (action === "leave") {
      setOpen(false);
      onBack();
      return;
    }
    await load();
  }
  return (
    <Dialog
      open={open}
      onOpenChange={(show) => {
        setOpen(show);
        setError("");
        if (show) {
          setMembers([]);
          void load();
        }
      }}
    >
      <DialogTrigger asChild>
        <Button variant="ghost" size="icon" aria-label="Group settings">
          <Users size={19} />
        </Button>
      </DialogTrigger>
      <DialogContent className="max-h-[90dvh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle className="break-all">{chat.name}</DialogTitle>
        </DialogHeader>
        {error && (
          <p role="alert" className="text-sm text-destructive">
            {error}
          </p>
        )}
        {admin && (
          <ProfilePhoto name={chat.name} src={photo ?? chat.avatar} editing disabled={loading} onChange={(data) => void savePhoto(data)} onBusy={() => {}} />
        )}
        {admin && (
          <>
            <GroupReports chatId={chat.id}/>
            <form
              className="flex gap-2"
              onSubmit={(e) => {
                e.preventDefault();
                void update("rename", undefined, new FormData(e.currentTarget));
              }}
            >
              <Input
                required
                aria-label="Group name"
                name="name"
                defaultValue={chat.name}
                maxLength={120}
              />
              <Button disabled={loading}>Rename</Button>
            </form>
            <form
              className="space-y-2"
              onSubmit={(e) => {
                e.preventDefault();
                void update("add", undefined, new FormData(e.currentTarget));
                e.currentTarget.reset();
              }}
            >
              <div className="flex gap-2">
                <Input
                  required
                  name="emails"
                  placeholder="Registered emails"
                  type="email"
                  multiple
                />
                <Button disabled={loading}>Add</Button>
              </div>
              <p className="text-xs text-muted-foreground">
                Separate addresses with commas. New members can read previous
                messages and files.
              </p>
            </form>
          </>
        )}
        <h3 className="font-semibold">{members.length} members</h3>
        <ul className="divide-y">
          {members.map((m) => (
            <li
              key={m.id}
              className="py-2 flex items-center justify-between flex-wrap gap-2"
            >
              <span className="flex min-w-0 items-center gap-2 break-all">
                <Avatar className="h-8 w-8 shrink-0">
                  <AvatarImage src={m.avatar} alt="" />
                  <AvatarFallback name={m.name} className="text-xs">{m.name.split(/\s+/).map((w) => Array.from(w)[0]).slice(0, 2).join("").toUpperCase()}</AvatarFallback>
                </Avatar>
                {onMember && !m.self
                  ? <button type="button" className="rounded text-left hover:underline focus-visible:outline focus-visible:outline-2" onClick={() => onMember(m.id)}>{m.name}</button>
                  : m.name}
                {m.self ? " (you)" : ""}
                {m.admin ? " · Admin" : ""}
              </span>
              {admin && !m.self && (
                <div className="flex gap-1">
                  <Button
                    size="sm"
                    variant="outline"
                    disabled={loading}
                    onClick={() => update(m.admin ? "demote" : "promote", m.id)}
                  >
                    {m.admin ? "Demote" : "Promote"}
                  </Button>
                  <Button
                    size="sm"
                    variant="ghost"
                    className="text-destructive"
                    disabled={loading}
                    onClick={() => update("remove", m.id)}
                  >
                    Remove
                  </Button>
                </div>
              )}
            </li>
          ))}
        </ul>
        <Button
          variant="destructive"
          disabled={loading}
          onClick={() => update("leave")}
        >
          Leave group
        </Button>
      </DialogContent>
    </Dialog>
  );
}
