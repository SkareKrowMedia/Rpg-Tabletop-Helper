import { api } from '../api.js';
import { el, clear, btn, chip, icon, pill, empty, formatTime, toast } from '../ui.js';
import { state, memberName, partyMembers } from '../state.js';

export const id = 'messages';
export const label = 'Messages';

const SEND_ICON = '<path d="M4 12.5 20 4l-6.6 16-2.6-6.4z"/><path d="M20 4l-9.2 9.6"/>';
export const roles = ['player', 'gm'];

// Who said it, at a glance: the GM is always red, and each player keeps one colour from a
// party palette (player id * 7 spreads consecutive ids across all eight slots). Every swatch
// has a shade for a dark page and one for a light page, so the GM's theme never washes it out.
const SENDER_COLORS = [
  { dark: '#6fb3ef', light: '#2467a8' }, // blue
  { dark: '#5fd39a', light: '#1f7a52' }, // green
  { dark: '#e0b055', light: '#8a5c0d' }, // amber
  { dark: '#bb8ff0', light: '#6b3fa0' }, // violet
  { dark: '#ef8fa9', light: '#a83a5c' }, // rose
  { dark: '#4fd0c8', light: '#146b68' }, // teal
  { dark: '#f0955c', light: '#9a4a12' }, // orange
  { dark: '#93a0f0', light: '#3d4a9c' }, // indigo
];
const GM_COLOR = { dark: '#ff7b7b', light: '#b32424' };
const TINT_ALPHA = { dark: 0.16, light: 0.12 };

let data = [];
let compose = { text: '', audience: 'party', recipients: new Set(), kind: '' };
let gmFilter = 'all';

function threadOf(message, meId) {
  if (message.audience === 'gm_to_all' || message.audience === 'player_to_party') return 'party';
  if (message.audience === 'gm_to_player' || message.audience === 'player_to_gm') return 'gm';
  const others = message.recipientIds.filter((entry) => entry !== message.senderPlayerId);
  if (message.senderPlayerId === meId) return `p:${others[0] ?? 0}`;
  return `p:${message.senderPlayerId}`;
}

export async function render() {
  data = state.isGm ? await api.gm.messages() : await api.messages();

  if (!state.isGm) {
    data.filter((message) => !message.read && !message.mine).forEach((message) => {
      api.markRead(message.id).catch(() => {});
      message.read = true;
    });
  }

  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(state.isGm ? gmView(paint) : playerView(paint));
  };
  paint();
  return container;
}

export async function context() {
  const menu = el('div');

  if (state.isGm) {
    menu.append(
      btn('Post to everyone', () => {
        compose.audience = 'all';
        document.querySelector('.compose textarea')?.focus();
      }),
      btn('Pause party chat', async () => {
        const current = state.gm?.partyChatPaused ?? false;
        try {
          await api.gm.pauseParty(!current);
          toast(current ? 'Party chat resumed.' : 'Party chat paused.');
          state.gm = await api.gm.state();
        } catch (error) {
          toast(error.message);
        }
      }),
    );
    return menu;
  }

  const meId = state.me.playerId;
  const threads = new Map([['party', 'Party'], ['gm', 'Game Master']]);
  for (const member of partyMembers()) {
    if (member.id === meId) continue;
    threads.set(`p:${member.id}`, member.characterName || member.realName);
  }

  for (const [key, text] of threads) {
    menu.append(btn(text, () => { state.thread = key; renderTabSoon(); }));
  }
  menu.append(el('p', { class: 'meta', text: 'The GM can see all messages.' }));
  return menu;
}

function renderTabSoon() {
  const event = new CustomEvent('tc:rerender');
  document.dispatchEvent(event);
}

// ---------- player ----------

function playerView(paint) {
  const meId = state.me.playerId;
  const threads = new Map([
    ['party', { label: 'Party', messages: [] }],
    ['gm', { label: 'Game Master', messages: [] }],
  ]);

  const ensure = (key) => {
    if (!threads.has(key)) {
      const id = Number(key.slice(2));
      threads.set(key, { label: memberName(id), messages: [] });
    }
    return threads.get(key);
  };

  for (const message of data) {
    ensure(threadOf(message, meId)).messages.push(message);
  }

  if (!threads.has(state.thread)) state.thread = 'party';

  const wrapper = el('div');
  const threadRow = el('div', { class: 'thread-row' });

  for (const [key, thread] of threads) {
    const unread = thread.messages.filter((message) => !message.read && !message.mine).length;
    threadRow.append(
      whoChip(
        unread ? `${thread.label} (${unread})` : thread.label,
        state.thread === key,
        () => { state.thread = key; paint(); },
        threadColor(key),
      ),
    );
  }

  wrapper.append(threadRow);
  wrapper.append(el('p', { class: 'hint', text: 'The GM can see all conversations.' }));

  if (state.me.partyChatPaused) {
    wrapper.append(el('p', { class: 'notice', text: 'Party chat is paused by the GM. Private messages still work.' }));
  }

  const thread = threads.get(state.thread);
  const list = el('div', { class: 'scroll-list msg-list' });

  if (!thread.messages.length) {
    list.append(empty('No messages here yet.'));
  }

  // Oldest first, so the newest sits directly above the composer.
  for (const message of thread.messages) {
    list.append(bubble(message, meId));
  }
  wrapper.append(list);
  scrollToEnd(list);

  if (state.thread === 'party' && (state.me.partyChatPaused || state.me.partyMuted)) {
    wrapper.append(
      el('p', { class: 'notice', text: state.me.partyChatPaused
        ? 'The GM has paused the party chat. You can still send private messages.'
        : 'The GM muted you in the party chat. You can still send private messages.' }),
    );
  }

  wrapper.append(composer(paint));
  return wrapper;
}

function composer(paint) {
  const box = el('div', { class: 'composer' });
  const targets = partyMembers().filter((member) => member.id !== state.me.playerId);

  const audience = el('select', {
    'aria-label': 'Send to',
    onchange: (event) => {
      compose.audience = event.target.value;
      box.querySelector('.composer-tools').replaceChild(targetBox(), box.querySelector('.targets'));
    },
  }, [
    el('option', { value: 'party', text: 'To the party', selected: compose.audience === 'party' }),
    el('option', { value: 'gm', text: 'To the GM', selected: compose.audience === 'gm' }),
    el('option', { value: 'players', text: 'To specific players', selected: compose.audience === 'players' }),
  ]);

  const targetBox = () => {
    const node = el('div', { class: 'targets checks' });
    if (compose.audience !== 'players') return node;
    for (const member of targets) {
      node.append(
        whoChip(
          member.characterName || member.realName,
          compose.recipients.has(member.id),
          () => {
            if (compose.recipients.has(member.id)) compose.recipients.delete(member.id);
            else compose.recipients.add(member.id);
            node.replaceWith(targetBox());
          },
          senderColor(member.id),
        ),
      );
    }
    if (!targets.length) node.append(el('p', { class: 'muted', text: 'Nobody else has joined yet.' }));
    return node;
  };

  const textarea = el('textarea', {
    rows: 2,
    placeholder: 'Write a message…',
    'aria-label': 'Message',
    value: compose.text,
    oninput: (event) => { compose.text = event.target.value; },
  });

  const send = async () => {
    if (!compose.text.trim()) return;
    const audienceValue = compose.audience === 'party'
      ? 'player_to_party'
      : compose.audience === 'gm'
        ? 'player_to_gm'
        : 'player_to_players';

    try {
      await api.sendMessage({
        audience: audienceValue,
        body: compose.text,
        recipientIds: [...compose.recipients],
      });
      compose.text = '';
      textarea.value = '';
      data = await api.messages();
      paint();
    } catch (error) {
      toast(error.message);
    }
  };

  box.append(
    el('div', { class: 'composer-tools' }, [audience, targetBox()]),
    textarea,
    el('div', { class: 'composer-foot' }, [
      el('span', { class: 'meta', text: 'Text only' }),
      el('button', {
        class: 'send-btn',
        type: 'button',
        'aria-label': 'Send message',
        title: 'Send',
        onclick: send,
      }, [icon(SEND_ICON, 20)]),
    ]),
  );

  return box;
}

// ---------- gm ----------

function gmView(paint) {
  const wrapper = el('div');

  if (state.gm?.partyChatPaused) {
    wrapper.append(el('p', { class: 'notice', text: 'Party chat is paused. Muted players can still send private messages.' }));
  }

  const filters = el('div', { class: 'thread-row' });
  for (const [key, text] of [['all', 'All'], ['party', 'Party'], ['direct', 'Direct']]) {
    filters.append(chip(text, gmFilter === key, () => { gmFilter = key; paint(); }));
  }
  wrapper.append(filters);

  const visible = data.filter((message) => {
    if (gmFilter === 'party') return message.audience === 'gm_to_all' || message.audience === 'player_to_party';
    if (gmFilter === 'direct') return message.audience !== 'gm_to_all' && message.audience !== 'player_to_party';
    return true;
  });

  const list = el('div', { class: 'scroll-list msg-list' });
  if (!visible.length) list.append(empty('No messages match this filter.'));
  for (const message of visible) {
    list.append(bubble(message, null, true));
  }
  wrapper.append(list);
  scrollToEnd(list);
  wrapper.append(gmComposer(paint));
  return wrapper;
}

function gmComposer(paint) {
  const box = el('div', { class: 'composer' });
  const players = state.gm?.players.filter((player) => !player.revoked) ?? [];

  const targetBox = () => {
    const node = el('div', { class: 'targets checks' });
    if (compose.audience !== 'players') return node;
    for (const player of players) {
      node.append(
        whoChip(
          player.character ? `${player.character.name} (${player.realName})` : player.realName,
          compose.recipients.has(player.id),
          () => {
            if (compose.recipients.has(player.id)) compose.recipients.delete(player.id);
            else compose.recipients.add(player.id);
            node.replaceWith(targetBox());
          },
          senderColor(player.id),
        ),
      );
    }
    return node;
  };

  const audience = el('select', {
    'aria-label': 'Send to',
    onchange: (event) => {
      compose.audience = event.target.value;
      box.querySelector('.composer-tools').replaceChild(targetBox(), box.querySelector('.targets'));
    },
  }, [
    el('option', { value: 'all', text: 'Everyone', selected: compose.audience !== 'players' }),
    el('option', { value: 'players', text: 'Specific players', selected: compose.audience === 'players' }),
  ]);

  const kind = el('select', {
    'aria-label': 'Tag',
    onchange: (event) => { compose.kind = event.target.value; },
  }, [
    el('option', { value: '', text: 'No tag' }),
    el('option', { value: 'Info', text: 'Info' }),
    el('option', { value: 'Sensory', text: 'Sensory' }),
    el('option', { value: 'Status effect', text: 'Status effect' }),
    el('option', { value: 'Secret', text: 'Secret' }),
  ]);

  const textarea = el('textarea', {
    rows: 2,
    placeholder: 'What do they hear, see or learn?',
    'aria-label': 'Message',
    value: compose.text,
    oninput: (event) => { compose.text = event.target.value; },
  });

  const send = async () => {
    if (!compose.text.trim()) return;
    try {
      await api.gm.sendMessage({
        audience: compose.audience === 'players' ? 'gm_to_player' : 'gm_to_all',
        body: compose.text,
        kind: compose.kind || null,
        recipientIds: [...compose.recipients],
      });
      compose.text = '';
      textarea.value = '';
      data = await api.gm.messages();
      paint();
    } catch (error) {
      toast(error.message);
    }
  };

  box.append(
    el('div', { class: 'composer-tools' }, [audience, kind, targetBox()]),
    textarea,
    el('div', { class: 'composer-foot' }, [
      el('span', { class: 'meta', text: 'Text only' }),
      el('button', {
        class: 'send-btn',
        type: 'button',
        'aria-label': 'Send message',
        title: 'Send',
        onclick: send,
      }, [icon(SEND_ICON, 20)]),
    ]),
  );

  return box;
}

/** Scrolls the thread itself to the newest message; the page never moves. */
function scrollToEnd(list) {
  setTimeout(() => { list.scrollTop = list.scrollHeight; }, 0);
}

// ---------- sender colours ----------

let themeKey = null;
let themeLight = false;

function parseHex(hex) {
  const value = String(hex || '').replace('#', '');
  const full = value.length === 3 ? value.split('').map((c) => c + c).join('') : value;
  if (!/^[0-9a-f]{6}$/i.test(full)) return null;
  return [0, 2, 4].map((i) => parseInt(full.slice(i, i + 2), 16));
}

/** Whether the page needs the darker shades; cached per background colour. */
function pageIsLight() {
  const bg = state.info?.theme?.bg ?? '';
  if (bg === themeKey) return themeLight;
  const [r, g, b] = (parseHex(bg) ?? [27, 27, 27]).map((channel) => {
    const value = channel / 255;
    return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
  });
  themeLight = 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.35;
  themeKey = bg;
  return themeLight;
}

function shade(swatch) {
  return pageIsLight() ? swatch.light : swatch.dark;
}

function gmColor() {
  return shade(GM_COLOR);
}

/** One palette slot per player, stable for the whole session. */
function senderColor(playerId) {
  return shade(SENDER_COLORS[(Math.abs(Number(playerId) || 0) * 7) % SENDER_COLORS.length]);
}

/** The colour for a thread key; the party thread stays neutral. */
function threadColor(key) {
  if (key === 'gm') return gmColor();
  return key.startsWith('p:') ? senderColor(Number(key.slice(2))) : null;
}

function tint(color) {
  const [r, g, b] = parseHex(color) ?? [255, 255, 255];
  return `rgba(${r}, ${g}, ${b}, ${pageIsLight() ? TINT_ALPHA.light : TINT_ALPHA.dark})`;
}

/** The tinted pill behind a sender's name. */
function nameChipStyle(color) {
  return `color:${color};background:${tint(color)}`;
}

/** A chip carrying the same colour as that person's messages, as a dot. */
function whoChip(label, pressed, onClick, color) {
  const node = chip(label, pressed, onClick);
  if (color) node.prepend(el('span', { class: 'who-dot', style: `background:${color}` }));
  return node;
}

function bubble(message, meId, gmViewMode = false) {
  const classes = ['msg'];
  if (message.mine) classes.push('mine');
  if (message.fromGm) classes.push('gm');

  const head = el('div', { class: 'msg-head' }, [
    el('span', {
      class: message.mine ? 'msg-name' : 'msg-name who',
      style: message.mine
        ? undefined
        : nameChipStyle(message.fromGm ? gmColor() : senderColor(message.senderPlayerId)),
      text: message.mine
        ? 'You'
        : message.fromGm
          ? 'Game Master'
          : `${message.senderName}${message.senderCharacter ? ` as ${message.senderCharacter}` : ''}`,
    }),
  ]);
  if (message.kind) head.append(pill(message.kind, 'accent'));
  if (!message.fromGm && message.audience === 'player_to_players') head.append(pill('private'));

  if (gmViewMode) {
    if (message.audience === 'gm_to_all') head.append(pill('to all'));
    if (message.audience === 'gm_to_player') {
      head.append(pill('to ' + message.recipientIds.map((entry) => memberName(entry)).join(', ')));
    }
    if (message.audience === 'player_to_gm') head.append(pill('to GM'));
    if (message.audience === 'player_to_party') head.append(pill('party'));
  }

  return el('div', { class: classes.join(' ') }, [
    head,
    el('div', { class: 'msg-bubble prose', text: message.body }),
    el('span', { class: 'msg-time', text: formatTime(message.createdAt) }),
  ]);
}
