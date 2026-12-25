import { pendingSignup } from "@/lib/pending-signup";
import { AddAccountNotice } from "@/components/accounts/AddAccountNotice";
import { accountGate, maintenanceFrom, rememberGate } from "@/lib/platform-gate";
import { useAndroidBack } from "@/hooks/use-android-back";
import React, { useState, useEffect, useRef, useCallback } from "react";
import { Link, useNavigate } from "react-router-dom";
import { AuthLayout } from "@/components/AuthLayout";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import {
  InputOTP,
  InputOTPGroup,
  InputOTPSlot,
} from "@/components/ui/input-otp";
import { Mail, RefreshCw, ArrowLeft, Eye, EyeOff, Shield, KeyRound } from "lucide-react";
import { toast } from "@/hooks/use-toast";
import LoadingButton from "@/components/LoadingButton";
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
  const [showPassword, setShowPassword] = useState(false);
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
      <AuthLayout
        title="Two-Factor Authentication"
        subtitle="Enter the 6-digit code sent to your email"
      >
        <div className="space-y-6">
          <div className="text-center space-y-2">
            <div className="w-16 h-16 bg-emerald-100 dark:bg-emerald-900/30 rounded-full flex items-center justify-center mx-auto">
              <Shield className="w-8 h-8 text-emerald-600 dark:text-emerald-400" />
            </div>
            <p className="text-sm text-muted-foreground">
              We've sent a verification code to:
            </p>
            <p className="font-medium text-foreground">{email}</p>
          </div>

          <form onSubmit={handleOTPSubmit} className="space-y-6">
            <div className="space-y-4">
              <div className="flex justify-center">
                <InputOTP
                  value={otp}
                  onChange={(value) => setOtp(value)}
                  maxLength={6}
                  containerClassName="w-full max-w-[18rem]"
                >
                  <InputOTPGroup className="w-full">
                    {Array.from({ length: 6 }).map((_, index) => (
                      <InputOTPSlot
                        key={index}
                        index={index}
                        className="min-w-0 flex-1 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background"
                      />
                    ))}
                  </InputOTPGroup>
                </InputOTP>
              </div>

              <div className="text-center">
                {!canResend ? (
                  <p className="text-sm text-muted-foreground">
                    Resend code in {formatTime(timeLeft)}
                  </p>
                ) : (
                  <Button
                    type="button"
                    variant="ghost"
                    onClick={handleResend}
                    disabled={isResending}
                    className="text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium"
                  >
                    {isResending ? (
                      <>
                        <RefreshCw className="w-4 h-4 mr-2 animate-spin" />
                        Resending...
                      </>
                    ) : (
                      "Resend Code"
                    )}
                  </Button>
                )}
              </div>
              {error && (
                <div className="text-red-500 text-sm text-center">{error}</div>
              )}
            </div>

            <Button
              type="submit"
              disabled={loading || otp.length !== 6}
              className="w-full h-12 bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white font-medium rounded-xl shadow-lg transition-all duration-200 disabled:opacity-50"
            >
              {loading ? "Verifying..." : "Complete Sign In"}
            </Button>

            <div className="text-center space-y-4">
              <button
                type="button"
                onClick={handleBackToCredentials}
                className="inline-flex items-center space-x-2 text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium"
              >
                <ArrowLeft size={16} />
                <span>Back to login</span>
              </button>
            </div>
          </form>
        </div>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout title="Welcome back" subtitle="Sign in to pick up your conversations">
      <AddAccountNotice />
      <form onSubmit={handleCredentialsSubmit} className="space-y-6">
        <div className="space-y-2">
          <Label
            htmlFor="email"
            className="text-gray-700 dark:text-gray-300 font-medium"
          >
            Email Address
          </Label>
          <Input
            id="email"
            type="email"
            autoComplete="username webauthn"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            placeholder="Enter your email"
            className="h-12 bg-white/50 dark:bg-muted/50 border-gray-200 dark:border-border focus:border-emerald-400 focus:ring-emerald-400"
            required
          />
        </div>

        <div className="space-y-2">
          <Label
            htmlFor="password"
            className="text-gray-700 dark:text-gray-300 font-medium"
          >
            Password
          </Label>
          <div className="relative">
            <Input
              id="password"
              type={showPassword ? "text" : "password"}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="Enter your password"
              className="h-12 bg-white/50 dark:bg-muted/50 border-gray-200 dark:border-border focus:border-emerald-400 focus:ring-emerald-400 pr-10"
              required
            />
            <button
              type="button"
              onClick={() => setShowPassword(!showPassword)}
              className="absolute inset-y-0 right-0 pr-3 flex items-center text-gray-400 hover:text-gray-600 dark:text-gray-500 dark:hover:text-gray-300"
            >
              {showPassword ? (
                <EyeOff className="h-4 w-4" />
              ) : (
                <Eye className="h-4 w-4" />
              )}
            </button>
          </div>
        </div>
        <div className="flex justify-between">
          {!!error && (
            // @ts-ignore
            <div className="flex items-center text-red-500">{error}</div>
          )}
          <Link
            to="/forgot-password"
            className="text-sm self-end text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium"
          >
            Forgot password?
          </Link>
        </div>

        <LoadingButton
          className="w-full h-12 bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white font-medium rounded-xl shadow-lg transition-all duration-200"
          disabled={loading || passkeyBusy}
          loading={loading}
          loadingText=""
          type="submit"
        >
          Sign In
        </LoadingButton>

        {passkeySupported && (
          <Button
            type="button"
            variant="outline"
            disabled={loading || passkeyBusy}
            onClick={() => void handlePasskeySignIn(false)}
            className="w-full h-12 gap-2 rounded-xl border-border font-medium"
          >
            <KeyRound className="h-4 w-4" aria-hidden="true" />
            {passkeyBusy ? "Checking passkey…" : "Sign in with passkey"}
          </Button>
        )}

        <div className="text-center pt-4">
          <span className="text-gray-600 dark:text-gray-400">
            Don't have an account?{" "}
          </span>
          <Link
            to="/register"
            className="text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium"
          >
            Sign up
          </Link>
        </div>
      </form>
      <ServerAddressField />
    </AuthLayout>
  );
};

export default Login;
