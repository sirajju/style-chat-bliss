import { lazy, Suspense } from "react";
import { Toaster } from "@/components/ui/toaster";
import { PermissionHint } from "@/components/PermissionHint";
import { Toaster as Sonner } from "@/components/ui/sonner";
import { TooltipProvider } from "@/components/ui/tooltip";
import { BrowserRouter, Routes, Route, Navigate, useLocation, useNavigate } from "react-router-dom";
import { LoaderProvider } from "@/contexts/LoaderContext";
import { ThemeProvider } from "@/contexts/ThemeContext";
import LoadingBar from "@/components/LoadingBar";
import GlobalMaintenanceTimer from "@/components/GlobalMaintenanceTimer";
import { useLoader } from "@/contexts/LoaderContext";
import Index from "./pages/Index";
import Landing from "./pages/Landing";
import Login from "./pages/Login";
import Register from "./pages/Register";
import ForgotPassword from "./pages/ForgotPassword";
import Terms from "./pages/Terms";
import Privacy from "./pages/Privacy";
import NotFound from "./pages/NotFound";
import Settings from "./pages/Settings";
import VideoCall from "./pages/VideoCall";
import Maintenance from "./pages/Maintenance";
import Banned from "./pages/Banned";
import Protected from "./auth/Protected";
import { skipsLanding } from "@/lib/platform";
import { useAndroidBack, useAndroidBackReceiver } from "@/hooks/use-android-back";
import { androidBackRoute } from "@/lib/android-back";

const N0Benchmark = import.meta.env.VITE_N0_BENCHMARK === "1"
  ? lazy(() => import("virtual:n0-benchmark"))
  : null;

const AppContent = () => {
  const { isLoading } = useLoader();
  const location = useLocation();
  const appEntry = skipsLanding();
  const navigate = useNavigate();
  useAndroidBackReceiver();
  useAndroidBack(-100, () => {
    const next = androidBackRoute(location.pathname, Number(window.history.state?.idx ?? 0) > 0);
    if (!next) return false;
    if (next === "history") navigate(-1);
    else navigate(next, { replace: true });
    return true;
  });

  const handleMaintenanceStart = () => {
    console.log("Maintenance timer ended, redirecting to maintenance page");
    window.location.href = "/maintenance";
  };

  // Show maintenance timer on all pages except maintenance and banned pages
  const showMaintenanceTimer = import.meta.env.VITE_MAINTENANCE_TIMER === "1" && !["/maintenance", "/banned"].includes(
    location.pathname
  );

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
        {N0Benchmark && (
          <>
            <Route path="/" element={<Suspense fallback={null}><N0Benchmark /></Suspense>} />
            <Route path="/n0-benchmark" element={<Suspense fallback={null}><N0Benchmark /></Suspense>} />
          </>
        )}
        {!N0Benchmark && <Route path="/" element={appEntry ? <Navigate to="/login" replace /> : <Landing />} />}
        {import.meta.env.DEV && <Route path="/preview" element={<Index />} />}
        <Route
          path="/chat"
          element={
            <Protected>
              <Index />
            </Protected>
          }
        />
        <Route
          path="/login"
          element={
            <Protected isPublic>
              <Login />
            </Protected>
          }
        />
        <Route
          path="/register"
          element={
            <Protected isPublic>
              <Register />
            </Protected>
          }
        />
        <Route path="/terms" element={<Terms />} />
        <Route path="/privacy" element={<Privacy />} />
        <Route path="/new-chat" element={<Protected><Index key="new-chat" /></Protected>} />
        <Route path="/settings" element={<Protected><Index key="settings" /></Protected>} />
        <Route path="/profile" element={<Protected><Index key="profile" /></Protected>} />
        <Route path="/call" element={<Protected><VideoCall /></Protected>} />
        <Route path="/forgot-password" element={<Protected isPublic><ForgotPassword /></Protected>} />
        <Route path="/maintenance" element={<Maintenance />} />
        <Route
          path="/banned"
          element={
            <Protected isPublic>
              <Banned />
            </Protected>
          }
        />
        <Route path="*" element={<NotFound />} />
      </Routes>
    </>
  );
};

const App = () => (
  <ThemeProvider defaultTheme="system" storageKey="vite-ui-theme">
    <LoaderProvider>
      <TooltipProvider>
        <Toaster />
        <PermissionHint />
        <Sonner />
        <BrowserRouter>
          <AppContent />
        </BrowserRouter>
      </TooltipProvider>
    </LoaderProvider>
  </ThemeProvider>
);

export default App;
