import { useContext, useEffect, useRef, useState } from "react";
import type { MouseEvent } from "react";
import { AccountIdContext } from "@/auth/Protected";
import { useAxios } from "@/hooks/use-axios";
import { createProfileLoader, initialProfileLoad, type OwnProfile, type ProfileLoadState } from "@/lib/own-profile";

/** Panel-scoped profile data with a fresh request on entry; no client-side private cache. */
export function useOwnProfile<T extends HTMLElement = HTMLDivElement>(preview: boolean, observeSaved = false, loadOnMount = true) {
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
    if (!scope || !loadOnMount) return;
    const current = createProfileLoader(signal => fetch("/profile", { signal }),
      state => {
        setSnapshot(previous => observeSaved && previous?.account === scope && previous.state.phase === "ready" && state.phase !== "ready" ? previous : { account: scope, state });
        if (!observeSaved && state.phase === "ready") window.dispatchEvent(new CustomEvent("bliss:profile-saved", { detail: { account: scope, profile: state.profile } }));
      });
    loader.current = current;
    void current.load();
    return () => {
      current.dispose();
      if (loader.current === current) loader.current = null;
      retryButton.current = null;
    };
  }, [fetch, scope, loadOnMount, observeSaved]);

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

  useEffect(() => {
    if (!scope || !observeSaved) return;
    const onSaved = (event: Event) => {
      const detail = (event as CustomEvent<{ account: string; profile: OwnProfile }>).detail;
      if (detail?.account !== scope) return;
      // A confirmed save takes precedence over any old in-flight GET.
      loader.current?.dispose();
      setSnapshot({ account: scope, state: { phase: "ready", profile: detail.profile } });
    };
    window.addEventListener("bliss:profile-saved", onSaved);
    return () => window.removeEventListener("bliss:profile-saved", onSaved);
  }, [scope, observeSaved]);

  const acceptSaved = (profile: OwnProfile) => {
    if (scope) setSnapshot(previous => previous?.account === scope
      ? { account: scope, state: { phase: "ready", profile } } : previous);
    if (scope) window.dispatchEvent(new CustomEvent("bliss:profile-saved", { detail: { account: scope, profile } }));
  };
  return { state, signedIn: !!scope, profile: state.phase === "ready" ? state.profile : null, retry, readyFocus, acceptSaved };
}
