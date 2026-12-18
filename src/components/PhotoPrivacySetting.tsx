import { useEffect, useState } from "react";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";

type Visibility = "chats" | "nobody";
type Field = "photoVisibility" | "infoVisibility";

const TEXT: Record<Field, { legend: string; nobody: string; failed: string; signIn: string }> = {
  photoVisibility: { legend: "Who can see my profile photo", nobody: "Your photo is hidden; others see your initials", failed: "Photo privacy could not be saved", signIn: "Sign in to choose who sees your photo." },
  infoVisibility: { legend: "Who can see my about, email, phone and location", nobody: "Others see only your name in Contact info", failed: "Profile privacy could not be saved", signIn: "Sign in to choose who sees your details." },
};

function VisibilitySetting({ field, disabled }: { field: Field; disabled: boolean }) {
  const { fetch, loading } = useAxios<Partial<Record<Field, Visibility>>>();
  const { toast } = useToast();
  const [value, setValue] = useState<Visibility | null>(null);
  const text = TEXT[field];

  useEffect(() => {
    if (disabled) return;
    void fetch("/privacy").then(r => { const v = r.status === 200 ? r.data?.[field] : undefined; if (v) setValue(v); });
  }, [fetch, disabled, field]);

  const save = async (next: Visibility) => {
    const previous = value;
    setValue(next);
    const r = await fetch("/privacy", { method: "PUT", data: { [field]: next } });
    if (r.status !== 200) { setValue(previous); toast({ title: text.failed, variant: "destructive" }); }
  };

  const options: { id: Visibility; label: string; detail: string }[] = [
    { id: "chats", label: "People I chat with", detail: "Anyone you share a chat or group with" },
    { id: "nobody", label: "Nobody", detail: text.nobody },
  ];
  return (
    <fieldset className="space-y-2" disabled={disabled || loading || value === null}>
      <legend className="mb-1 text-sm font-semibold">{text.legend}</legend>
      {options.map(o => (
        <label key={o.id} className="flex cursor-pointer items-start gap-3 rounded-lg border border-border p-3 has-[:checked]:border-emerald-600">
          <input type="radio" name={field} className="mt-1 accent-emerald-600" checked={value === o.id} onChange={() => void save(o.id)} />
          <span><span className="block text-sm font-medium">{o.label}</span><span className="block text-xs text-muted-foreground">{o.detail}</span></span>
        </label>
      ))}
      {disabled && <p className="text-xs text-muted-foreground">{text.signIn}</p>}
    </fieldset>
  );
}

/** Who can see the profile photo. */
export function PhotoPrivacySetting({ disabled = false }: { disabled?: boolean }) {
  return <VisibilitySetting field="photoVisibility" disabled={disabled} />;
}

/** Who can see about, email, phone and location in Contact info. */
export function InfoPrivacySetting({ disabled = false }: { disabled?: boolean }) {
  return <VisibilitySetting field="infoVisibility" disabled={disabled} />;
}
