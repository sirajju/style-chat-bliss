import { accountGate, maintenanceFrom, rememberGate } from "@/lib/platform-gate";
import { useAndroidBack } from "@/hooks/use-android-back";

import React, { useState, useEffect } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { AuthLayout } from '@/components/AuthLayout';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { InputOTP, InputOTPGroup, InputOTPSlot } from '@/components/ui/input-otp';
import { Mail, RefreshCw, ArrowLeft, Eye, EyeOff, Shield } from 'lucide-react';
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
  const [showPassword, setShowPassword] = useState(false);
  const [showConfirmPassword, setShowConfirmPassword] = useState(false);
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
      <AuthLayout 
        title="Verify Your Email" 
        subtitle="Enter the 6-digit code sent to your email"
      >
        <div className="space-y-6">
          <div className="text-center space-y-2">
            <div className="w-16 h-16 bg-emerald-100 dark:bg-emerald-900/30 rounded-full flex items-center justify-center mx-auto">
              <Mail className="w-8 h-8 text-emerald-600 dark:text-emerald-400" />
            </div>
            <p className="text-sm text-muted-foreground">
              We've sent a verification code to:
            </p>
            <p className="font-medium text-foreground">{formData.email}</p>
          </div>

          <form onSubmit={handleOTPSubmit} className="space-y-6">
            {needsPassword && (
              <div className="space-y-2">
                <Label htmlFor="resume-password">Your password</Label>
                <Input id="resume-password" type="password" autoComplete="new-password" value={formData.password}
                  onChange={e => setFormData(f => ({ ...f, password: e.target.value, confirmPassword: e.target.value }))}
                  placeholder="The password you chose" />
                <p className="text-xs text-muted-foreground">You reloaded the page, so enter your password again with the code.</p>
              </div>
            )}
            <div className="space-y-4">
              <div className="flex justify-center">
                <InputOTP
                  value={otp}
                  onChange={(value) => setOtp(value)}
                  maxLength={6}
                  containerClassName="w-full max-w-[18rem]"
                >
                  <InputOTPGroup className="w-full">
                    <InputOTPSlot index={0} className="min-w-0 flex-1 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={1} className="min-w-0 flex-1 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={2} className="min-w-0 flex-1 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={3} className="min-w-0 flex-1 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={4} className="min-w-0 flex-1 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={5} className="min-w-0 flex-1 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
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
                      'Resend Code'
                    )}
                  </Button>
                )}
              </div>
            </div>

            <Button
              type="submit"
              disabled={isLoading || otp.length !== 6}
              className="w-full h-12 bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white font-medium rounded-xl shadow-lg transition-all duration-200 disabled:opacity-50"
            >
              {isLoading ? 'Creating Account...' : 'Create Account'}
            </Button>

            <div className="text-center space-y-4">
              <button
                type="button"
                onClick={handleBackToDetails}
                className="inline-flex items-center space-x-2 text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium"
              >
                <ArrowLeft size={16} />
                <span>Back to details</span>
              </button>
            </div>
          </form>
        </div>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout 
      title="Create Account" 
      subtitle="It takes a minute. Your chats stay on this server."
    >
      <form onSubmit={handleDetailsSubmit} className="space-y-4">
        <div className="grid grid-cols-1 min-[360px]:grid-cols-2 gap-4">
          <div className="space-y-2">
            <Label htmlFor="firstName" className="text-gray-700 dark:text-gray-300 font-medium">
              First Name
            </Label>
            <Input
              id="firstName"
              name="firstName"
              type="text"
              value={formData.firstName}
              onChange={handleInputChange}
              placeholder="John"
              className="h-12 bg-white/50 dark:bg-muted/50 border-gray-200 dark:border-border focus:border-emerald-400 focus:ring-emerald-400"
              required
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="lastName" className="text-gray-700 dark:text-gray-300 font-medium">
              Last Name
            </Label>
            <Input
              id="lastName"
              name="lastName"
              type="text"
              value={formData.lastName}
              onChange={handleInputChange}
              placeholder="Doe"
              className="h-12 bg-white/50 dark:bg-muted/50 border-gray-200 dark:border-border focus:border-emerald-400 focus:ring-emerald-400"
              required
            />
          </div>
        </div>

        <div className="space-y-2">
          <Label htmlFor="email" className="text-gray-700 dark:text-gray-300 font-medium">
            Email Address
          </Label>
          <Input
            id="email"
            name="email"
            type="email"
            value={formData.email}
            onChange={handleInputChange}
            placeholder="john.doe@example.com"
            className="h-12 bg-white/50 dark:bg-muted/50 border-gray-200 dark:border-border focus:border-emerald-400 focus:ring-emerald-400"
            required
          />
        </div>

        <div className="space-y-2">
          <Label htmlFor="password" className="text-gray-700 dark:text-gray-300 font-medium">
            Password
          </Label>
          <div className="relative">
            <Input
              id="password"
              name="password"
              type={showPassword ? "text" : "password"}
              value={formData.password}
              onChange={handleInputChange}
              placeholder="Create a strong password"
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

        <div className="space-y-2">
          <Label htmlFor="confirmPassword" className="text-gray-700 dark:text-gray-300 font-medium">
            Confirm Password
          </Label>
          <div className="relative">
            <Input
              id="confirmPassword"
              name="confirmPassword"
              type={showConfirmPassword ? "text" : "password"}
              value={formData.confirmPassword}
              onChange={handleInputChange}
              placeholder="Confirm your password"
              className="h-12 bg-white/50 dark:bg-muted/50 border-gray-200 dark:border-border focus:border-emerald-400 focus:ring-emerald-400 pr-10"
              required
            />
            <button
              type="button"
              onClick={() => setShowConfirmPassword(!showConfirmPassword)}
              className="absolute inset-y-0 right-0 pr-3 flex items-center text-gray-400 hover:text-gray-600 dark:text-gray-500 dark:hover:text-gray-300"
            >
              {showConfirmPassword ? (
                <EyeOff className="h-4 w-4" />
              ) : (
                <Eye className="h-4 w-4" />
              )}
            </button>
          </div>
        </div>

        <div className="flex items-start space-x-2 pt-2">
          <input 
            type="checkbox" 
            id="terms"
            className="mt-1 rounded border-gray-300 text-emerald-600 focus:ring-emerald-500" 
            required
          />
          <label htmlFor="terms" className="text-sm text-gray-600 dark:text-gray-400">
            I agree to the{' '}
            <Link to="/terms" className="text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium">
              Terms of Service
            </Link>
            {' '}and{' '}
            <Link to="/privacy" className="text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium">
              Privacy Policy
            </Link>
          </label>
        </div>

        <Button
          type="submit"
          disabled={isLoading}
          className="w-full h-12 bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white font-medium rounded-xl shadow-lg transition-all duration-200"
        >
          {isLoading ? 'Creating Account...' : 'Create Account'}
        </Button>

        <div className="text-center pt-4">
          <span className="text-gray-600 dark:text-gray-400">Already have an account? </span>
          <Link 
            to="/login" 
            className="text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium"
          >
            Sign in
          </Link>
        </div>
      </form>
      <ServerAddressField />
    </AuthLayout>
  );
};

export default Register;
