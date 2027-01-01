import { pendingSignup } from "@/lib/pending-signup";
import { AddAccountNotice } from "@/components/accounts/AddAccountNotice";
import { accountGate, maintenanceFrom, rememberGate } from "@/lib/platform-gate";
import { useAndroidBack } from "@/hooks/use-android-back";
import React, { useState, useEffect, useRef, useCallback } from "react";
import { Link, useNavigate } from "react-router-dom";
import { AuthLayout } from "@/components/AuthLayout";
import { CodeField, Field, FormError, PasswordField } from "@/components/guest/fields";
import { KeyRound, Loader2 } from "lucide-react";
import { toast } from "@/hooks/use-toast";
import { useAxios } from "@/hooks/use-axios";
import { useLoader } from "@/contexts/LoaderContext";
import { ServerAddressField } from "@/components/android/ServerAddressField";
import { apiServerOrigin } from "@/lib/api-base";
import { apiErrorMessage } from "@/lib/api-errors";
import {
  checkPasskeySupport,
  hasRegisteredPasskeyHint,
  signInWithPasskey,
} from "@/lib/passkey";

const Login = () => {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [otp, setOtp] = useState("");
  const [step, setStep] = useState<"credentials" | "otp">("credentials");
  const [isResending, setIsResending] = useState(false);
  const [timeLeft, setTimeLeft] = useState(60);
  const [canResend, setCanResend] = useState(false);
  const [typingPassword, setTypingPassword] = useState(false);
  const { fetch, loading } = useAxios();
  const { setLoading } = useLoader();
  const [error, setError] = useState("");
  const [passkeySupported, setPasskeySupported] = useState(false);
  const [passkeyBusy, setPasskeyBusy] = useState(false);
  const autoPrompted = useRef(false);
  const navigate = useNavigate();

  const handlePasskeySignIn = useCallback(async (automatic: boolean) => {
    setPasskeyBusy(true);
    if (!automatic) setError("");
    const result = await signInWithPasskey(fetch, apiServerOrigin());
    setPasskeyBusy(false);
    if (result.ok) {
      toast({
        title: "Login Successful!",
        description: "Welcome back to your account.",
      });
      navigate("/chat");
      return;
    }
    if (result.cancelled) return;
    if (!automatic && result.error) setError(result.error);
  }, [fetch, navigate]);

  useEffect(() => {
    let active = true;
    void checkPasskeySupport().then((support) => {
      if (!active) return;
      setPasskeySupported(support.supported);
      if (
        support.supported &&
        step === "credentials" &&
        !autoPrompted.current &&
        hasRegisteredPasskeyHint(apiServerOrigin())
      ) {
        autoPrompted.current = true;
        void handlePasskeySignIn(true);
      }
    });
    return () => { active = false; };
  }, [handlePasskeySignIn, step]);

  useEffect(() => {
    if (step === "otp" && timeLeft > 0) {
      const timer = setTimeout(() => setTimeLeft(timeLeft - 1), 1000);
      return () => clearTimeout(timer);
    } else if (timeLeft === 0) {
      setCanResend(true);
    }
  }, [timeLeft, step]);

  const handleCredentialsSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);

    const { data, status } = await fetch("/auth/login", {
      method: "POST",
      data: {
        email,
        password,
      },
      withCredentials: true,
    });
    if (status === 429) { setLoading(false); return setError("Too many attempts. Try again in 15 minutes."); }
    const gate = accountGate(status, data);
    if (gate) { rememberGate(gate); setLoading(false); return navigate("/banned"); }
    if (maintenanceFrom(status, data)) { setLoading(false); return navigate("/maintenance"); }
    if ([401, 404].includes(status)) {
      setLoading(false);
      const unfinished = pendingSignup();
      if (unfinished && unfinished.email.toLowerCase() === email.trim().toLowerCase())
        return setError("This account isn't created yet: finish signing up with the code we emailed you.");
      return setError("Invalid email or password");
    }
    if (status === 0 || status >= 500 || (status === 403 && ["CROSS_SITE_REQUEST", "ORIGIN_NOT_ALLOWED"].includes(data?.code))) {
      setLoading(false);
      return setError(apiErrorMessage({ status, code: data?.code, detail: data?.detail }, apiServerOrigin()));
    }
    setError("");
    manageResponse(data?.code || data?.status || "UNKNOWN_ERROR");
    setLoading(false);
  };

  const manageResponse = (code) => {
    switch (code) {
      case "INVALID_EMAIL_OR_PASSWORD":
        setError("Invalid email or password");
        break;
      case "OTP_SENT":
      case "OTP_ALREADY_SENT":
        setTimeLeft(60);
        setCanResend(false);
        toast({
          title: "2FA Required",
          description: `A 6-digit verification code has been sent to ${email}`,
        });
        setStep("otp");
        break;
      case "LOGIN_SUCCESS":
        toast({
          title: "Login Successful!",
          description: "Welcome back to your account.",
        });
        navigate("/chat");
        break;
      case "UNAUTHORIZED":
        setStep("credentials");
        setTimeLeft(60);
        setCanResend(false);
        break;
      case "USER_BANNED":
      case 403:
        navigate("/banned");
        break;
      default:
        toast({
          title: "Oops!",
          description: "Something went wrong",
          variant: "destructive",
        });
        break;
    }
  };

  const handleOTPSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (otp.length !== 6) {
      toast({
        title: "Invalid Code",
        description: "Please enter a 6-digit verification code",
        variant: "destructive",
      });
      return;
    }

    const { data, status, ...rest } = await fetch("/auth/verify-otp", {
      data: {
        code: otp,
      },
      method: "PUT",
      withCredentials: true,
    });

    console.log(data, rest, status);

    if (!data) {
      setError("");
      return setStep("credentials");
    }

    manageResponse(data.code || data.status || "UNKNOWN_ERROR");

    if (status >= 200 && status < 300) {
      toast({
        title: data.messsage,
        description: "You have successfully logged in.",
      });
      navigate("/chat");
      return;
    } else {
      setError(data.message || "Invalid verification code");
    }
  };

  const handleResend = async () => {
    setIsResending(true);

    // Simulate resend OTP
    setTimeout(() => {
      setIsResending(false);
      setTimeLeft(60);
      setCanResend(false);
      toast({
        title: "Code Resent",
        description: "A new verification code has been sent to your email.",
      });
    }, 1000);
  };

  const formatTime = (seconds: number) => {
    const mins = Math.floor(seconds / 60);
    const secs = seconds % 60;
    return `${mins}:${secs.toString().padStart(2, "0")}`;
  };

  const handleBackToCredentials = () => {
    setStep("credentials");
    setOtp("");
    setTimeLeft(60);
    setCanResend(false);
  };

  useAndroidBack(50, () => {
    if (loading || isResending) return true;
    if (step !== "otp") return false;
    handleBackToCredentials();
    return true;
  });

  if (step === "otp") {
    return (
      <AuthLayout title="Check your email" subtitle="Enter the 6-digit code we emailed you">
        <form onSubmit={handleOTPSubmit} className="space-y-5">
          <p className="break-words text-center font-semibold">{email}</p>
          <CodeField value={otp} onChange={setOtp} />
          <div className="text-center">
            {!canResend ? (
              <p className="g-muted text-[15px]">Send a new code in {formatTime(timeLeft)}</p>
            ) : (
              <button type="button" onClick={handleResend} disabled={isResending} className="g-link min-h-11 px-3">
                {isResending ? "Sending…" : "Send a new code"}
              </button>
            )}
          </div>
          <FormError>{error}</FormError>
          <button type="submit" disabled={loading || otp.length !== 6} className="g-btn w-full">{loading ? "Checking…" : "Sign in"}</button>
          <button type="button" onClick={handleBackToCredentials} className="g-link mx-auto block min-h-11 px-3">Back to sign in</button>
        </form>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout title="Welcome back" subtitle="Sign in to pick up your conversations" mood={typingPassword ? "Sleepy" : "Plain"}>
      <AddAccountNotice />
      <form onSubmit={handleCredentialsSubmit} className="space-y-5">
        <Field id="email" label="Email address" type="email" autoComplete="username webauthn" required
          value={email} onChange={(e) => setEmail(e.target.value)} placeholder="Enter your email" />
        <div>
          <PasswordField id="password" label="Password" autoComplete="current-password" required
            value={password} onChange={(e) => setPassword(e.target.value)} placeholder="Enter your password"
            onFocus={() => setTypingPassword(true)} onBlur={() => setTypingPassword(false)} />
          <div className="mt-3 text-right"><Link to="/forgot-password" className="g-link text-[15px]">Forgot password?</Link></div>
        </div>
        <FormError>{error}</FormError>
        <div className="space-y-3">
          <button type="submit" className="g-btn w-full" disabled={loading || passkeyBusy}>
            {loading && <Loader2 className="h-5 w-5 animate-spin" aria-hidden="true" />}{loading ? "Signing in…" : "Sign in"}
          </button>
          {passkeySupported && (
            <button type="button" className="g-btn plain w-full" disabled={loading || passkeyBusy} onClick={() => void handlePasskeySignIn(false)}>
              <KeyRound className="h-5 w-5" aria-hidden="true" />{passkeyBusy ? "Checking passkey…" : "Sign in with a passkey"}
            </button>
          )}
        </div>
        <p className="g-muted pt-1 text-center">Don't have an account? <Link to="/register" className="g-link">Sign up</Link></p>
      </form>
      <ServerAddressField />
    </AuthLayout>
  );
};

export default Login;
