import { api } from './api.js';
import { el, clear, btn, chip, icon, pill, toast } from './ui.js';
import { state, applyTheme } from './state.js';
import {
  cachedMe,
  clearOfflineCache,
  offline,
  onOfflineChange,
  rememberMe,
  setOffline,
  setScope,
} from './offline.js';
import { alertsBlocked, alertsEnabled, alertsSupported, checkAlerts, initCues, mobileBrowser, primeAlerts, setAlertScope, toggleAlerts } from './notify.js';

import * as messages from './views/messages.js';
import * as notes from './views/notes.js';
import * as journeys from './views/journeys.js';
import * as mynotes from './views/mynotes.js';
import * as character from './views/character.js';
import * as scriptora from './views/scriptora.js';
import * as books from './views/books.js';
import * as bestiary from './views/bestiary.js';
import * as shops from './views/shops.js';
import * as dice from './views/dice.js';
import * as setup from './views/setup.js';

const VIEWS = [messages, notes, journeys, mynotes, character, scriptora, books, bestiary, shops, dice, setup];

const screens = {
  boot: document.getElementById('boot'),
  join: document.getElementById('join-screen'),
  wait: document.getElementById('wait-screen'),
  app: document.getElementById('app-screen'),
};

function show(name) {
  for (const [key, node] of Object.entries(screens)) {
    node.classList.toggle('hidden', key !== name);
  }
}

// ---------- join flow ----------

async function boot() {
  try {
    state.info = await api.publicInfo();
    applyTheme(state.info.theme);
  } catch {
    // Host may still be starting; the join screen will retry.
  }

  const code = new URLSearchParams(location.hash.slice(1)).get('code');

  let me = null;
  try {
    me = await api.me();
  } catch (error) {
    // An answer of any kind means the host is there and this device is signed out.
    // No answer at all means the host is away, so reopen what this device last read.
    if (error.status) {
      // A device whose player was removed keeps nothing: the host has just said this
      // device is not signed in, so the copy scoped to that player goes too.
      if (error.status === 401) await clearOfflineCache();
      showJoin(code);
      return;
    }
    me = cachedMe();
    if (me) {
      setOffline(true);
      enterApp(me);
      return;
    }
  }

  if (me && (me.isGm || me.playerId)) {
    enterApp(me);
    return;
  }

  showJoin(code);
}

function showJoin(prefillCode) {
  show('join');
  const title = document.getElementById('join-title');
  const subtitle = document.getElementById('join-subtitle');
  title.textContent = state.info?.campaignName ? `Join ${state.info.campaignName}` : 'Join the session';
  subtitle.textContent = `Host: ${location.origin}`;

  const raceSelect = document.getElementById('join-race');
  clear(raceSelect);
  const races = state.info?.races ?? [{ name: 'Human' }];
  for (const race of races) {
    raceSelect.append(el('option', { value: race.name, text: race.name }));
  }

  const codeInput = document.getElementById('join-code');
  if (prefillCode) codeInput.value = prefillCode;

  document.getElementById('join-error').textContent = '';
  document.getElementById('join-form').onsubmit = onJoinSubmit;
}

async function onJoinSubmit(event) {
  event.preventDefault();
  const errorNode = document.getElementById('join-error');
  errorNode.textContent = '';

  const body = {
    joinCode: document.getElementById('join-code').value.trim(),
    realName: document.getElementById('join-real').value.trim(),
    characterName: document.getElementById('join-character').value.trim(),
    race: document.getElementById('join-race').value,
  };

  try {
    const accepted = await api.join(body);
    localStorage.setItem('tc.joinToken', accepted.pollToken);
    showWait();
  } catch (error) {
    errorNode.textContent = error.message;
  }
}

let waitTimer = null;

function showWait() {
  show('wait');
  document.getElementById('wait-cancel').onclick = () => {
    clearInterval(waitTimer);
    localStorage.removeItem('tc.joinToken');
    showJoin();
  };
  clearInterval(waitTimer);
  waitTimer = setInterval(pollJoin, 2500);
  pollJoin();
}

async function pollJoin() {
  const token = localStorage.getItem('tc.joinToken');
  if (!token) {
    showJoin();
    return;
  }
  try {
    const status = await api.joinStatus(token);
    if (status.status === 'approved' && status.me) {
      clearInterval(waitTimer);
      localStorage.removeItem('tc.joinToken');
      enterApp(status.me);
    } else if (status.status === 'denied') {
      clearInterval(waitTimer);
      localStorage.removeItem('tc.joinToken');
      showJoin();
      document.getElementById('join-error').textContent = status.message || 'The GM declined this request.';
    }
  } catch (error) {
    clearInterval(waitTimer);
    localStorage.removeItem('tc.joinToken');
    showJoin();
    document.getElementById('join-error').textContent = error.message;
  }
}

// ---------- app shell ----------

function enterApp(me) {
  state.me = me;
  state.isGm = Boolean(me.isGm);
  // Remembered for the next start: a phone whose host is away reopens its material.
  if (!state.isGm) rememberMe(me);
  // The offline copy is per person, so one player's notes never show on another's device.
  const scope = state.isGm ? 'gm' : `player-${me.playerId}`;
  setScope(scope);
  setAlertScope(scope);
  show('app');
  document.getElementById('identity').textContent = state.isGm
    ? 'Game Master'
    : [me.character?.name, me.realName].filter(Boolean).join(' · ');
  document.getElementById('brand-title').textContent = state.info?.campaignName || 'Table Companion';
  paintLink();

  buildTabs();
  selectTab(state.tab || 'messages');
  paintAlerts();
  // Records what is already on screen, so the first start does not replay old chat, and
  // fills the Messages badge. Runs whether or not system alerts are on.
  primeAlerts();
  initCues();
  connectSocket();
  // The app's page can be asleep while a message arrives, so it also asks now and then;
  // a browser page keeps its live socket and does not need this.
  if (window.TableNative) setInterval(() => checkAlerts(), 30000);
  if (state.isGm) refreshGm();
  else primeReference();
}

// ---------- offline reference cache ----------

/**
 * Reads Scriptora, the bestiary and the shops once after sign-in, so a phone that loses Wi-Fi
 * keeps reading them instead of only showing a banner. The reads also go through the service
 * worker, which keeps its own copy; when it was not running yet, it warms itself from these
 * same three reads.
 */
function primeReference() {
  if (offline.active) return;

  for (const read of [api.scriptora, api.bestiary, api.shops]) read().catch(() => {});

  if (!('serviceWorker' in navigator)) return;
  navigator.serviceWorker.ready
    .then(() => navigator.serviceWorker.controller?.postMessage({ type: 'tc:warm-reference', scope: offline.scope }))
    .catch(() => {});
}

const TILE_ICONS = {
  messages: '<path d="M4 5.5h16v10H9.5L5 19z"/>',
  notes: '<path d="M6.5 3.5h8l3 3v14h-11z"/><path d="M9.5 9h5M9.5 12.5h5M9.5 16h3"/>',
  journeys: '<path d="M5.5 20V4.5"/><path d="M5.5 5h11.5l-2.2 3.5 2.2 3.5H5.5"/>',
  mynotes: '<path d="M4.5 19.5h4l9-9-4-4-9 9z"/><path d="M13 7l1.5-1.5 4 4L17 11"/>',
  character: '<circle cx="12" cy="8.5" r="3.5"/><path d="M5.5 20c0-3.3 2.9-5.5 6.5-5.5s6.5 2.2 6.5 5.5"/>',
  scriptora: '<path d="M12 6.5c-2-1.5-4.5-2-7.5-2v13c3 0 5.5.5 7.5 2 2-1.5 4.5-2 7.5-2v-13c-3 0-5.5.5-7.5 2z"/><path d="M12 6.5v13"/>',
  books: '<path d="M6 4.5h9a2 2 0 012 2v13l-3-2-3 2-3-2-3 2V6.5a2 2 0 012-2z"/><path d="M9 8h6M9 11h6"/>',
  bestiary: '<path d="M12 12.5c-2.8 0-4.6 1.9-4.6 3.8 0 1.6 2 2.7 4.6 2.7s4.6-1.1 4.6-2.7c0-1.9-1.8-3.8-4.6-3.8z"/><circle cx="7" cy="8.6" r="1.8"/><circle cx="17" cy="8.6" r="1.8"/><circle cx="10.4" cy="5.6" r="1.8"/><circle cx="13.6" cy="5.6" r="1.8"/>',
  shops: '<path d="M5.5 8.5h13l-1 11h-11z"/><path d="M9 8.5V7a3 3 0 016 0v1.5"/>',
  dice: '<rect x="4" y="4" width="16" height="16" rx="3"/><circle cx="9" cy="9" r="1"/><circle cx="15" cy="9" r="1"/><circle cx="9" cy="15" r="1"/><circle cx="15" cy="15" r="1"/>',
  setup: '<circle cx="12" cy="12" r="2.8"/><path d="M12 3.5v2.2M12 18.3v2.2M3.5 12h2.2M18.3 12h2.2M6.1 6.1l1.6 1.6M16.3 16.3l1.6 1.6M17.9 6.1l-1.6 1.6M7.7 16.3l-1.6 1.6"/>',
};

function buildTabs() {
  const tabs = document.getElementById('tabs');
  clear(tabs);
  const role = state.isGm ? 'gm' : 'player';
  for (const view of VIEWS) {
    if (!view.roles.includes(role)) continue;
    tabs.append(
      el('button', {
        class: 'tile',
        type: 'button',
        dataset: { tab: view.id },
        onclick: () => selectTab(view.id),
      }, [
        icon(TILE_ICONS[view.id] ?? '', 24),
        el('span', { class: 'tile-label', text: view.label }),
        // The unread count lives on the Messages tile, so new chat shows from any section.
        view.id === 'messages' ? el('span', { class: 'tile-badge hidden', 'aria-label': 'Unread messages' }) : null,
      ]),
    );
  }
}

async function selectTab(id) {
  state.tab = id;
  document.querySelectorAll('#tabs .tile').forEach((node) => {
    node.setAttribute('aria-current', node.dataset.tab === id ? 'true' : 'false');
  });
  document.getElementById('context').classList.remove('open');
  await renderTab();
}

let rendering = false;

/** The section's title and its connection pill, kept even when the body cannot load. */
function sectionHead(view) {
  return el('div', { class: 'section-head' }, [
    el('h2', { text: view.label }),
    el('span', {
      class: `pill ${offline.active ? 'danger' : 'ok'}`,
      text: offline.active ? 'Offline' : 'Connected',
    }),
  ]);
}

async function renderTab() {
  if (rendering) return;
  rendering = true;

  const view = VIEWS.find((entry) => entry.id === state.tab) ?? messages;
  const main = document.getElementById('main');
  const context = document.getElementById('context');

  try {
    if (state.isGm) {
      try {
        state.gm = await api.gm.state();
      } catch {
        /* keep previous snapshot */
      }
    }

    // A player's own character can change while they sit on another section (the GM approves
    // a new one), so this section reads it fresh instead of trusting the copy from sign-in.
    if (!state.isGm && state.tab === 'character') await refreshMe();

    const content = await view.render();
    clear(main);
    main.append(sectionHead(view), content);

    clear(context);
    const menu = view.context ? await view.context() : null;
    if (menu) {
      context.append(menu);
    } else {
      context.append(el('p', { class: 'muted', text: 'Nothing to do here.' }));
    }
    updateSide();
  } catch (error) {
    clear(main);
    // The heading and connection pill stay, so an offline player still sees which section
    // refused to load and that the host being away is the reason.
    main.append(sectionHead(view), el('p', { class: 'error', text: error.message }));
    if (error.status === 401) {
      await clearOfflineCache();
      location.replace('/');
    }
  } finally {
    rendering = false;
  }
}

/**
 * Re-reads who this device is, so the top bar and the Character section show a character the
 * GM has just approved. A failed read keeps the copy from sign-in.
 */
async function refreshMe() {
  try {
    state.me = await api.me();
    rememberMe(state.me);
    document.getElementById('identity').textContent =
      [state.me.character?.name, state.me.realName].filter(Boolean).join(' · ');
  } catch {
    /* keep the last known character */
  }
}

async function refreshGm() {
  if (!state.isGm) return;
  try {
    state.gm = await api.gm.state();
    updateSide();
  } catch (error) {
    if (error.status === 403) location.reload();
  }
}

function updateSide() {
  paintHostStop();
  const side = document.getElementById('side');
  clear(side);

  if (!state.isGm || !state.gm) {
    side.classList.add('hidden');
    return;
  }
  side.classList.remove('hidden');

  const { host, pending } = state.gm;
  // Kicked (revoked) players keep their history but leave the active table, so they
  // do not linger in the player list, the Table count or the recipient pickers.
  const players = (state.gm.players ?? []).filter((entry) => !entry.revoked);

  side.append(
    el('div', { class: 'card' }, [
      el('h2', { text: 'Host' }),
      el('p', { class: 'meta', text: `${host.campaignName} · ${host.sessionName}` }),
      el('p', { class: 'prose', text: host.url }),
      el('p', {}, [
        el('span', { text: 'Join code ' }),
        el('span', { class: 'pill accent', text: host.joinCode }),
      ]),
      el('img', { class: 'qr', src: host.qrUrl, alt: 'Scan to join the session' }),
    ]),
  );

  const pendingCard = el('div', { class: 'card' }, [
    el('h3', { text: `Waiting for you (${pending.length})` }),
  ]);

  if (!pending.length) {
    pendingCard.append(el('p', { class: 'muted', text: 'Nobody is waiting.' }));
  }

  for (const request of pending) {
    const linkSelect = el('select', {}, [
      el('option', { value: '', text: 'New player' }),
      ...players
        .filter((entry) => !entry.revoked)
        .map((entry) =>
          el('option', {
            value: entry.id,
            text: `Reconnect ${entry.realName}${entry.character ? ` (${entry.character.name})` : ''}`,
          }),
        ),
    ]);

    pendingCard.append(
      el('div', { class: 'item' }, [
        el('div', { class: 'badge-row' }, [
          el('strong', { text: request.realName }),
          pill(request.kind === 'join' ? 'Join' : 'New character'),
        ]),
        el('p', { class: 'meta', text: `${request.characterName} — ${request.race}` }),
        request.kind === 'join'
          ? el('label', { class: 'field' }, [
            el('span', { text: 'Approve as' }),
            linkSelect,
          ])
          : null,
        el('div', { class: 'row' }, [
          btn('Approve', () => handleRequest(request.id, true, Number(linkSelect.value) || null), { class: 'btn primary small' }),
          btn('Deny', () => handleRequest(request.id, false), { class: 'btn small' }),
        ]),
      ]),
    );
  }
  side.append(pendingCard);

  const playersCard = el('div', { class: 'card' }, [el('h3', { text: `Table (${players.length})` })]);
  if (!players.length) {
    playersCard.append(el('p', { class: 'muted', text: 'No players yet. Share the QR code.' }));
  }
  const catalog = state.gm.conditions ?? [];
  for (const player of players) {
    const afflicted = (player.conditionIds ?? [])
      .map((conditionId) => catalog.find((entry) => entry.id === conditionId))
      .filter(Boolean);

    playersCard.append(
      el('div', { class: 'item' }, [
        el('button', {
          class: 'player-row',
          type: 'button',
          title: 'Blessings and curses',
          onclick: () => openConditions(player.id),
        }, [
          el('span', { class: 'badge-row' }, [
            el('strong', { text: player.realName }),
            player.connected ? pill('online', 'accent') : pill('offline'),
            player.partyMuted ? pill('muted', 'danger') : null,
          ]),
          el('span', { class: 'meta', text: player.character ? `${player.character.name} — ${player.character.race}` : 'No active character' }),
        ]),
        afflicted.length
          ? el('div', { class: 'checks' }, afflicted.map((entry) => pill(entry.name, entry.kind === 'curse' ? 'danger' : 'accent')))
          : null,
        el('div', { class: 'row' }, [
          btn('Blessings & curses', () => openConditions(player.id), { class: 'btn small' }),
          btn(player.partyMuted ? 'Unmute' : 'Mute', async () => {
            await api.gm.mute(player.id, !player.partyMuted).catch((error) => toast(error.message));
            refreshGm();
            renderTab();
          }, { class: 'btn small' }),
          btn('Kick', async () => {
            if (window.confirm(`Remove ${player.realName} and revoke their devices?`)) {
              await api.gm.kick(player.id).catch((error) => toast(error.message));
              // Drop the kicked player locally so the list updates immediately.
              if (state.gm?.players) {
                state.gm.players = state.gm.players.filter((entry) => entry.id !== player.id);
              }
              refreshGm();
              renderTab();
            }
          }, { class: 'btn small danger' }),
        ]),
      ]),
    );
  }
  side.append(playersCard);
}

/** Tapping a player shows every blessing and curse on them, and lets the GM add or lift one. */
function openConditions(playerId) {
  let player = state.gm?.players.find((entry) => entry.id === playerId);
  if (!player) return;

  const overlay = el('div', { class: 'overlay', role: 'dialog', 'aria-modal': 'true' });
  const card = el('div', { class: 'dialog card' });
  const body = el('div');

  const close = () => {
    overlay.remove();
    document.removeEventListener('keydown', onKey);
  };

  const onKey = (event) => {
    if (event.key === 'Escape') close();
  };

  const paint = () => {
    clear(card);
    clear(body);

    const catalog = state.gm?.conditions ?? [];
    const active = new Set(player.conditionIds ?? []);

    card.append(
      el('div', { class: 'section-head' }, [
        el('h3', { text: player.character ? `${player.character.name} — ${player.realName}` : player.realName }),
        el('span', { class: 'meta', text: `${active.size} active` }),
      ]),
      el('p', { class: 'meta', text: 'Tap one to give it to this player; tap it again to lift it.' }),
    );

    if (!catalog.length) {
      body.append(el('p', { class: 'muted', text: 'No blessings or curses on the list yet. Add some in Setup.' }));
    }

    for (const kind of ['blessing', 'curse']) {
      const group = catalog.filter((entry) => entry.kind === kind);
      if (!group.length) continue;
      body.append(el('h4', { text: kind === 'blessing' ? 'Blessings' : 'Curses' }));
      const chips = el('div', { class: 'checks' });
      for (const entry of group) {
        const on = active.has(entry.id);
        chips.append(
          chip(entry.name, on, async () => {
            try {
              await api.gm.setCondition(player.id, entry.id, !on);
              state.gm = await api.gm.state();
              player = state.gm.players.find((entry2) => entry2.id === player.id) ?? player;
              updateSide();
              paint();
            } catch (error) {
              toast(error.message);
            }
          }),
        );
      }
      body.append(chips);
    }

    card.append(body, el('div', { class: 'row' }, [btn('Close', close, { class: 'btn' })]));
  };

  paint();
  overlay.append(card);
  overlay.addEventListener('click', (event) => {
    if (event.target === overlay) close();
  });
  document.addEventListener('keydown', onKey);
  document.body.append(overlay);
}

async function handleRequest(id, approve, linkPlayerId = null) {
  try {
    if (approve) await api.gm.approve(id, linkPlayerId);
    else await api.gm.deny(id);
  } catch (error) {
    toast(error.message);
  }
  await refreshGm();
  renderTab();
}

// ---------- live updates ----------

let socket = null;
let socketOpenedBefore = false;

function connectSocket() {
  const protocol = location.protocol === 'https:' ? 'wss' : 'ws';
  socket = new WebSocket(`${protocol}://${location.host}/ws`);

  // After a dropped connection, say what arrived while it was down. The first open is the
  // ordinary start, which enterApp has already primed.
  socket.addEventListener('open', () => {
    if (socketOpenedBefore) checkAlerts({ away: true });
    socketOpenedBefore = true;
  });

  socket.addEventListener('message', (event) => {
    let payload;
    try {
      payload = JSON.parse(event.data);
    } catch {
      return;
    }
    handleEvent(payload);
  });

  socket.addEventListener('close', () => {
    setTimeout(connectSocket, 2000 + Math.random() * 2000);
  });
}

async function handleEvent(event) {
  if (event.type === 'ready') return;

  // The GM cleared the table: this device is not at it any more, and the copy it kept
  // belongs to a session that just ended.
  if (event.type === 'table.reset') {
    await clearOfflineCache();
    location.replace('/');
    return;
  }

  if (event.type === 'access.revoked') {
    // Removed from the table: the cached messages and notes belong to the session that
    // just ended, so a borrowed phone does not keep reading them afterwards.
    await clearOfflineCache();
    location.replace('/');
    return;
  }

  if (event.type === 'theme.changed' || (event.scopes ?? []).includes('theme')) {
    try {
      state.info = await api.publicInfo();
      applyTheme(state.info.theme);
    } catch {
      /* ignore */
    }
  }

  if (event.type === 'players.changed' || event.type === 'requests.changed' || event.type === 'party.changed' || event.type === 'host.changed' || event.type === 'conditions.changed') {
    refreshGm();
  }

  // A player hears this when the GM approves their new character.
  if (event.type === 'players.changed' && !state.isGm) await refreshMe();

  if (event.type === 'races.changed') {
    try {
      state.info = await api.publicInfo();
    } catch {
      /* ignore */
    }
  }

  if (event.type === 'messages.changed') checkAlerts();

  const scopes = event.scopes ?? [];
  if (scopes.includes(state.tab) || event.type === 'players.changed' || event.type === 'party.changed') {
    renderTab();
  }
}

// The sticky section row changes height when the header wraps, and the panels start below it.
const appHead = document.querySelector('.app-head');
const syncHeadHeight = () => {
  document.documentElement.style.setProperty('--head-h', `${appHead.offsetHeight}px`);
};
new ResizeObserver(syncHeadHeight).observe(appHead);
syncHeadHeight();

// ---------- mobile drawers ----------

document.getElementById('menu-toggle').addEventListener('click', () => {
  document.getElementById('context').classList.toggle('open');
});

document.getElementById('side-toggle').addEventListener('click', () => {
  document.getElementById('side').classList.toggle('open');
});

document.addEventListener('tc:rerender', () => {
  renderTab();
});

// ---------- leave / offline ----------

async function leaveSession() {
  if (!window.confirm('Leave this session on this device? The saved offline copy is deleted too.')) return;
  try {
    await api.leave();
  } catch (error) {
    toast(error.message);
    return;
  }
  await clearOfflineCache();
  location.replace('/');
}

document.getElementById('leave-btn').addEventListener('click', leaveSession);

// ---------- stop hosting ----------

// Fire OS keeps its own quick settings, so the app's tile never shows there. The GM
// console offers the same stop in its top bar; the host offers it only when it can stop.
const stopHostBtn = document.getElementById('stop-host-btn');

function paintHostStop() {
  stopHostBtn.classList.toggle('hidden', !(state.isGm && state.gm?.host?.stoppable));
}

async function stopHosting() {
  const sure = window.confirm(
    'Stop hosting? Everyone at the table loses the connection until you start hosting again.',
  );
  if (!sure) return;

  stopHostBtn.disabled = true;
  stopHostBtn.textContent = 'Stopping…';
  try {
    await api.gm.stopHosting();
  } catch (error) {
    // The host can go away before its reply lands, so only a refusal is worth showing.
    if (error.status === 401 || error.status === 403) {
      toast(error.message);
      stopHostBtn.disabled = false;
      stopHostBtn.textContent = 'Stop hosting';
      return;
    }
  }
  showStopped();
}

function showStopped() {
  const overlay = el('div', { class: 'overlay', role: 'dialog', 'aria-modal': 'true' });
  const close = () => overlay.remove();
  overlay.append(
    el('div', { class: 'dialog card' }, [
      el('h2', { text: 'Hosting stopped' }),
      el('p', {
        class: 'prose',
        text: 'The table is offline now. Start hosting again from the Table Companion app when you are ready.',
      }),
      el('div', { class: 'row' }, [btn('Close', close, { class: 'btn' })]),
    ]),
  );
  overlay.addEventListener('click', (event) => {
    if (event.target === overlay) close();
  });
  document.body.append(overlay);
}

stopHostBtn.addEventListener('click', stopHosting);

// ---------- connection ----------

// The top bar says throughout whether this device can reach the host. The app's
// WebView mirrors it in its own bar through the same bridge as the chat alerts.
const linkStatus = document.getElementById('link-status');

function paintLink() {
  const online = !offline.active;
  linkStatus.textContent = online ? 'Connected' : 'Offline';
  linkStatus.classList.toggle('ok', online);
  linkStatus.classList.toggle('danger', !online);
  linkStatus.classList.remove('hidden');
  window.TableNative?.setConnected?.(online);
}

// ---------- alerts ----------

const alertsBtn = document.getElementById('alerts-btn');

function paintAlerts() {
  // No Notification API at all is a browser without notifications; the app's page has the
  // native bridge instead, so it always can.
  const unsupported = !alertsSupported();
  const blocked = !unsupported && alertsBlocked();
  const on = !unsupported && alertsEnabled();
  const app = Boolean(window.TableNative);

  alertsBtn.textContent = unsupported ? (mobileBrowser() ? 'Keep open' : 'No alerts') : blocked ? 'Alerts blocked' : 'Alerts';
  alertsBtn.setAttribute('aria-pressed', on ? 'true' : 'false');
  alertsBtn.classList.toggle('blocked', unsupported || blocked);
  alertsBtn.title = on
    ? 'Alerts are on for this device — tap to turn them off'
    : unsupported
      ? (mobileBrowser()
        ? 'Phone browsers pause this page when the screen locks. Keep it open: new messages show a badge, a banner and a buzz.'
        : 'This app cannot show notifications. Open the host address in a browser for chat alerts.')
      : blocked
        ? 'Notifications are blocked for this host in the browser. Allow them for this site, then reload.'
        : app
          ? 'Alert me about new messages while I am not looking at Messages'
          : 'Alert me about new messages while this tab is in the background';
}

alertsBtn.addEventListener('click', async () => {
  const result = await toggleAlerts();
  paintAlerts();
  if (result === 'on') {
    toast(window.TableNative
      ? 'Alerts on. New messages will pop up while you are not looking at Messages.'
      : 'Alerts on. New messages will pop up while this tab is in the background.');
  } else if (result === 'blocked') {
    toast('Notifications are blocked for this host. Allow them for this site in the browser (the bell in the address bar), then reload.');
  } else if (result === 'pending') {
    toast('The browser did not grant notifications. Look for the bell in the address bar and choose Allow, then tap Alerts again.');
  } else if (result === 'unsupported') {
    toast(mobileBrowser()
      ? 'Phone browsers cannot alert while this page is in the background. Keep it open: new messages show a badge, a banner and a buzz.'
      : 'This browser cannot show notifications.');
  } else {
    toast('Alerts off.');
  }
});

// A notification was clicked: bring the conversation itself to the front.
document.addEventListener('tc:open-messages', () => {
  if (state.tab !== 'messages') selectTab('messages');
});

// A banner's View button: the conversation the message belongs to, not just the tab.
document.addEventListener('tc:open-thread', (event) => {
  const thread = event.detail?.thread;
  if (thread) state.thread = thread;
  selectTab('messages');
});

// Back on the page: whatever conversation is open counts as read now.
document.addEventListener('visibilitychange', () => {
  if (!document.hidden && state.tab === 'messages') renderTab();
});

onOfflineChange((active) => {
  paintLink();
  if (active) return;
  // Back on the network: refresh the copies the phone keeps for the next drop.
  primeReference();
  renderTab();
});

if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    // Chromium blocks worker registration on a certificate it does not trust, which is the
    // normal case on a home network. offline.js keeps the last read pages either way.
    navigator.serviceWorker.register('/sw.js').catch(() => {});
  });
}

boot();
