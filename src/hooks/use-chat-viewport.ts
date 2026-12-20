import { useEffect, useState } from "react";
import { chatKeyboardViewport } from "@/lib/chat-viewport";

/** Handles layout-resizing Android keyboards and overlay keyboards (including iOS). */
export function useChatViewport() {
  const [keyboard, setKeyboard] = useState<ReturnType<typeof chatKeyboardViewport>>(null);
  useEffect(() => {
    const visual = window.visualViewport;
    const touch = window.matchMedia("(any-pointer: coarse)");
    let baseline = document.documentElement.clientHeight;
    let frame = 0;
    let previousWidth = window.innerWidth;
    const measure = () => {
      frame = 0;
      const layoutHeight = document.documentElement.clientHeight;
      const visualHeight = visual?.height ?? layoutHeight;
      const focused = document.activeElement;
      const editable = focused instanceof HTMLElement &&
        (focused.isContentEditable || focused.matches("textarea:not(:disabled), input:not([type]):not(:disabled), input:is([type=text],[type=search],[type=email],[type=tel],[type=password],[type=url],[type=number]):not(:disabled)"));
      const scale = visual?.scale ?? 1;
      // Reset in a new orientation rather than confusing rotation with a keyboard.
      if (Math.abs(previousWidth - window.innerWidth) > 80) baseline = layoutHeight;
      previousWidth = window.innerWidth;
      if (!editable && Math.abs(scale - 1) < .02) baseline = layoutHeight;
      if (editable && Math.abs(scale - 1) < .02) baseline = Math.max(baseline, layoutHeight);
      const next = chatKeyboardViewport({ layoutHeight, visualHeight, offsetTop: visual?.offsetTop ?? 0,
        scale, baselineHeight: baseline, touch: touch.matches, editable });
      setKeyboard(old => old?.height === next?.height && old?.top === next?.top ? old : next);
    };
    const schedule = () => { if (!frame) frame = requestAnimationFrame(measure); };
    window.addEventListener("resize", schedule);
    visual?.addEventListener("resize", schedule);
    visual?.addEventListener("scroll", schedule);
    document.addEventListener("focusin", schedule);
    document.addEventListener("focusout", schedule);
    schedule();
    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener("resize", schedule);
      visual?.removeEventListener("resize", schedule);
      visual?.removeEventListener("scroll", schedule);
      document.removeEventListener("focusin", schedule);
      document.removeEventListener("focusout", schedule);
    };
  }, []);
  return keyboard;
}
