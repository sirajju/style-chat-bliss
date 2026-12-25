import { clearNativeShares } from "@/lib/android-media-picker";
import GlobalLoader from "@/components/GlobalLoader";
import { useAxios } from "@/hooks/use-axios";
import { API } from "@/lib/api";
import { Button } from "@/components/ui/button";
import { clearAccountDrafts } from "@/lib/chat-drafts";
import { clearAllStickerUsage } from "@/lib/sticker-usage";
import { createContext, useEffect, useState } from "react";
import { Link, Navigate, useLocation } from "react-router-dom";
import type { ReactNode } from "react";
import { detectPlatform } from "@/lib/platform";
import { clearNativePush, reconcileNativePush } from "@/lib/android-push";
import { accountGate, maintenanceFrom, rememberGate } from "@/lib/platform-gate";

export const AccountIdContext = createContext<string | null>(null);

type SessionState = "checking" | "authenticated" | "anonymous" | "unavailable" | "banned" | "maintenance";

export default function Protected({children,isPublic}:{children:ReactNode;isPublic?:boolean}) {
  const {fetch} = useAxios();
  const location = useLocation();
  const [result,setResult] = useState<{path:string;state:SessionState;accountId?:string}>({path:"",state:"checking"});
  const [retry,setRetry] = useState(0);
  const state = result.path === location.pathname ? result.state : "checking";
  useEffect(()=>{
    let active=true;
    let sequence=0;
    const path=location.pathname;
    const check=async()=>{
      const version=++sequence;
      const response=await fetch(API.GET_SESSION);
      if(!active || version!==sequence)return;
      // 403 with an account code: waiting for approval or banned. 503 MAINTENANCE: the owner paused the server.
      const gate=accountGate(response.status,response.data);
      if(gate)rememberGate(gate);
      const next:SessionState=response.status===200?"authenticated":response.status===401?"anonymous":gate?"banned":maintenanceFrom(response.status,response.data)?"maintenance":"unavailable";
      if (next === "anonymous" || next === "banned") { clearAccountDrafts(); clearAllStickerUsage(); void clearNativePush(); void clearNativeShares(); }
      const accountId = next === "authenticated" ? response.data?.id : undefined;
      if (next === "authenticated" && !accountId) {
        setResult({ path, state: "unavailable" });
        return;
      }
      setResult({ path, state: next, accountId });
      if (next === "authenticated" && accountId) void reconcileNativePush(String(accountId), fetch);
    };
    const expired=()=>{clearAccountDrafts(); clearAllStickerUsage();void clearNativePush(); void clearNativeShares();sequence++;setResult({path,state:"anonymous"});};
    const visible=()=>{if(!document.hidden && !isPublic)void check();};
    window.addEventListener("bliss:session-expired",expired);
    document.addEventListener("visibilitychange",visible);
    window.addEventListener("online", check);
    window.addEventListener("bliss:android-resume", check);
    void check();
    return()=>{window.removeEventListener("bliss:android-resume",check);window.removeEventListener("online",check);active=false;window.removeEventListener("bliss:session-expired",expired);document.removeEventListener("visibilitychange",visible);};
  },[location.pathname,fetch,retry,isPublic]);
  if(state==="checking")return <GlobalLoader/>;
  if(state==="banned" && location.pathname!=="/banned")return <Navigate to="/banned" replace/>;
  if(state==="maintenance")return <Navigate to="/maintenance" replace/>;
  if(state==="unavailable" && !isPublic)return <div className="min-h-[100dvh] grid place-items-center bg-background p-6"><div role="alert" className="max-w-sm space-y-4 text-center"><h1 className="text-xl font-semibold">{navigator.onLine?"Unable to connect":"Bliss is offline"}</h1><p className="text-muted-foreground">Reconnect to unlock your chats. Bliss will retry automatically when you come online.</p><Button className="bg-emerald-600 hover:bg-emerald-700 text-white" onClick={()=>{setResult({path:location.pathname,state:"checking"});setRetry(n=>n+1);}}>Retry</Button>{detectPlatform() === "android" && <Link to="/login" replace className="block text-sm font-medium text-primary underline underline-offset-4">Sign in or change server</Link>}</div></div>;
  if(state==="anonymous" && !isPublic)return <Navigate to="/login" replace/>;
  if(state==="authenticated" && isPublic)return <Navigate to="/chat" replace/>;
  return (
    <AccountIdContext.Provider key={result.accountId} value={result.accountId ?? null}>
      {children}
    </AccountIdContext.Provider>
  );
}
