import { Fragment } from 'react';
import { useTheme } from '@/contexts/ThemeContext';
import { emojiSprite, splitPackedText, type EmojiPack } from '@/lib/emoji/packs';

/** The Unicode is still the actual DOM text for copying and assistive technology. */
export function EmojiGlyph({ emoji, pack }: { emoji: string; pack?: EmojiPack }) {
  const { emojiPack } = useTheme();
  const style = emojiSprite(emoji, pack ?? emojiPack);
  if (!style) return <>{emoji}</>;
  return (
    <span data-emoji-glyph data-emoji-pack={pack ?? emojiPack} className="inline-block h-[1.18em] w-[1.18em] overflow-hidden align-[-0.19em] bg-no-repeat whitespace-nowrap" style={style}>
      <span className="opacity-0">{emoji}</span>
    </span>
  );
}

export function PackedEmojiText({ text, message = false }: { text: string; message?: boolean }) {
  const { emojiPack } = useTheme();
  return <>{splitPackedText(text, emojiPack, message).map((part, index) => (
    <Fragment key={index}>{part.packed ? <EmojiGlyph emoji={part.text} pack={emojiPack} /> : part.nativeEmoji ? <span data-emoji-native>{part.text}</span> : part.text}</Fragment>
  ))}</>;
}
