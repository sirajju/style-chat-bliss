import { useContext, useEffect, useRef, useState } from "react";
import type { MouseEvent } from "react";
import { AccountIdContext } from "@/auth/Protected";
import { useAxios } from "@/hooks/use-axios";
import { createProfileLoader, initialProfileLoad, type OwnProfile, type ProfileLoadState } from "@/lib/own-profile";

/** Panel-scoped profile data with a fresh request on entry; no client-side private cache. */
export function useOwnProfile<T extends HTMLElement = HTMLDivElement>(preview: boolean) {
  const accountId = useContext(AccountIdContext);
  const { fetch } = useAxios<unknown>();
  const scope = preview ? null : accountId;
  const [snapshot, setSnapshot] = useState<{ account: string; state: ProfileLoadState } | null>(null);
  const loader = useRef<ReturnType<typeof createProfileLoader> | null>(null);
  const retryButton = useRef<HTMLButtonElement | null>(null);
  const readyFocus = useRef<T>(null);
  // Gate at render time, not just in an effect: a previous account cannot flash.
  const state = scope && snapshot?.account === scope ? snapshot.state : initialProfileLoad;

  useEffect(() => {
    if (!scope) return;
    const current = createProfileLoader(signal => fetch("/profile", { signal }),
      state => setSnapshot({ account: scope, state }));
    loader.current = current;
    void current.load();
    return () => {
      current.dispose();
      if (loader.current === current) loader.current = null;
      retryButton.current = null;
    };
  }, [fetch, scope]);

  const retry = (event: MouseEvent<HTMLButtonElement>) => {
    if (state.phase !== "error") return;
    if (document.activeElement === event.currentTarget) retryButton.current = event.currentTarget;
    void loader.current?.retry();
  };

  useEffect(() => {
    // A focused retry survives retrying and repeated errors. On success move
    // focus into the newly loaded content only if it hasn't moved elsewhere.
    if (state.phase === "ready" && retryButton.current) {
      if (document.activeElement === retryButton.current || document.activeElement === document.body)
        readyFocus.current?.focus({ preventScroll: true });
      retryButton.current = null;
    }
  }, [state.phase]);

  const acceptSaved = (profile: OwnProfile) => {
    if (scope) setSnapshot(previous => previous?.account === scope
      ? { account: scope, state: { phase: "ready", profile } } : previous);
  };
  return { state, signedIn: !!scope, profile: state.phase === "ready" ? state.profile : null, retry, readyFocus, acceptSaved };
}
