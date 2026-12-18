import { useEffect, useState } from "react";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";

type Visibility = "chats" | "nobody";
const OPTIONS: { id: Visibility; label: string; detail: string }[] = [
  { id: "chats", label: "People I chat with", detail: "Anyone you share a chat or group with" },
  { id: "nobody", label: "Nobody", detail: "Your photo is hidden; others see your initials" },
];

/** Who can see the profile photo. */
export function PhotoPrivacySetting({ disabled = false }: { disabled?: boolean }) {
  const { fetch, loading } = useAxios<{ photoVisibility?: Visibility }>();
  const { toast } = useToast();
  const [value, setValue] = useState<Visibility | null>(null);

  useEffect(() => {
    if (disabled) return;
    void fetch("/privacy").then(r => { if (r.status === 200 && r.data?.photoVisibility) setValue(r.data.photoVisibility); });
  }, [fetch, disabled]);

  const save = async (next: Visibility) => {
    const previous = value;
    setValue(next);
    const r = await fetch("/privacy", { method: "PUT", data: { photoVisibility: next } });
    if (r.status !== 200) { setValue(previous); toast({ title: "Photo privacy could not be saved", variant: "destructive" }); }
  };

  return (
    <fieldset className="space-y-2" disabled={disabled || loading || value === null}>
      <legend className="mb-1 text-sm font-semibold">Who can see my profile photo</legend>
      {OPTIONS.map(o => (
        <label key={o.id} className="flex cursor-pointer items-start gap-3 rounded-lg border border-border p-3 has-[:checked]:border-emerald-600">
          <input type="radio" name="photo-visibility" className="mt-1 accent-emerald-600" checked={value === o.id} onChange={() => void save(o.id)} />
          <span><span className="block text-sm font-medium">{o.label}</span><span className="block text-xs text-muted-foreground">{o.detail}</span></span>
        </label>
      ))}
      {disabled && <p className="text-xs text-muted-foreground">Sign in to choose who sees your photo.</p>}
    </fieldset>
  );
}
