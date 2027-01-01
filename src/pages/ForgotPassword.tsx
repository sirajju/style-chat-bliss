import { useAndroidBack } from "@/hooks/use-android-back";
import { useState } from "react";
import { Link } from "react-router-dom";
import { AuthLayout } from "@/components/AuthLayout";
import { Field, FormError, PasswordField } from "@/components/guest/fields";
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
          className="space-y-5"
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
          <Field id="email" label="Email address" type="email" required autoComplete="email"
            value={email} readOnly={challenge !== null} onChange={(e) => setEmail(e.target.value)} />
          {challenge !== null && (
            <>
              <Field id="code" name="code" label={challenge ? "Email code" : "Recovery code"} required autoComplete="one-time-code" />
              <PasswordField id="password" name="password" label="New password" required autoComplete="new-password" minLength={8} />
              <PasswordField id="confirm" name="confirm" label="Confirm password" required autoComplete="new-password" minLength={8}
                hint="A new password signs you out everywhere and ends your saved recovery codes." />
            </>
          )}
          <FormError>{error}</FormError>
          <div className="space-y-3">
            <button type="submit" className="g-btn w-full" disabled={loading}>
              {challenge === null ? "Email me a code" : "Reset password"}
            </button>
            <button
              type="button"
              className="g-btn plain w-full"
              disabled={loading}
              onClick={() => {
                setError("");
                setChallenge(challenge === null ? "" : null);
              }}
            >
              {challenge === null ? "Use a saved recovery code" : "Start over"}
            </button>
          </div>
        </form>
      )}
      <Link className={done ? "g-btn w-full" : "g-link mx-auto mt-6 block w-fit"} to="/login">{done ? "Sign in" : "Back to sign in"}</Link>
    </AuthLayout>
  );
}
