export const state = {
  isGm: false,
  me: null,
  info: null,
  theme: null,
  gm: null,
  tab: 'messages',
  thread: 'party',
};

export function applyTheme(theme) {
  if (!theme) return;
  const root = document.documentElement;
  root.style.setProperty('--bg', theme.bg);
  root.style.setProperty('--text', theme.text);
  root.style.setProperty('--accent', theme.accent);
  root.style.setProperty('--font', theme.font);
  root.style.setProperty('--font-size', theme.fontSize);
  state.theme = theme;
}

export function partyMembers() {
  return state.info?.party ?? [];
}

export function memberName(id) {
  const member = partyMembers().find((entry) => entry.id === id);
  if (!member) return 'Someone';
  return member.characterName ? `${member.characterName} (${member.realName})` : member.realName;
}

/**
 * Which conversation a message belongs to, from this player's side: the party chat, the
 * Game Master, a group of several players, or one other player.
 */
export function threadOf(message, meId) {
  if (message.audience === 'gm_to_all' || message.audience === 'player_to_party') return 'party';
  if (message.audience === 'gm_to_player' || message.audience === 'player_to_gm') return 'gm';
  const others = message.recipientIds.filter((entry) => entry !== message.senderPlayerId);
  if (others.length > 1) return 'group';
  if (message.senderPlayerId === meId) return `p:${others[0] ?? 0}`;
  return `p:${message.senderPlayerId}`;
}
