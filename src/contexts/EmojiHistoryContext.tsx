import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { clearRecentEmoji, emojiHistoryKey, parseEmojiHistory, readEmojiHistory,
  recordEmoji, toggleFavouriteEmoji, writeEmojiHistory, type EmojiHistory } from "@/lib/emoji-history";

import { EmojiHistoryContext } from "./emoji-history-state";

function AccountEmojiHistory({account,children}:{account:string|null;children:ReactNode}) {
  const [history,setHistory]=useState(()=>readEmojiHistory(account));
  const current=useRef(history);
  const persisted=useRef(true);
  const change=useCallback((update:(previous:EmojiHistory)=>EmojiHistory)=>{
    // A second open tab may have changed this account's history since the
    // last render. If storage failed, keep the in-memory changes instead.
    let before=current.current;
    if(persisted.current) { try { before=parseEmojiHistory(localStorage.getItem(emojiHistoryKey(account))); } catch { persisted.current=false; } }
    const next=update(before);
    current.current=next;setHistory(next);
    if(next!==before) persisted.current=writeEmojiHistory(account,next);
  },[account]);
  useEffect(()=>{
    const storage=(event:StorageEvent)=>{
      if(event.key!==null && event.key!==emojiHistoryKey(account))return;
      try { if(event.storageArea!==localStorage) return; } catch { return; }
      const next=parseEmojiHistory(event.newValue);
      persisted.current=true; current.current=next;setHistory(next);
    };
    window.addEventListener("storage",storage);
    return ()=>window.removeEventListener("storage",storage);
  },[account]);
  const value=useMemo(()=>({
    history,
    record:(emoji:string)=>change(before=>recordEmoji(before,emoji)),
    toggleFavourite:(emoji:string)=>change(before=>toggleFavouriteEmoji(before,emoji)),
    clearRecent:()=>change(clearRecentEmoji),
  }),[history,change]);
  return <EmojiHistoryContext.Provider value={value}>{children}</EmojiHistoryContext.Provider>;
}
// Keying the state by verified account prevents values from another account
// or the unauthenticated demo from appearing during a transition.
export function EmojiHistoryProvider({account,children}:{account:string|null;children:ReactNode}) {
  return <AccountEmojiHistory key={emojiHistoryKey(account)} account={account}>{children}</AccountEmojiHistory>;
}
