
import React from 'react';
import { Link } from 'react-router-dom';
import { MessageCircle, Send, Smile, Shield, Zap, Heart } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { useLoader } from '@/contexts/LoaderContext';

const HeroSection = () => {
  const { setLoading, setLoadingText } = useLoader();

  const handleGlobalLoaderDemo = () => {
    setLoadingText('Processing your request...');
    setLoading(true);
    
    setTimeout(() => {
      setLoading(false);
    }, 3000);
  };

  return (
    <div className="relative overflow-hidden pt-16">
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-12 sm:py-16 lg:py-20">
        <div className="text-center relative">
          {/* Floating Chat Bubbles - Responsive positioning */}
          <div className="absolute inset-0 pointer-events-none hidden lg:block">
            <div className="absolute top-10 left-10 animate-bounce">
              <div className="bg-white/80 dark:bg-card backdrop-blur-sm rounded-2xl p-3 shadow-lg">
                <div className="flex items-center space-x-2">
                  <MessageCircle className="w-4 h-4 text-emerald-500" />
                  <span className="text-sm text-gray-600 dark:text-muted-foreground">Hey there! 👋</span>
                </div>
              </div>
            </div>
            
            <div className="absolute top-32 right-16 animate-bounce delay-500">
              <div className="bg-gradient-to-r from-emerald-500 to-teal-500 rounded-2xl p-3 shadow-lg">
                <div className="flex items-center space-x-2">
                  <Send className="w-4 h-4 text-white" />
                  <span className="text-sm text-white">Let's chat!</span>
                </div>
              </div>
            </div>

            <div className="absolute bottom-20 left-20 animate-bounce delay-1000">
              <div className="bg-white/80 dark:bg-card backdrop-blur-sm rounded-2xl p-3 shadow-lg">
                <div className="flex items-center space-x-2">
                  <Smile className="w-4 h-4 text-teal-500" />
                  <span className="text-sm text-gray-600 dark:text-muted-foreground">😊 ❤️ 🚀</span>
                </div>
              </div>
            </div>
          </div>

          <div className="relative z-10">
            <div className="inline-block mb-4">
              <span className="bg-gradient-to-r from-emerald-100 to-teal-100 text-emerald-700 px-3 py-1.5 sm:px-4 sm:py-2 rounded-full text-xs sm:text-sm font-medium">
                ✨ The Future of Communication
              </span>
            </div>
            
            <h1 className="text-3xl sm:text-4xl md:text-5xl lg:text-6xl font-bold text-gray-900 dark:text-foreground mb-4 sm:mb-6 leading-tight">
              Connect with
              <span className="bg-gradient-to-r from-emerald-600 to-teal-600 bg-clip-text text-transparent block sm:inline">
                {" "}Everyone
              </span>
              <br />
              <span className="text-2xl sm:text-3xl md:text-4xl text-gray-600 dark:text-muted-foreground font-normal">
                Everywhere
              </span>
            </h1>
            
            <p className="text-base sm:text-lg lg:text-xl text-gray-600 dark:text-muted-foreground mb-6 sm:mb-8 max-w-3xl mx-auto leading-relaxed px-4 sm:px-0">
              The modern way to stay connected. Send messages, make calls, and share moments 
              with the people who matter most to you. Experience seamless communication like never before.
            </p>
            
            <div className="flex flex-col sm:flex-row gap-3 sm:gap-4 justify-center mb-6 sm:mb-8 px-4 sm:px-0">
              <Link to="/register" className="w-full sm:w-auto">
                <Button size="lg" className="w-full sm:w-auto bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white px-6 sm:px-8 py-3 sm:py-4 text-base sm:text-lg shadow-xl hover:shadow-2xl transition-all duration-300 hover:-translate-y-1">
                  Get Started Free
                  <MessageCircle className="ml-2 w-4 h-4 sm:w-5 sm:h-5" />
                </Button>
              </Link>
              <Link to="/login" className="w-full sm:w-auto">
                <Button variant="outline" size="lg" className="w-full sm:w-auto border-2 border-emerald-200 text-emerald-700 hover:bg-emerald-50 hover:border-emerald-300 px-6 sm:px-8 py-3 sm:py-4 text-base sm:text-lg shadow-lg hover:shadow-xl transition-all duration-300">
                  Sign In
                  <span className="ml-2">→</span>
                </Button>
              </Link>
            </div>

            {/* Demo buttons for loaders */}
            <div className="flex flex-col sm:flex-row gap-3 justify-center mb-6 px-4 sm:px-0">
              <Button 
                variant="outline" 
                onClick={handleGlobalLoaderDemo}
                className="text-sm"
              >
                Demo Global Loader
              </Button>
              <Link to="/maintenance">
                <Button variant="outline" className="text-sm">
                  View Maintenance Page
                </Button>
              </Link>
              <Link to="/banned">
                <Button variant="outline" className="text-sm">
                  View Banned Page
                </Button>
              </Link>
            </div>

            {/* Trust Indicators - Responsive layout */}
            <div className="flex flex-col sm:flex-row flex-wrap justify-center items-center gap-4 sm:gap-6 text-xs sm:text-sm text-gray-500 dark:text-muted-foreground px-4 sm:px-0">
              <div className="flex items-center space-x-1">
                <Shield className="w-3 h-3 sm:w-4 sm:h-4" />
                <span>End-to-End Encrypted</span>
              </div>
              <div className="flex items-center space-x-1">
                <Zap className="w-3 h-3 sm:w-4 sm:h-4" />
                <span>Lightning Fast</span>
              </div>
              <div className="flex items-center space-x-1">
                <Heart className="w-3 h-3 sm:w-4 sm:h-4" />
                <span>10M+ Happy Users</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};

export default HeroSection;
