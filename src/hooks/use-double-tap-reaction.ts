import { useCallback, useEffect, useRef, type PointerEvent } from "react";
import { DoubleTapReaction } from "@/lib/quick-reaction";

const interactive = "button,a,input,textarea,select,audio,video,pre,code,[role=button],[role=link],[role=slider],[contenteditable=true],[data-message-action-trigger]";
const overlay = '[role="dialog"][data-state="open"],[role="menu"][data-state="open"],[role="alertdialog"][data-state="open"],[data-bliss-escape-layer]';
const selectionActive = () => { const selection=window.getSelection(); return !!selection && !selection.isCollapsed; };
const surfaceFor = (e: PointerEvent<HTMLDivElement>) => {
  const target=e.target;
  if (!(target instanceof Element) || !e.currentTarget.contains(target) || target.closest(interactive)) return null;
  const surface=target.closest<HTMLElement>("[data-quick-reaction-message]");
  return surface && e.currentTarget.contains(surface) ? surface : null;
};

export function useDoubleTapReaction(onReact?: (id: string) => void) {
  const recognizer=useRef(new DoubleTapReaction());
  const frame=useRef<number>();
  const callback=useRef(onReact);
  callback.current=onReact;
  const cancel=useCallback(()=>{
    recognizer.current.cancel();
    if(frame.current!==undefined) window.cancelAnimationFrame(frame.current);
    frame.current=undefined;
  },[]);
  const enabled=!!onReact;
  useEffect(()=>{
    cancel();
    if(!enabled) return;
    const secondary=(event: globalThis.PointerEvent)=> {
      if(event.pointerType!=="touch" || !event.isPrimary || !(event.target instanceof Element) ||
        !event.target.closest("[data-quick-reaction-message]") || event.target.closest(interactive)) cancel();
    };
    const selection=()=>{if(selectionActive()) cancel();};
    window.addEventListener("pointerdown",secondary,true);
    document.addEventListener("selectionchange",selection);
    window.addEventListener("blur",cancel);
    document.addEventListener("visibilitychange",cancel);
    return ()=>{
      cancel();
      window.removeEventListener("pointerdown",secondary,true);
      document.removeEventListener("selectionchange",selection);
      window.removeEventListener("blur",cancel);
      document.removeEventListener("visibilitychange",cancel);
    };
  },[enabled,cancel]);

  const allow=(e:PointerEvent<HTMLDivElement>)=>callback.current && e.pointerType==="touch" && e.isPrimary &&
    !selectionActive() && !document.querySelector(overlay);
  return {
    cancel,
    handlers:{
      onPointerDownCapture(e: PointerEvent<HTMLDivElement>){
        const surface=surfaceFor(e);
        if(!surface || !allow(e) || e.button!==0){cancel();return;}
        if(frame.current!==undefined) { window.cancelAnimationFrame(frame.current);frame.current=undefined; }
        recognizer.current.down({message:surface.dataset.quickReactionMessage!,pointer:e.pointerId,x:e.clientX,y:e.clientY,time:performance.now()});
      },
      onPointerMoveCapture(e: PointerEvent<HTMLDivElement>){recognizer.current.move(e.pointerId,e.clientX,e.clientY);},
      onPointerUpCapture(e: PointerEvent<HTMLDivElement>){
        const surface=surfaceFor(e);
        if(!surface || !allow(e)){cancel();return;}
        const id=recognizer.current.up({message:surface.dataset.quickReactionMessage!,pointer:e.pointerId,x:e.clientX,y:e.clientY,time:performance.now()});
        if(!id) return;
        // Give native selection and cancellation a chance to win. Never
        // preventDefault, synthesize a click, or clear the user's selection.
        frame.current=window.requestAnimationFrame(()=>{
          frame.current=undefined;
          if(surface.isConnected && surface.dataset.quickReactionMessage===id && !selectionActive() && !document.querySelector(overlay)) callback.current?.(id);
        });
      },
      onPointerCancelCapture:cancel,
      onContextMenuCapture:cancel,
    }
  };
}
