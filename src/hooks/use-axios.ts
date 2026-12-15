import { useCallback, useMemo, useState } from "react";
import axios, { AxiosRequestConfig } from "axios";
export const useAxios = <T = any>() => {
  const [error, setError] = useState<any>(null);
  const [loading, setLoading] = useState(false);
  const client = useMemo(() => axios.create({baseURL: import.meta.env.VITE_API_BASE_URL || "/api", withCredentials: true, timeout: 15000}), []);
  const fetch = useCallback(async (url: string, config?: AxiosRequestConfig) => {
    setLoading(true); setError(null);
    try { return await client<T>(url, config); }
    catch (err) { setError(err); if (axios.isAxiosError(err)) {
      const status = err.response?.status || 0;
      const data = err.response?.data || {code: "NETWORK_ERROR"};
      if (status === 401 && data.code === "UNAUTHORIZED" && url !== "/auth/get-session") window.dispatchEvent(new Event("bliss:session-expired"));
      return {status, data};
    } return {status: 0, data: {code: "NETWORK_ERROR"}}; }
    finally { setLoading(false); }
  }, [client]);
  return {error, loading, fetch};
};
