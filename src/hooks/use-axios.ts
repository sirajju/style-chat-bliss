import { useCallback, useMemo, useState } from "react";
import axios, { AxiosRequestConfig } from "axios";
export const useAxios = <T = any>() => {
  const [error, setError] = useState<any>(null);
  const [loading, setLoading] = useState(false);
  const client = useMemo(() => axios.create({baseURL: import.meta.env.VITE_API_BASE_URL || "/api", withCredentials: true, timeout: 15000}), []);
  const fetch = useCallback(async (url: string, config?: AxiosRequestConfig) => {
    setLoading(true); setError(null);
    try { return await client<T>(url, config); }
    catch (err) { setError(err); if (axios.isAxiosError(err)) return {status: err.response?.status || 0, data: err.response?.data || {code: "NETWORK_ERROR"}}; return {status: 0, data: {code: "NETWORK_ERROR"}}; }
    finally { setLoading(false); }
  }, [client]);
  return {error, loading, fetch};
};
