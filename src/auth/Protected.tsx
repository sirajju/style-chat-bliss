import GlobalLoader from "@/components/GlobalLoader";
import { useAxios } from "@/hooks/use-axios";
import { API } from "@/lib/api";
import NotFound from "@/pages/NotFound";
import React, { useEffect, useState } from "react";
import { Navigate, useLocation, useNavigate } from "react-router-dom";

function Protected({
  children,
  isPublic,
}: {
  children: React.ReactNode;
  isPublic?: boolean;
}) {
  const [isLoading, setIsLoading] = React.useState(true);
  const { fetch } = useAxios();
  const [isAuth, setAuth] = useState(false);
  const navigate = useNavigate();
  const location = useLocation();

  
  useEffect(() => {
    fetch(API.GET_SESSION).then((response) => {
      setIsLoading(false);
      if (response.status === 200) return setAuth(true);
      if (response.status == 403) return navigate("/banned");
    });
  }, [location.pathname, fetch]);

  if (isLoading) return <GlobalLoader />;

  if (!isAuth && !isPublic) return <Navigate to="/login" replace />;

  if (isPublic && isAuth) {
    return <Navigate to="/chat" replace />;
  }

  return children;
}

export default Protected;
