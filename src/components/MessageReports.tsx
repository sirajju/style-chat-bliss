import { useState, useEffect, useCallback, useRef } from "react";
import { Flag } from "lucide-react";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import type { Chat, Message } from "@/pages/Index";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "./ui/dialog";
import { Button } from "./ui/button";

export function ReportDialog({
  chat,
  message,
  close,
}: {
  chat: Chat;
  message: Message;
  close: () => void;
}) {
  const { fetch, loading } = useAxios();
  const { toast } = useToast();
  const [error, setError] = useState("");
  const [reason, setReason] = useState("");
  const submitting = useRef(false);
  async function submit() {
    if (!reason || submitting.current) return;
    submitting.current = true;
    setError("");
    try {
      const result = await fetch(
        "/chats/" +
          encodeURIComponent(chat.id) +
          "/messages/" +
          encodeURIComponent(message.id) +
          "/report",
        { method: "POST", data: { reason, text: message.text } },
      );
      if (result.status === 200) {
        close();
        toast({
          title: "Report submitted",
          description:
            "The message will stay visible until a reviewer removes it.",
        });
      } else
        setError(
          result.status === 404
            ? "Message changed or no longer available. Close this form and check the chat."
            : result.status === 429
              ? result.data?.code === "REPORT_QUEUE_FULL"
                ? "The pending report limit has been reached. Try again after reports are reviewed."
                : "Too many report attempts. Try again later."
              : "Could not submit the report. Please try again.",
        );
    } finally {
      submitting.current = false;
    }
  }
  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open && !submitting.current) close();
      }}
    >
      <DialogContent className="max-h-[90dvh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>Report message</DialogTitle>
          <DialogDescription>
            {chat.group
              ? "Group admins and the server owner"
              : "The server owner"}{" "}
            can review this message and your reason. The review queue hides your
            name.
          </DialogDescription>
        </DialogHeader>
        <blockquote className="border-l-2 pl-3 text-sm break-all line-clamp-4">
          {message.text}
        </blockquote>
        <fieldset disabled={loading} className="space-y-1">
          <legend className="text-sm font-medium mb-2">
            Why are you reporting this?
          </legend>
          {["Spam", "Harassment", "Scam", "Inappropriate content", "Other"].map(
            (option) => (
              <label
                key={option}
                className="flex items-center gap-3 rounded-lg hover:bg-muted p-2 cursor-pointer"
              >
                <input
                  className="size-4 accent-emerald-600"
                  type="radio"
                  name="reason"
                  value={option}
                  checked={reason === option}
                  onChange={() => setReason(option)}
                />
                {option}
              </label>
            ),
          )}
        </fieldset>
        {error && (
          <p role="alert" className="text-sm text-destructive">
            {error}
          </p>
        )}
        <div className="flex justify-end gap-2">
          <Button variant="outline" disabled={loading} onClick={close}>
            Cancel
          </Button>
          <Button disabled={!reason || loading} onClick={submit}>
            {loading ? "Submitting…" : "Submit report"}
          </Button>
        </div>
      </DialogContent>
    </Dialog>
  );
}

type Report = {
  id: string;
  author: string;
  text: string;
  reason: string;
  created: number;
};
export function GroupReports({ chatId }: { chatId: string }) {
  const { fetch, loading } = useAxios<Report[]>();
  const [list, setList] = useState<Report[]>([]);
  const [error, setError] = useState("");
  const path = "/groups/" + encodeURIComponent(chatId) + "/reports";
  const refresh = useCallback(async () => {
    const r = await fetch(path);
    if (r.status === 200) setList(r.data);
    else {
      setList([]);
      setError("Could not load reports. Check your admin access.");
    }
  }, [path, fetch]);
  useEffect(() => {
    void refresh();
  }, [refresh]);
  async function review(id: string, action: "dismiss" | "remove") {
    if (
      action === "remove" &&
      !window.confirm("Remove this message and any attached file for everyone?")
    )
      return;
    setError("");
    const r = await fetch(path + "/" + id, {
      method: "POST",
      data: { action },
    });
    if (r.status !== 200)
      setError(
        r.status === 404
          ? "Report changed or already resolved. Review the updated list."
          : "Unable to save this decision.",
      );
    await refresh();
  }
  return (
    <section className="border-y py-2 space-y-2">
      <div className="flex items-center gap-2">
        <Flag size={16} />
        <h3 className="font-medium flex-1">
          Reports ({list.length}
          {list.length === 50 ? "+" : ""})
        </h3>
        <Button
          variant="ghost"
          size="sm"
          disabled={loading}
          onClick={() => {
            setError("");
            void refresh();
          }}
        >
          Refresh
        </Button>
      </div>
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
      {list.map((item) => (
        <article
          className="rounded-lg bg-muted p-3 space-y-2 text-sm"
          key={item.id}
        >
          <p className="font-medium break-all">
            {item.reason} · {item.author}
          </p>
          <time className="text-xs text-muted-foreground">
            {new Date(item.created * 1000).toLocaleString()}
          </time>
          <p className="whitespace-pre-wrap break-all max-h-40 overflow-auto">
            {item.text}
          </p>
          <div className="flex flex-wrap gap-2">
            <Button
              variant="outline"
              size="sm"
              disabled={loading}
              onClick={() => review(item.id, "dismiss")}
            >
              Dismiss
            </Button>
            <Button
              variant="destructive"
              size="sm"
              disabled={loading}
              onClick={() => review(item.id, "remove")}
            >
              Remove message
            </Button>
          </div>
        </article>
      ))}
    </section>
  );
}
