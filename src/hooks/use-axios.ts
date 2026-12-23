import { useCallback, useMemo, useState } from "react";
import axios, { AxiosRequestConfig } from "axios";
import { API_BASE, apiServerMissing } from "@/lib/api-base";
import { apiDiagnostic } from "@/lib/api-errors";
import { detectPlatform } from "@/lib/platform";

// Dev server, and the Android app (whose console reaches logcat and
// chrome://inspect only in debuggable builds). Never on the production web.
const diagnostics = import.meta.env.DEV || detectPlatform() === "android";
if (diagnostics) console.info(`[bliss-api] server=${API_BASE}`);

export const useAxios = <T = any>() => {
  const [error, setError] = useState<any>(null);
  const [loading, setLoading] = useState(false);
  const client = useMemo(() => axios.create({baseURL: API_BASE, withCredentials: true, timeout: 15000}), []);
  const fetch = useCallback(async (url: string, config?: AxiosRequestConfig) => {
    if (apiServerMissing()) {
      if (diagnostics) console.warn(apiDiagnostic(config?.method || "GET", url, {status: 0, code: "SERVER_NOT_CONFIGURED"}, API_BASE));
      return {status: 0, data: {code: "SERVER_NOT_CONFIGURED"}};
    }
    setLoading(true); setError(null);
    try { return await client<T>(url, config); }
    catch (err) { setError(err); if (axios.isAxiosError(err)) {
      const status = err.response?.status || 0;
      const data = err.response?.data || {code: "NETWORK_ERROR", detail: err.code};
      if (diagnostics && err.code !== "ERR_CANCELED") console.warn(apiDiagnostic(config?.method || "GET", url, {status, code: typeof data?.code === "string" ? data.code : undefined, detail: status ? undefined : err.code}, API_BASE));
      if (status === 401 && data.code === "UNAUTHORIZED" && url !== "/auth/get-session") window.dispatchEvent(new Event("bliss:session-expired"));
      return {status, data};
    } return {status: 0, data: {code: "NETWORK_ERROR"}}; }
    finally { setLoading(false); }
  }, [client]);
  return {error, loading, fetch};
};
