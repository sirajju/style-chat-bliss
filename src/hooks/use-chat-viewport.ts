import { useEffect, useState } from "react";
import { chatKeyboardViewport } from "@/lib/chat-viewport";
import { detectPlatform } from "@/lib/platform";

type Viewport = { height: number; top: number; keyboardOpen: boolean };

/** Native resize and visual viewport fallback for overlay/resizing mobile IMEs. */
export function useChatViewport() {
  const [viewport, setViewport] = useState<Viewport | null>(null);
  useEffect(() => {
    const visual = window.visualViewport;
    const native = detectPlatform() === "android";
    const touch = window.matchMedia("(any-pointer: coarse)");
    const isTouch = () => native || touch.matches || navigator.maxTouchPoints > 0;
    const root = document.documentElement;
    const layout = () => Math.min(root.clientHeight || window.innerHeight, window.innerHeight || root.clientHeight);
    let baseline = layout();
    let previousOpen = false;
    let frame = 0;
    let previousWidth = window.innerWidth;
    const measure = () => {
      frame = 0;
      const layoutHeight = layout();
      const visualHeight = Math.min(visual?.height ?? layoutHeight, layoutHeight);
      const focused = document.activeElement;
      const editable = focused instanceof HTMLElement &&
        (focused.isContentEditable || focused.matches("textarea:not(:disabled), input:not([type]):not(:disabled), input:is([type=text],[type=search],[type=email],[type=tel],[type=password],[type=url],[type=number]):not(:disabled)"));
      const scale = visual?.scale ?? 1;
      if (Math.abs(previousWidth - window.innerWidth) > 80) { baseline = layoutHeight; previousOpen = false; }
      previousWidth = window.innerWidth;
      const unzoomed = Math.abs(scale - 1) < .02;
      // Retain the pre-IME height while focus moves to emoji/search controls.
      if (unzoomed && !previousOpen && !editable) baseline = layoutHeight;
      if (unzoomed && editable) baseline = Math.max(baseline, layoutHeight);
      const keyboard = chatKeyboardViewport({layoutHeight, visualHeight, offsetTop: visual?.offsetTop ?? 0,
        scale, baselineHeight: baseline, touch: isTouch(), editable, previouslyOpen: previousOpen});
      previousOpen = !!keyboard;
      const next = keyboard ? {...keyboard, keyboardOpen: true} :
        native && unzoomed ? {height: Math.round(visualHeight), top: 0, keyboardOpen: false} : null;
      // The portal-based toast also needs the overlay keyboard's occupied area.
      const bottom = keyboard ? Math.max(0, root.clientHeight - keyboard.height - keyboard.top) : 0;
      root.style.setProperty("--bliss-keyboard-bottom", bottom + "px");
      setViewport(old => old?.height === next?.height && old?.top === next?.top && old?.keyboardOpen === next?.keyboardOpen ? old : next);
    };
    const schedule = () => { if (!frame) frame = requestAnimationFrame(measure); };
    window.addEventListener("resize", schedule);
    visual?.addEventListener("resize", schedule);
    visual?.addEventListener("scroll", schedule);
    document.addEventListener("focusin", schedule);
    document.addEventListener("focusout", schedule);
    window.addEventListener("bliss:android-resume", schedule);
    schedule();
    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener("resize", schedule);
      visual?.removeEventListener("resize", schedule);
      visual?.removeEventListener("scroll", schedule);
      document.removeEventListener("focusin", schedule);
      document.removeEventListener("focusout", schedule);
      window.removeEventListener("bliss:android-resume", schedule);
      root.style.removeProperty("--bliss-keyboard-bottom");
    };
  }, []);
  return viewport;
}
