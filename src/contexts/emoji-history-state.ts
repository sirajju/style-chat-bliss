import { createContext, useContext } from "react";
import { EMPTY_EMOJI_HISTORY, type EmojiHistory } from "@/lib/emoji-history";

type EmojiHistoryState = {
  history: EmojiHistory;
  record: (emoji:string)=>void;
  toggleFavourite:(emoji:string)=>void;
  clearRecent:()=>void;
};
export const EmojiHistoryContext = createContext<EmojiHistoryState>({
  history:EMPTY_EMOJI_HISTORY,record:()=>{},toggleFavourite:()=>{},clearRecent:()=>{},
});
export const useEmojiHistory=()=>useContext(EmojiHistoryContext);
