import { accountGate, maintenanceFrom, rememberGate } from "@/lib/platform-gate";
import { useAndroidBack } from "@/hooks/use-android-back";

import React, { useState, useEffect } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { AuthLayout } from '@/components/AuthLayout';
import { CodeField, Field, PasswordField } from '@/components/guest/fields';
import { useAxios } from '@/hooks/use-axios';
import { toast } from '@/hooks/use-toast';
import { ServerAddressField } from '@/components/android/ServerAddressField';
import { apiServerOrigin } from '@/lib/api-base';
import { apiErrorMessage } from '@/lib/api-errors';
import { forgetPendingSignup, pendingSignup, rememberPendingSignup } from '@/lib/pending-signup';

const Register = () => {
  const {fetch} = useAxios();
  const navigate = useNavigate();
  const [formData, setFormData] = useState({
    firstName: '',
    lastName: '',
    email: '',
    password: '',
    confirmPassword: ''
  });
  const [challenge,setChallenge] = useState("");
  const [otp, setOtp] = useState('');
  const [step, setStep] = useState<'details' | 'otp'>('details');
  const [isLoading, setIsLoading] = useState(false);
  const [isResending, setIsResending] = useState(false);
  const [timeLeft, setTimeLeft] = useState(60);
  const [canResend, setCanResend] = useState(false);
  const [typingPassword, setTypingPassword] = useState(false);
  // After a reload the code screen comes back; the password is never stored, so it is asked again there.
  const [needsPassword, setNeedsPassword] = useState(false);
  useEffect(() => {
    const saved = pendingSignup();
    if (!saved) return;
    setFormData(f => ({ ...f, firstName: saved.firstName, lastName: saved.lastName, email: saved.email }));
    setChallenge(saved.challenge); setStep('otp'); setNeedsPassword(true); setTimeLeft(0); setCanResend(true);
  }, []);

  useEffect(() => {
    if (step === 'otp' && timeLeft > 0) {
      const timer = setTimeout(() => setTimeLeft(timeLeft - 1), 1000);
      return () => clearTimeout(timer);
    } else if (timeLeft === 0) {
      setCanResend(true);
    }
  }, [timeLeft, step]);

  const handleInputChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    setFormData({
      ...formData,
      [e.target.name]: e.target.value
    });
  };

  const handleDetailsSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    
    if (formData.password !== formData.confirmPassword) {
      toast({
        title: "Password Mismatch",
        description: "Passwords do not match. Please try again.",
        variant: "destructive",
      });
      return;
    }

    if (formData.password.length < 8) {
      toast({
        title: "Weak Password",
        description: "Password must be at least 8 characters long.",
        variant: "destructive",
      });
      return;
    }

    await register("");
  };

  const register = async (code:string) => {
    setIsLoading(true);
    try {
      const {firstName,lastName,email,password}=formData;
      const {status,data}=await fetch("/auth/register",{method:"POST",data:{firstName,lastName,email,password,challenge:code?challenge:"",code}});
      const gate=accountGate(status,data);
      if(status===201||gate) forgetPendingSignup();
      if(status===201) navigate("/chat");
      else if(gate){rememberGate(gate);navigate("/banned");}
      else if(maintenanceFrom(status,data)) navigate("/maintenance");
      else if(status===202){
        setStep("otp");setChallenge(data.challenge);setOtp("");setTimeLeft(60);setCanResend(false);
        rememberPendingSignup({firstName,lastName,email,challenge:data.challenge});
        if(data.resumed) toast({title:"Code already sent",description:"Use the code in the email we just sent you."});
      } else if(data?.code==="MAIL_FAILED") toast({title:"Couldn't send the code",description:"The email didn't go out. Wait a moment and try again.",variant:"destructive"});
      else if(status===0||status>=500||(status===403&&["CROSS_SITE_REQUEST","ORIGIN_NOT_ALLOWED"].includes(data?.code))) toast({title:"Couldn't create your account",description:apiErrorMessage({status,code:data?.code,detail:data?.detail},apiServerOrigin()),variant:"destructive"});
      else toast({title:status===429?"Please wait before trying again":data.code==="WEAK_PASSWORD"?"That password is too easy to guess. Pick a longer or less common one.":data.code==="MAIL_FAILED"?"Could not send the email. Try again in a moment.":data.code==="INVALID_CODE"?"Invalid or expired code":"Check your details or try signing in",variant:"destructive"});
    } finally {setIsLoading(false)}
  };
  const handleOTPSubmit = async (e:React.FormEvent) => {e.preventDefault();if(otp.length===6)await register(otp)};
  const handleResend = async () => {setIsResending(true);try{await register("")}finally{setIsResending(false)}};

  const formatTime = (seconds: number) => {
    const mins = Math.floor(seconds / 60);
    const secs = seconds % 60;
    return `${mins}:${secs.toString().padStart(2, '0')}`;
  };

  const handleBackToDetails = () => {
    forgetPendingSignup(); setNeedsPassword(false);
    setStep('details');
    setOtp('');
    setTimeLeft(60);
    setCanResend(false);
  };

  useAndroidBack(50, () => {
    if (isLoading || isResending) return true;
    if (step !== 'otp') return false;
    handleBackToDetails();
    return true;
  });

  if (step === 'otp') {
    return (
      <AuthLayout title="Check your email" subtitle="Enter the 6-digit code we emailed you">
        <form onSubmit={handleOTPSubmit} className="space-y-5">
          <p className="break-words text-center font-semibold">{formData.email}</p>
          {needsPassword && (
            <PasswordField id="resume-password" label="Your password" autoComplete="new-password" value={formData.password}
              onChange={e => setFormData(f => ({ ...f, password: e.target.value, confirmPassword: e.target.value }))}
              placeholder="The password you chose" hint="You reloaded the page, so enter your password again with the code." />
          )}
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
          <button type="submit" disabled={isLoading || otp.length !== 6} className="g-btn w-full">{isLoading ? "Creating your account…" : "Create account"}</button>
          <button type="button" onClick={handleBackToDetails} className="g-link mx-auto block min-h-11 px-3">Change your details</button>
        </form>
      </AuthLayout>
    );
  }

  const eyes = { onFocus: () => setTypingPassword(true), onBlur: () => setTypingPassword(false) };
  return (
    <AuthLayout title="Create account" subtitle="It takes a minute. Your chats stay on this server." mood={typingPassword ? 'Sleepy' : 'Plain'}>
      <form onSubmit={handleDetailsSubmit} className="space-y-5">
        <div className="grid grid-cols-1 gap-5 min-[360px]:grid-cols-2 min-[360px]:gap-3">
          <Field id="firstName" name="firstName" label="First name" autoComplete="given-name" required value={formData.firstName} onChange={handleInputChange} />
          <Field id="lastName" name="lastName" label="Last name" autoComplete="family-name" required value={formData.lastName} onChange={handleInputChange} />
        </div>
        <Field id="email" name="email" label="Email address" type="email" autoComplete="email" required value={formData.email} onChange={handleInputChange} />
        <PasswordField id="password" name="password" label="Password" autoComplete="new-password" required value={formData.password} onChange={handleInputChange} hint="At least 8 characters" {...eyes} />
        <PasswordField id="confirmPassword" name="confirmPassword" label="Confirm password" autoComplete="new-password" required value={formData.confirmPassword} onChange={handleInputChange} {...eyes} />
        <label htmlFor="terms" className="g-muted flex cursor-pointer items-start gap-3 text-[15px] leading-6">
          <input type="checkbox" id="terms" required className="mt-0.5 h-5 w-5 shrink-0" style={{ accentColor: 'var(--g-deep)' }} />
          <span>I agree to the <Link to="/terms" className="g-link">Terms</Link> and the <Link to="/privacy" className="g-link">Privacy policy</Link></span>
        </label>
        <button type="submit" disabled={isLoading} className="g-btn w-full">{isLoading ? 'Creating your account…' : 'Create account'}</button>
        <p className="g-muted text-center">Already have an account? <Link to="/login" className="g-link">Sign in</Link></p>
      </form>
      <ServerAddressField />
    </AuthLayout>
  );
};

export default Register;
