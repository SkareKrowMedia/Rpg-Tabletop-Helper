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
