
import { useLocation, Link } from "react-router-dom";
import { useEffect } from "react";
import { Home, ArrowLeft, Search, MessageCircle, Wifi, RefreshCw } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";

const NotFound = () => {
  const location = useLocation();

  useEffect(() => {
    console.error(
      "404 Error: User attempted to access non-existent route:",
      location.pathname
    );
  }, [location.pathname]);

  const handleRefresh = () => {
    window.location.reload();
  };

  const goBack = () => {
    window.history.back();
  };

  return (
    <div className="min-h-screen bg-gradient-to-br from-background via-background to-muted/30 flex items-center justify-center p-4">
      {/* Background decorative elements */}
      <div className="absolute inset-0 overflow-hidden pointer-events-none">
        <div className="absolute top-1/4 left-1/4 w-72 h-72 bg-emerald-500/5 rounded-full blur-3xl animate-pulse"></div>
        <div className="absolute bottom-1/4 right-1/4 w-96 h-96 bg-teal-500/5 rounded-full blur-3xl animate-pulse delay-1000"></div>
      </div>

      <Card className="relative z-10 w-full max-w-2xl bg-card/80 backdrop-blur-sm border shadow-2xl animate-fade-in">
        <CardContent className="p-8 text-center">
          {/* 404 Number with animation */}
          <div className="relative mb-8">
            <h1 className="text-8xl md:text-9xl font-bold text-emerald-600 dark:text-emerald-400 animate-scale-in">
              404
            </h1>
            <div className="absolute inset-0 text-8xl md:text-9xl font-bold text-emerald-600/20 dark:text-emerald-400/20 blur-sm">
              404
            </div>
          </div>

          {/* Error message */}
          <div className="mb-8 space-y-4">
            <h2 className="text-2xl md:text-3xl font-semibold text-foreground">
              Oops! Page Not Found
            </h2>
            <p className="text-muted-foreground text-lg max-w-md mx-auto">
              The page you're looking for seems to have vanished into the digital void. 
              Don't worry, it happens to the best of us!
            </p>
            {location.pathname && (
              <div className="bg-muted/50 rounded-lg p-3 mx-auto max-w-sm">
                <p className="text-sm text-muted-foreground">
                  <span className="font-medium">Requested path:</span> 
                  <code className="bg-muted px-2 py-1 rounded text-xs ml-2">
                    {location.pathname}
                  </code>
                </p>
              </div>
            )}
          </div>

          {/* Illustration */}
          <div className="mb-8 flex justify-center">
            <div className="relative">
              <div className="w-32 h-32 bg-gradient-to-br from-emerald-500/20 to-teal-500/20 rounded-full flex items-center justify-center animate-pulse">
                <Wifi className="w-16 h-16 text-emerald-600 dark:text-emerald-400" strokeWidth={1.5} />
              </div>
              <div className="absolute -top-2 -right-2 w-8 h-8 bg-destructive rounded-full flex items-center justify-center">
                <span className="text-destructive-foreground text-sm font-bold">!</span>
              </div>
            </div>
          </div>

          {/* Action buttons */}
          <div className="space-y-4">
            <div className="flex flex-col sm:flex-row gap-3 justify-center items-center">
              <Link to="/">
                <Button 
                  size="lg" 
                  className="bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white shadow-lg hover:shadow-xl transition-all duration-300 hover:-translate-y-0.5 w-full sm:w-auto"
                >
                  <Home className="w-4 h-4 mr-2" />
                  Go Home
                </Button>
              </Link>
              
              <Button 
                variant="outline" 
                size="lg" 
                onClick={goBack}
                className="hover:bg-accent/50 w-full sm:w-auto"
              >
                <ArrowLeft className="w-4 h-4 mr-2" />
                Go Back
              </Button>
            </div>

            <div className="flex flex-col sm:flex-row gap-2 justify-center items-center">
              <Button 
                variant="ghost" 
                onClick={handleRefresh}
                className="text-muted-foreground hover:text-foreground w-full sm:w-auto"
              >
                <RefreshCw className="w-4 h-4 mr-2" />
                Refresh Page
              </Button>
              
              <Link to="/chat">
                <Button 
                  variant="ghost"
                  className="text-muted-foreground hover:text-foreground w-full sm:w-auto"
                >
                  <MessageCircle className="w-4 h-4 mr-2" />
                  Start Chatting
                </Button>
              </Link>
            </div>
          </div>

          {/* Help text */}
          <div className="mt-8 pt-6 border-t border-border">
            <p className="text-sm text-muted-foreground">
              Still can't find what you're looking for? 
              <Link 
                to="/chat" 
                className="text-emerald-600 dark:text-emerald-400 hover:underline ml-1 font-medium"
              >
                Contact our support team
              </Link>
            </p>
          </div>
        </CardContent>
      </Card>
    </div>
  );
};

export default NotFound;
