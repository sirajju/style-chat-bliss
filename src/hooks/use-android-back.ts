import { useLayoutEffect, useRef } from "react";
import { androidBackStack, ANDROID_BACK_EVENT, handleAndroidBack } from "@/lib/android-back";
import { detectPlatform } from "@/lib/platform";

/** Keep only committed screen state in the handler, and unregister on unmount. */
export function useAndroidBack(priority: number, handle: () => boolean) {
  const ref = useRef(handle);
  useLayoutEffect(() => { ref.current = handle; });
  useLayoutEffect(() => {
    if (detectPlatform() !== "android") return;
    return androidBackStack.register(priority, () => ref.current());
  }, [priority]);
}

/** One native event receiver for the mounted application. */
export function useAndroidBackReceiver() {
  useLayoutEffect(() => {
    if (detectPlatform() !== "android") return;
    const back = (event: Event) => {
      if (handleAndroidBack()) event.preventDefault();
    };
    window.addEventListener(ANDROID_BACK_EVENT, back);
    return () => window.removeEventListener(ANDROID_BACK_EVENT, back);
  }, []);
}
