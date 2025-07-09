
import React, { useState, useEffect } from 'react';
import { Link } from 'react-router-dom';
import { AuthLayout } from '@/components/AuthLayout';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { InputOTP, InputOTPGroup, InputOTPSlot } from '@/components/ui/input-otp';
import { Mail, RefreshCw, ArrowLeft } from 'lucide-react';
import { toast } from '@/hooks/use-toast';

const Register = () => {
  const [formData, setFormData] = useState({
    firstName: '',
    lastName: '',
    email: ''
  });
  const [otp, setOtp] = useState('');
  const [step, setStep] = useState<'details' | 'otp'>('details');
  const [isLoading, setIsLoading] = useState(false);
  const [isResending, setIsResending] = useState(false);
  const [timeLeft, setTimeLeft] = useState(60);
  const [canResend, setCanResend] = useState(false);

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
    setIsLoading(true);
    
    // Simulate sending OTP
    setTimeout(() => {
      setIsLoading(false);
      setStep('otp');
      setTimeLeft(60);
      setCanResend(false);
      console.log('Registration OTP sent to:', formData.email);
      toast({
        title: "Verification Code Sent",
        description: `A 6-digit code has been sent to ${formData.email}`,
      });
    }, 2000);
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

    setIsLoading(true);
    
    // Simulate account creation
    setTimeout(() => {
      setIsLoading(false);
      console.log('Account created successfully:', formData);
      toast({
        title: "Account Created!",
        description: "Welcome! Your account has been successfully created.",
      });
      // Here you would typically redirect to the dashboard
    }, 2000);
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
    return `${mins}:${secs.toString().padStart(2, '0')}`;
  };

  const handleBackToDetails = () => {
    setStep('details');
    setOtp('');
    setTimeLeft(60);
    setCanResend(false);
  };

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
      subtitle="Join millions of users in secure messaging"
    >
      <form onSubmit={handleDetailsSubmit} className="space-y-4">
        <div className="grid grid-cols-2 gap-4">
          <div className="space-y-2">
            <Label htmlFor="firstName" className="text-gray-700 font-medium">
              First Name
            </Label>
            <Input
              id="firstName"
              name="firstName"
              type="text"
              value={formData.firstName}
              onChange={handleInputChange}
              placeholder="John"
              className="h-12 bg-white/50 border-gray-200 focus:border-emerald-400 focus:ring-emerald-400"
              required
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="lastName" className="text-gray-700 font-medium">
              Last Name
            </Label>
            <Input
              id="lastName"
              name="lastName"
              type="text"
              value={formData.lastName}
              onChange={handleInputChange}
              placeholder="Doe"
              className="h-12 bg-white/50 border-gray-200 focus:border-emerald-400 focus:ring-emerald-400"
              required
            />
          </div>
        </div>

        <div className="space-y-2">
          <Label htmlFor="email" className="text-gray-700 font-medium">
            Email Address
          </Label>
          <Input
            id="email"
            name="email"
            type="email"
            value={formData.email}
            onChange={handleInputChange}
            placeholder="john.doe@example.com"
            className="h-12 bg-white/50 border-gray-200 focus:border-emerald-400 focus:ring-emerald-400"
            required
          />
        </div>

        <div className="flex items-start space-x-2 pt-2">
          <input 
            type="checkbox" 
            id="terms"
            className="mt-1 rounded border-gray-300 text-emerald-600 focus:ring-emerald-500" 
            required
          />
          <label htmlFor="terms" className="text-sm text-gray-600">
            I agree to the{' '}
            <Link to="/terms" className="text-emerald-600 hover:text-emerald-700 font-medium">
              Terms of Service
            </Link>
            {' '}and{' '}
            <Link to="/privacy" className="text-emerald-600 hover:text-emerald-700 font-medium">
              Privacy Policy
            </Link>
          </label>
        </div>

        <Button
          type="submit"
          disabled={isLoading}
          className="w-full h-12 bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white font-medium rounded-xl shadow-lg transition-all duration-200"
        >
          {isLoading ? 'Sending Code...' : 'Continue'}
        </Button>

        <div className="text-center pt-4">
          <span className="text-gray-600">Already have an account? </span>
          <Link 
            to="/login" 
            className="text-emerald-600 hover:text-emerald-700 font-medium"
          >
            Sign in
          </Link>
        </div>
      </form>
    </AuthLayout>
  );
};

export default Register;
