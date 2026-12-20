/** A self-chat must never encrypt to another account or fall back to plaintext. */
export const isSelfChatId = (chatId: string) => chatId.startsWith("self-");

export function validSelfRecipients(chatId: string, owner: string, keys: {
  encrypted: boolean;
  self?: boolean;
  members: { userId: string; me: boolean }[];
  devices: { id: string; userId: string }[];
}): boolean {
  return isSelfChatId(chatId) && !!owner && keys.self === true && keys.encrypted === true
    && keys.members.length === 1 && keys.members[0].me === true && keys.members[0].userId === owner
    && keys.devices.every(d => d.userId === owner && !!d.id)
    && new Set(keys.devices.map(d => d.id)).size === keys.devices.length;
}
