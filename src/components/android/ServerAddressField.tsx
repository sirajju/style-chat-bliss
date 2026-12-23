import { clearNativeShares } from "@/lib/android-media-picker";
import { useState } from "react";
import { Server } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { apiServerMissing, apiServerOrigin } from "@/lib/api-base";
import { detectPlatform, saveServerOrigin, getSavedServerOrigin } from "@/lib/platform";
import { clearNativePush } from "@/lib/android-push";

/**
 * Android only: shows which Bliss server the app talks to and lets the user
 * choose one before signing in. The address is validated (HTTPS outside
 * loopback, origin only) and the app reloads so every request, stream and
 * media URL uses it. Renders nothing on the web, which stays same-origin.
 */
export function ServerAddressField() {
  const missing = apiServerMissing();
  const current = apiServerOrigin();
  const [editing, setEditing] = useState(missing);
  const [value, setValue] = useState(current);
  const [error, setError] = useState("");
  if (detectPlatform() !== "android") return null;

  const save = async () => {
    const result = saveServerOrigin(value);
    if (!result.ok) return setError(result.error || "Invalid server address.");
    if (getSavedServerOrigin() !== current) await Promise.all([clearNativePush(), clearNativeShares()]);
    window.location.reload();
  };

  return (
    <div className="mt-5 rounded-xl border border-border bg-muted/30 p-3 text-xs">
      <div className="flex items-center gap-2">
        <Server className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
        <span className="min-w-0 flex-1 truncate text-muted-foreground">
          Server: <span className="font-mono text-foreground">{current ? new URL(current).host : "not set"}</span>
        </span>
        {!editing && (
          <Button type="button" variant="ghost" size="sm" className="h-8 px-2 text-xs" onClick={() => setEditing(true)}>
            Change
          </Button>
        )}
      </div>
      {editing && (
        <form className="mt-2 space-y-2" onSubmit={e => { e.preventDefault(); save(); }}>
          <div className="flex gap-2">
            <Input
              value={value}
              onChange={e => { setValue(e.target.value); setError(""); }}
              placeholder="https://bliss.example.ts.net"
              aria-label="Bliss server address"
              inputMode="url"
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              className="h-10 flex-1 font-mono text-xs"
            />
            <Button type="submit" size="sm" className="min-h-10">Save</Button>
          </div>
          {error && <p className="text-red-500" role="alert">{error}</p>}
        </form>
      )}
    </div>
  );
}
