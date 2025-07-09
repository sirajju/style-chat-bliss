
import { Toaster } from "@/components/ui/toaster";
import { Toaster as Sonner } from "@/components/ui/sonner";
import { TooltipProvider } from "@/components/ui/tooltip";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Routes, Route, useLocation } from "react-router-dom";
import { LoaderProvider } from "@/contexts/LoaderContext";
import { ThemeProvider } from "@/contexts/ThemeContext";
import GlobalLoader from "@/components/GlobalLoader";
import LoadingBar from "@/components/LoadingBar";
import GlobalMaintenanceTimer from "@/components/GlobalMaintenanceTimer";
import { useLoader } from "@/contexts/LoaderContext";
import Index from "./pages/Index";
import Landing from "./pages/Landing";
import Login from "./pages/Login";
import Register from "./pages/Register";
import ForgotPassword from "./pages/ForgotPassword";
import OTP from "./pages/OTP";
import Terms from "./pages/Terms";
import Privacy from "./pages/Privacy";
import NotFound from "./pages/NotFound";
import NewChat from "./pages/NewChat";
import Settings from "./pages/Settings";
import Profile from "./pages/Profile";
import VideoCall from "./pages/VideoCall";
import Maintenance from "./pages/Maintenance";
import Banned from "./pages/Banned";

const queryClient = new QueryClient();

const AppContent = () => {
  const { isLoading } = useLoader();
  const location = useLocation();
  
  const handleMaintenanceStart = () => {
    console.log('Maintenance timer ended, redirecting to maintenance page');
    window.location.href = '/maintenance';
  };

  // Show maintenance timer on all pages except maintenance and banned pages
  const showMaintenanceTimer = !['/maintenance', '/banned'].includes(location.pathname);
  
  return (
    <>
      <LoadingBar isLoading={isLoading} progress={isLoading ? 75 : 0} />
      {showMaintenanceTimer && (
        <GlobalMaintenanceTimer 
          initialMinutes={30}
          onTimerEnd={handleMaintenanceStart}
        />
      )}
      <Routes>
        <Route path="/" element={<Landing />} />
        <Route path="/chat" element={<Index />} />
        <Route path="/login" element={<Login />} />
        <Route path="/register" element={<Register />} />
        <Route path="/forgot-password" element={<ForgotPassword />} />
        <Route path="/otp" element={<OTP />} />
        <Route path="/terms" element={<Terms />} />
        <Route path="/privacy" element={<Privacy />} />
        <Route path="/new-chat" element={<NewChat />} />
        <Route path="/settings" element={<Settings />} />
        <Route path="/profile" element={<Profile />} />
        <Route path="/call" element={<VideoCall />} />
        <Route path="/maintenance" element={<Maintenance />} />
        <Route path="/banned" element={<Banned />} />
        {/* ADD ALL CUSTOM ROUTES ABOVE THE CATCH-ALL "*" ROUTE */}
        <Route path="*" element={<NotFound />} />
      </Routes>
    </>
  );
};

const App = () => (
  <QueryClientProvider client={queryClient}>
    <ThemeProvider defaultTheme="system" storageKey="vite-ui-theme">
      <LoaderProvider>
        <TooltipProvider>
          <Toaster />
          <Sonner />
          <GlobalLoader />
          <BrowserRouter>
            <AppContent />
          </BrowserRouter>
        </TooltipProvider>
      </LoaderProvider>
    </ThemeProvider>
  </QueryClientProvider>
);

export default App;
