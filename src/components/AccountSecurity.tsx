import { useState, useEffect } from "react";
import { useAxios } from "@/hooks/use-axios";
import { Input } from "./ui/input";
import { Button } from "./ui/button";
import { PasskeySettings } from "./security/PasskeySettings";

export function AccountSecurity() {
  const { fetch, loading } = useAxios();
  const [state, setState] = useState<{ verified: boolean; mail: boolean; recoveryCode?: boolean }>();
  const [challenge, setChallenge] = useState("");
  const [backup, setBackup] = useState("");
  const [error, setError] = useState("");
  useEffect(() => {
    void fetch("/security").then((r) =>
      r.status === 200
        ? setState(r.data)
        : setError("Unable to load security settings."),
    );
  }, [fetch]);
  return (
    <div className="space-y-4">
      <PasskeySettings />
      {state && (
        <>
          <p className="text-sm">
            {state.verified
              ? "Email verified"
              : state.mail
                ? "Verify your account email with a six-digit code."
                : "Email unverified. Mail is disabled on this server."}
          </p>
          {!state.verified && state.mail && (
            <form
              className="space-y-2"
              onSubmit={async (e) => {
                e.preventDefault();
                setError("");
                const { status, data } = await fetch("/security/verify", {
                  method: "POST",
                  data: {
                    challenge,
                    code: new FormData(e.currentTarget).get("code") || "",
                  },
                });
                if (status === 202) setChallenge(data.challenge);
                else if (status === 200) setState({ ...state, verified: true });
                else
                  setError(
                    status === 429
                      ? "Please wait before requesting another code."
                      : "Could not verify. Check the code or try again.",
                  );
              }}
            >
              {challenge && (
                <Input
                  autoComplete="one-time-code"
                  required
                  name="code"
                  placeholder="Six-digit code"
                  inputMode="numeric"
                />
              )}
              <Button disabled={loading}>
                {challenge ? "Verify email" : "Send code"}
              </Button>
              {challenge && (
                <Button
                  variant="ghost"
                  type="button"
                  onClick={() => setChallenge("")}
                >
                  Start over
                </Button>
              )}
            </form>
          )}
          <form
            id="recovery-code"
            className="scroll-mt-4 space-y-3 border-t pt-4"
            onSubmit={async (e) => {
              e.preventDefault();
              setError("");
              setBackup("");
              const form = e.currentTarget;
              const { status, data } = await fetch("/security/recovery", {
                method: "POST",
                data: { password: new FormData(form).get("password") },
              });
              form.reset();
              if (status === 200) { setBackup(data.code); setState({ ...state, recoveryCode: true }); }
              else
                setError(
                  status === 429
                    ? "Try again in 15 minutes."
                    : "Check your current password.",
                );
            }}
          >
            <h3 className="font-medium">One-time recovery code</h3>
            <p className="text-sm text-muted-foreground">
              Save this code offline to reset your password without email.
              Generating a code replaces your previous one.
            </p>
            {state.recoveryCode !== undefined && (
              <p className="text-sm font-medium">
                {state.recoveryCode ? "A recovery code is saved." : "You haven't saved a recovery code yet."}
              </p>
            )}
            <Input
              required
              name="password"
              type="password"
              placeholder="Current password"
              autoComplete="current-password"
            />
            <Button disabled={loading}>Generate recovery code</Button>
            {backup && (
              <div role="status" className="rounded-lg bg-muted p-3">
                Shown only once
                <code className="block select-all break-all mt-2">
                  {backup}
                </code>
              </div>
            )}
          </form>
        </>
      )}
      {error && (
        <p role="alert" className="text-destructive">
          {error}
        </p>
      )}
    </div>
  );
}
