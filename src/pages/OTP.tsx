
import React, { useState, useEffect } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { AuthLayout } from '@/components/AuthLayout';
import { Button } from '@/components/ui/button';
import { InputOTP, InputOTPGroup, InputOTPSlot } from '@/components/ui/input-otp';
import { ArrowLeft, Mail, RefreshCw } from 'lucide-react';
import { toast } from '@/hooks/use-toast';
import { ThemeToggle } from '@/components/ThemeToggle';

const OTP = () => {
  const [otp, setOtp] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [isResending, setIsResending] = useState(false);
  const [timeLeft, setTimeLeft] = useState(60);
  const [canResend, setCanResend] = useState(false);
  const navigate = useNavigate();

  // Mock email - in real app, this would come from route params or context
  const email = "user@example.com";

  useEffect(() => {
    if (timeLeft > 0) {
      const timer = setTimeout(() => setTimeLeft(timeLeft - 1), 1000);
      return () => clearTimeout(timer);
    } else {
      setCanResend(true);
    }
  }, [timeLeft]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (otp.length !== 6) {
      toast({
        title: "Invalid OTP",
        description: "Please enter a 6-digit verification code",
        variant: "destructive",
      });
      return;
    }

    setIsLoading(true);
    
    // Simulate OTP verification
    setTimeout(() => {
      setIsLoading(false);
      console.log('OTP verification:', otp);
      
      // Simulate successful verification
      toast({
        title: "Email Verified!",
        description: "Your email has been successfully verified.",
      });
      
      // Redirect to login or dashboard
      navigate('/login');
    }, 1500);
  };

  const handleResend = async () => {
    setIsResending(true);
    
    // Simulate resend OTP
    setTimeout(() => {
      setIsResending(false);
      setTimeLeft(60);
      setCanResend(false);
      toast({
        title: "OTP Resent",
        description: "A new verification code has been sent to your email.",
      });
    }, 1000);
  };

  const formatTime = (seconds: number) => {
    const mins = Math.floor(seconds / 60);
    const secs = seconds % 60;
    return `${mins}:${secs.toString().padStart(2, '0')}`;
  };

  return (
    <div className="min-h-screen bg-background">
      <div className="absolute top-4 right-4 z-50">
        <ThemeToggle />
      </div>
      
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
            <p className="font-medium text-foreground">{email}</p>
          </div>

          <form onSubmit={handleSubmit} className="space-y-6">
            <div className="space-y-4">
              <div className="flex justify-center">
                <InputOTP
                  value={otp}
                  onChange={(value) => setOtp(value)}
                  maxLength={6}
                  className="gap-2"
                >
                  <InputOTPGroup>
                    <InputOTPSlot index={0} className="w-12 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={1} className="w-12 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={2} className="w-12 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={3} className="w-12 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={4} className="w-12 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
                    <InputOTPSlot index={5} className="w-12 h-12 text-lg font-semibold border-2 border-border focus:border-emerald-400 dark:focus:border-emerald-500 bg-background" />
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
              className="w-full h-12 bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 dark:from-emerald-600 dark:to-teal-600 dark:hover:from-emerald-700 dark:hover:to-teal-700 text-white font-medium rounded-xl shadow-lg transition-all duration-200 disabled:opacity-50"
            >
              {isLoading ? 'Verifying...' : 'Verify Email'}
            </Button>
          </form>

          <div className="text-center space-y-4">
            <div className="bg-muted/50 dark:bg-muted/20 rounded-lg p-4">
              <p className="text-sm text-muted-foreground">
                Didn't receive the code? Check your spam folder or try resending.
              </p>
            </div>

            <Link 
              to="/register"
              className="inline-flex items-center space-x-2 text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300 font-medium"
            >
              <ArrowLeft size={16} />
              <span>Back to registration</span>
            </Link>
          </div>
        </div>
      </AuthLayout>
    </div>
  );
};

export default OTP;
