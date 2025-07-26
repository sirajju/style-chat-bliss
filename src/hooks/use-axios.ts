import { useCallback, useMemo, useState } from "react";
import axios, { AxiosRequestConfig, AxiosResponse } from "axios";
import { useNavigate } from "react-router-dom";
import { useToast } from "./use-toast";

export const useAxios = <T = any>() => {
  const [error, setError] = useState<any>(null);
  const [loading, setLoading] = useState<boolean>(false);
  const { toast } = useToast();
  const navigate = useNavigate();

  const axiosInstance = useMemo(() => {
    return axios.create({
      baseURL: import.meta.env.VITE_API_BASE_URL,
      withCredentials: true,
      headers: {
        "Content-Type": "application/json",
      },
    });
  }, []);

  axiosInstance.interceptors.response.use(
    (response) => response,
    async (error) => {
      if (error.response && error.request) {
        const url = error.config.url;
        const isUnauthorized = error.response.status === 401;
        const isMaintanance = error.response.status === 503;
        const isRefreshRoute = url?.includes("/refresh");
        let retryCount = 0;

        if (isMaintanance) {
          toast({
            title: "Maintenance Mode",
            description: "The application is currently under maintenance.",
            variant: "destructive",
          });
          return navigate("/maintenance");
        }

        if (isRefreshRoute && isUnauthorized) {
          toast({
            title: "Session expired",
            description: "Please log in again.",
            variant: "destructive",
          });
          // return window.location.reload();
        } else if (isUnauthorized && !isRefreshRoute && retryCount < 3) {
          const { status } = await axiosInstance.post(
            "/auth/refresh",
            {},
            {
              headers: {
                "Content-Type": "application/json",
              },
              withCredentials: true,
            }
          );
          if (status < 400) {
            retryCount++;
            return axiosInstance.request(error.config);
          } else {
            toast({
              title: "Session expired",
              description: "Please log in again.",
              variant: "destructive",
            });
            return window.location.reload();
          }
        }
      }
      const haveData = error?.response?.data;
      return Promise.reject({
        ...error,
        data: haveData,
      });
    }
  );

  const fetch = useCallback(
    async (url: string, config?: AxiosRequestConfig) => {
      setLoading(true);
      return new Promise<AxiosResponse<T> | any>(async (resolve, reject) => {
        try {
          const response = await axiosInstance<T>(url, config);
          resolve(response);
        } catch (err) {
          setError(err);
          resolve(err);
        } finally {
          setLoading(false);
        }
      });
    },
    [axiosInstance, setLoading]
  );

  return { error, loading, fetch };
};
