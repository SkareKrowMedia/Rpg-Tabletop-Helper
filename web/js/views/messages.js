import { api } from '../api.js';
import { el, clear, btn, chip, icon, pill, empty, formatTime, toast } from '../ui.js';
import { state, memberName, partyMembers, threadOf } from '../state.js';
import {
  countUnread,
  cuePref,
  markReadLocal,
  mobileBrowser,
  noteViewed,
  setCuePref,
  trackMessages,
  wakeLockSupported,
} from '../notify.js';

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

export async function render() {
  data = state.isGm ? await api.gm.messages() : await api.messages();

  // Reading is per conversation: a player's unread messages are marked read when their thread
  // is on screen (see playerView), not all at once when the tab opens.
  if (state.isGm) {
    if (!document.hidden) noteViewed(data);
  } else {
    trackMessages(data);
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
      cueToggles(),
    );
    return menu;
  }

  const meId = state.me.playerId;
  const threads = new Map([['party', 'Party'], ['gm', 'Game Master']]);
  for (const member of partyMembers()) {
    if (member.id === meId) continue;
    threads.set(`p:${member.id}`, member.characterName || member.realName);
  }
  threads.set('group', 'Group');

  for (const [key, text] of threads) {
    menu.append(btn(text, () => { state.thread = key; renderTabSoon(); }));
  }
  menu.append(el('p', { class: 'meta', text: 'The GM can see all messages.' }), cueToggles());
  return menu;
}

/** How this device cues new messages. Kept on the device, so each person sets their own. */
function cueToggles() {
  const box = el('div', { class: 'cue-toggles' }, [el('p', { class: 'meta', text: 'On this device' })]);

  const row = (name, label) => {
    const button = btn('', async () => {
      const message = await setCuePref(name, !cuePref(name));
      if (message) toast(message);
      paint();
    });
    const paint = () => {
      const on = cuePref(name);
      button.textContent = `${label}: ${on ? 'On' : 'Off'}`;
      button.setAttribute('aria-pressed', on ? 'true' : 'false');
    };
    paint();
    return button;
  };

  box.append(row('buzz', 'Buzz'), row('chime', 'Chime'));
  if (wakeLockSupported()) {
    box.append(row('awake', 'Keep screen on'));
  } else {
    box.append(el('p', { class: 'meta', text: 'Keeping the screen on is not available in this browser.' }));
  }
  if (mobileBrowser()) {
    box.append(el('p', {
      class: 'meta',
      text: 'Phone browsers pause this page when the screen locks or you switch apps. Keep it open to be alerted.',
    }));
  }
  return box;
}

function renderTabSoon() {
  const event = new CustomEvent('tc:rerender');
  document.dispatchEvent(event);
}

// ---------- player ----------

/** One draft per conversation, so text typed for the party never ends up in a private chat. */
const drafts = new Map();

function shortName(id) {
  const member = partyMembers().find((entry) => entry.id === id);
  return member ? member.characterName || member.realName : 'someone';
}

/** Where a message written in this conversation goes, and how to say so. */
function targetOf(key) {
  if (key === 'party') {
    return { audience: 'player_to_party', to: 'the whole party', isPrivate: false, color: null, fixed: [] };
  }
  if (key === 'gm') {
    return { audience: 'player_to_gm', to: 'the Game Master', isPrivate: true, color: gmColor(), fixed: [] };
  }
  if (key === 'group') {
    return { audience: 'player_to_players', to: 'a group of players', isPrivate: true, color: null, fixed: null };
  }
  const id = Number(key.slice(2));
  return { audience: 'player_to_players', to: shortName(id), isPrivate: true, color: senderColor(id), fixed: [id] };
}

/** Opening a conversation reads it. A page nobody is looking at reads nothing. */
function markThreadRead(messages) {
  const unread = messages.filter((message) => !message.read && !message.mine);
  if (!unread.length) return;
  for (const message of unread) {
    message.read = true;
    markReadLocal(message.id);
    api.markRead(message.id).catch(() => {});
  }
  trackMessages(data);
}

function playerView(paint) {
  const meId = state.me.playerId;
  const threads = new Map([
    ['party', { label: 'Party', messages: [] }],
    ['gm', { label: 'Game Master', messages: [] }],
  ]);
  // Everyone at the table can be written to, even before a first message exists.
  for (const member of partyMembers()) {
    if (member.id === meId) continue;
    threads.set(`p:${member.id}`, { label: member.characterName || member.realName, messages: [] });
  }
  threads.set('group', { label: 'Group', messages: [] });

  for (const message of data) {
    const key = threadOf(message, meId);
    if (!threads.has(key)) {
      // Somebody who has since left the table: their history stays reachable.
      threads.set(key, { label: key.startsWith('p:') ? memberName(Number(key.slice(2))) : key, messages: [] });
    }
    threads.get(key).messages.push(message);
  }

  if (!threads.has(state.thread)) state.thread = 'party';

  const wrapper = el('div');
  const threadRow = el('div', { class: 'thread-row' });

  for (const [key, thread] of threads) {
    // The conversation on screen is being read right now, so it carries no count.
    const unread = key === state.thread ? 0 : countUnread(thread.messages);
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
  if (!document.hidden) markThreadRead(thread.messages);
  return wrapper;
}

function composer(paint) {
  const key = state.thread;
  const target = targetOf(key);
  const box = el('div', { class: 'composer' });
  // The side of the box wears the conversation's colour, so a glance says where this goes.
  if (target.color) box.style.borderLeft = `4px solid ${target.color}`;

  const heading = el('div', { class: 'composer-to' }, [
    el('span', { text: 'To:' }),
    el('strong', { text: target.to }),
    pill(target.isPrivate ? 'private' : 'party chat', target.isPrivate ? undefined : 'accent'),
  ]);

  // Only the Group conversation asks who; every other one already knows.
  const picker = () => {
    const node = el('div', { class: 'targets checks' });
    if (target.fixed !== null) return node;
    const others = partyMembers().filter((member) => member.id !== state.me.playerId);
    for (const member of others) {
      node.append(
        whoChip(
          member.characterName || member.realName,
          compose.recipients.has(member.id),
          () => {
            if (compose.recipients.has(member.id)) compose.recipients.delete(member.id);
            else compose.recipients.add(member.id);
            node.replaceWith(picker());
          },
          senderColor(member.id),
        ),
      );
    }
    if (!others.length) node.append(el('p', { class: 'muted', text: 'Nobody else has joined yet.' }));
    return node;
  };

  const textarea = el('textarea', {
    rows: 2,
    placeholder: `Message ${target.to}…`,
    'aria-label': `Message to ${target.to}`,
    value: drafts.get(key) ?? '',
    oninput: (event) => { drafts.set(key, event.target.value); },
  });

  const send = async () => {
    const text = (drafts.get(key) ?? '').trim();
    if (!text) return;
    const recipientIds = target.fixed ?? [...compose.recipients];
    if (target.fixed === null && recipientIds.length < 2) {
      toast('Pick at least two players for a group message, or open one player on their own.');
      return;
    }

    try {
      await api.sendMessage({
        audience: target.audience,
        body: text,
        recipientIds,
      });
      drafts.delete(key);
      if (target.fixed === null) compose.recipients.clear();
      data = await api.messages();
      paint();
    } catch (error) {
      toast(error.message);
    }
  };

  box.append(
    heading,
    el('div', { class: 'composer-tools' }, [picker()]),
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

  // Says who will receive this before it is sent; the side of the box turns red for private.
  const toLine = el('div', { class: 'composer-to' });
  const paintTo = () => {
    clear(toLine);
    const everyone = compose.audience !== 'players';
    const names = players
      .filter((player) => compose.recipients.has(player.id))
      .map((player) => player.character?.name || player.realName);
    toLine.append(
      el('span', { text: 'To:' }),
      el('strong', { text: everyone ? 'everyone at the table' : names.length ? names.join(', ') : 'pick who should get it' }),
      pill(everyone ? 'whole party' : 'private', everyone ? 'accent' : undefined),
    );
    box.style.borderLeft = everyone ? '' : `4px solid ${gmColor()}`;
  };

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
            paintTo();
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
      paintTo();
    },
  }, [
    el('option', { value: 'all', text: 'Everyone', selected: compose.audience !== 'players' }),
    el('option', { value: 'players', text: 'Specific players', selected: compose.audience === 'players' }),
  ]);

  const secretHint = el('p', {
    class: compose.kind === 'Secret' ? 'hint' : 'hint hidden',
    text: 'Secret messages arrive silently: no buzz, chime or notification. Players see them when they next look.',
  });

  const kind = el('select', {
    'aria-label': 'Tag',
    onchange: (event) => {
      compose.kind = event.target.value;
      secretHint.classList.toggle('hidden', compose.kind !== 'Secret');
    },
  }, [
    el('option', { value: '', text: 'No tag', selected: !compose.kind }),
    el('option', { value: 'Info', text: 'Info', selected: compose.kind === 'Info' }),
    el('option', { value: 'Sensory', text: 'Sensory', selected: compose.kind === 'Sensory' }),
    el('option', { value: 'Status effect', text: 'Status effect', selected: compose.kind === 'Status effect' }),
    el('option', { value: 'Secret', text: 'Secret (silent)', selected: compose.kind === 'Secret' }),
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
        recipientIds: compose.audience === 'players' ? [...compose.recipients] : [],
      });
      compose.text = '';
      // A tag belongs to one message: a leftover Secret would silence the next one.
      compose.kind = '';
      textarea.value = '';
      data = await api.gm.messages();
      paint();
    } catch (error) {
      toast(error.message);
    }
  };

  box.append(
    toLine,
    el('div', { class: 'composer-tools' }, [audience, kind, targetBox()]),
    secretHint,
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
  paintTo();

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

function shortList(ids) {
  return ids.map(shortName).join(', ');
}

/** The small tag that says who a message was for, from this player's side. */
function audienceTag(message, meId) {
  const others = message.recipientIds.filter((entry) => entry !== message.senderPlayerId);
  switch (message.audience) {
    case 'gm_to_all':
      return { text: 'GM → everyone', variant: 'accent' };
    case 'gm_to_player':
      return {
        text: others.length > 1
          ? `🔒 GM → you and ${others.length - 1} other${others.length > 2 ? 's' : ''}`
          : '🔒 GM → you only',
      };
    case 'player_to_gm':
      return message.mine ? { text: '🔒 to the GM' } : null;
    case 'player_to_players':
      if (message.mine) return { text: `🔒 to ${shortList(others)}` };
      return {
        text: others.length > 1
          ? `🔒 group with ${shortList([message.senderPlayerId, ...others.filter((entry) => entry !== meId)])}`
          : '🔒 private',
      };
    default:
      return null;
  }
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

  if (!gmViewMode) {
    const tag = audienceTag(message, meId);
    if (tag) head.append(pill(tag.text, tag.variant));
  } else {
    if (message.audience === 'player_to_players') {
      const others = message.recipientIds.filter((entry) => entry !== message.senderPlayerId);
      head.append(pill(`private to ${shortList(others)}`));
    }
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
