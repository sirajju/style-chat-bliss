import { useLocation, Link } from "react-router-dom";
import { useEffect } from "react";
import { AuthLayout } from "@/components/AuthLayout";

const NotFound = () => {
  const location = useLocation();

  useEffect(() => {
    console.error(
      "404 Error: User attempted to access non-existent route:",
      location.pathname
    );
  }, [location.pathname]);

  return (
    <AuthLayout title="This page doesn't exist" subtitle="The link may be old, or the address has a typo." mood="Wow">
      <p className="g-muted break-all rounded-[18px] px-4 py-3 text-center text-sm" style={{ background: "var(--g-chip)", color: "var(--g-onchip)" }}>{location.pathname}</p>
      <div className="mt-6 flex flex-col gap-3">
        <Link to="/chat" className="g-btn">Open your chats</Link>
        <Link to="/" className="g-btn plain">Go to the home page</Link>
      </div>
    </AuthLayout>
  );
};

export default NotFound;
