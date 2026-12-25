import { useAndroidBack } from "@/hooks/use-android-back";
import { useState } from "react";
import { Link } from "react-router-dom";
import { AuthLayout } from "@/components/AuthLayout";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";

export default function ForgotPassword() {
  const { fetch, loading } = useAxios();
  const [email, setEmail] = useState("");
  const [challenge, setChallenge] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [done, setDone] = useState(false);
  useAndroidBack(50, () => {
    if (loading) return true;
    if (done || challenge === null) return false;
    setChallenge(null);
    setError("");
    return true;
  });
  return (
    <AuthLayout
      title="Recover your account"
      subtitle={
        done
          ? "Password updated. Sign in again on each device."
          : challenge === null
            ? "Use your email or a saved recovery code."
            : challenge
              ? "If this account exists, enter the email code within ten minutes."
              : "Enter your saved recovery code."
      }
    >
      {!done && (
        <form
          className="space-y-4"
          onSubmit={async (event) => {
            event.preventDefault();
            setError("");
            const form = new FormData(event.currentTarget);
            const reset = challenge !== null;
            if (reset && form.get("password") !== form.get("confirm"))
              return setError("Passwords do not match.");
            const { status, data } = await fetch(
              reset ? "/auth/reset" : "/auth/forgot",
              {
                method: "POST",
                data: reset
                  ? {
                      email,
                      challenge,
                      code: String(form.get("code")).trim(),
                      password: form.get("password"),
                    }
                  : { email },
              },
            );
            if (status === 202) setChallenge(data.challenge);
            else if (status === 200) setDone(true);
            else
              setError(
                status === 429
                  ? "Too many attempts. Try again later."
                  : data.code === "MAIL_DISABLED"
                    ? "Email is disabled on this server. Use a saved recovery code."
                    : data.code === "WEAK_PASSWORD"
                    ? "That password is too easy to guess. Pick a longer or less common one."
                    : data.code === "INVALID_PASSWORD"
                      ? "Use 8 to 72 bytes for your password."
                      : "Check your code or request another one.",
              );
          }}
        >
          <label className="block">
            Email
            <Input
              type="email"
              required
              autoComplete="email"
              value={email}
              readOnly={challenge !== null}
              onChange={(e) => setEmail(e.target.value)}
            />
          </label>
          {challenge !== null && (
            <>
              <label className="block">
                {challenge ? "Email code" : "Recovery code"}
                <Input required name="code" autoComplete="one-time-code" />
              </label>
              <label className="block">
                New password
                <Input
                  required
                  type="password"
                  name="password"
                  autoComplete="new-password"
                  minLength={8}
                />
              </label>
              <label className="block">
                Confirm password
                <Input
                  required
                  type="password"
                  name="confirm"
                  autoComplete="new-password"
                  minLength={8}
                />
              </label>
              <p className="text-sm text-muted-foreground">
                Resetting signs you out everywhere and invalidates saved
                recovery codes.
              </p>
            </>
          )}
          {error && (
            <p role="alert" className="text-sm text-destructive">
              {error}
            </p>
          )}
          <Button className="w-full" disabled={loading}>
            {challenge === null ? "Email me a code" : "Reset password"}
          </Button>
          <Button
            type="button"
            className="w-full"
            variant="outline"
            disabled={loading}
            onClick={() => {
              setError("");
              setChallenge(challenge === null ? "" : null);
            }}
          >
            {challenge === null ? "Use a saved recovery code" : "Start over"}
          </Button>
        </form>
      )}
      <Link className="block mt-5 text-center underline" to="/login">
        Back to sign in
      </Link>
    </AuthLayout>
  );
}
