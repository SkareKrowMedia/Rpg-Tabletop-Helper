/**
 * Chat cues. Two layers:
 *
 *  1. In-page cues work in every browser while the page is open: a badge on the Messages
 *     tab, a banner saying who a message is for, a buzz (Android browsers), an optional
 *     chime, the unread count in the page title, and a "while you were away" summary.
 *  2. System notifications, for chat that arrives while the page is in the background.
 *     These are off until the reader turns them on with the top bar button, because a
 *     browser permission prompt out of nowhere is rude. Phone browsers cannot show them
 *     for this host (see mobileBrowser), so there the in-page cues are what a player gets,
 *     and the page has to stay open. The Android app has a native bridge instead.
 *
 * Message kinds decide the loudness: a message to the whole party or to one person buzzes
 * (one pulse versus two); a GM message tagged "Secret" never buzzes, chimes or notifies,
 * and chat between players only moves the badge.
 */

import { api } from './api.js';
import { state, threadOf } from './state.js';
import { el, clear } from './ui.js';

const ENABLED_KEY = 'tc.alerts';
const SEEN_PREFIX = 'tc.alerts.seen';
const VIEWED_PREFIX = 'tc.viewed';

let scope = 'guest';
let checking = false;

/**
 * The Android app's page is a WebView, which cannot build the browser's notifications:
 * Chrome on Android only shows those made by a service worker, and one cannot register
 * against the host's self-signed certificate. The app hands the page a native bridge instead.
 */
function nativeAlerts() {
  const bridge = typeof window !== 'undefined' ? window.TableNative : null;
  return bridge && typeof bridge.notify === 'function' ? bridge : null;
}

/**
 * A phone or tablet browser. Chrome on Android only shows notifications built by a service
 * worker (which cannot register against the host's self-signed certificate), and Safari on
 * iOS only does for pages installed to the Home Screen. Neither can alert from the
 * background here, so those pages offer in-page cues only.
 */
export function mobileBrowser() {
  if (nativeAlerts()) return false;
  const agent = navigator.userAgent || '';
  return /Android|iPhone|iPad|iPod/i.test(agent)
    || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
}

export function alertsSupported() {
  return Boolean(nativeAlerts()) || (typeof Notification !== 'undefined' && !mobileBrowser());
}

export function alertsEnabled() {
  // In the app alerts start on: Android already asked for the system permission.
  if (nativeAlerts()) return localStorage.getItem(ENABLED_KEY) !== 'off';
  return alertsSupported() && Notification.permission === 'granted' && localStorage.getItem(ENABLED_KEY) === 'on';
}

/** The browser has already refused this host, so asking again would do nothing. */
export function alertsBlocked() {
  if (nativeAlerts()) return false;
  return alertsSupported() && Notification.permission === 'denied';
}

/** The offline copy is per person; so is the record of which messages have already been seen. */
export function setAlertScope(name) {
  scope = name || 'guest';
  markedRead.clear();
}

/**
 * Returns 'on', 'off', 'blocked' (the browser refuses this host), 'pending' (the prompt was
 * left unanswered, so nothing was granted) or 'unsupported'.
 */
export async function toggleAlerts() {
  if (!alertsSupported()) return 'unsupported';

  if (nativeAlerts()) {
    // The app already holds (or was refused) the system permission; there is no prompt to show.
    const wasOn = alertsEnabled();
    localStorage.setItem(ENABLED_KEY, wasOn ? 'off' : 'on');
    if (!wasOn) await primeAlerts();
    return wasOn ? 'off' : 'on';
  }

  if (alertsBlocked()) return 'blocked';

  if (alertsEnabled()) {
    localStorage.setItem(ENABLED_KEY, 'off');
    return 'off';
  }

  let permission = Notification.permission;
  if (permission === 'default') {
    try {
      permission = await Notification.requestPermission();
    } catch {
      permission = 'denied';
    }
  }
  if (permission !== 'granted') {
    localStorage.setItem(ENABLED_KEY, 'off');
    return permission === 'denied' ? 'blocked' : 'pending';
  }

  localStorage.setItem(ENABLED_KEY, 'on');
  // Start from what is already on screen, so switching alerts on does not replay history.
  await primeAlerts();
  return 'on';
}

/**
 * Records what is already on screen, so the first start on a device does not replay history.
 * Runs whether or not system alerts are on: the in-page cues need it too.
 */
export async function primeAlerts() {
  try {
    const list = await loadMessages();
    trackMessages(list);
    if (seenId() === null) saveSeen(newestId(list));
  } catch {
    // The host is unreachable; the first check after it returns primes the record.
  }
}

/**
 * Looks for messages that arrived since this device last saw any, and cues them.
 * `away` is set when the page comes back from the background or the socket reconnects: the
 * reader is already looking, so it summarizes instead of buzzing.
 */
export async function checkAlerts({ away = false } = {}) {
  if (checking) return;
  checking = true;
  try {
    const list = await loadMessages();
    trackMessages(list);
    const newest = newestId(list);
    const previous = seenId();
    saveSeen(newest);

    if (previous === null) return; // First run on this device: nothing is "new" yet.
    if (newest <= previous) return;

    const fresh = list.filter((message) => message.id > previous && !message.mine && addressedToMe(message));
    if (fresh.length) deliver(fresh, away);
  } catch {
    // Offline or signed out: there is nothing to cue, and the banner says so.
  } finally {
    checking = false;
  }
}

// ---------- unread ----------

let lastList = [];
const markedRead = new Set();

/** The GM has no per-message read state on the host, so the console remembers what it viewed. */
function viewedId() {
  const raw = localStorage.getItem(`${VIEWED_PREFIX}:${scope}`);
  const value = raw === null ? 0 : Number(raw);
  return Number.isFinite(value) ? value : 0;
}

/** The GM opened Messages: everything up to the newest message counts as read. */
export function noteViewed(list) {
  try {
    localStorage.setItem(`${VIEWED_PREFIX}:${scope}`, String(newestId(list)));
  } catch {
    // Storage blocked: the badge clears on the next load.
  }
  trackMessages(list);
}

/** A player's message was marked read on the host; the badge should not wait for the next fetch. */
export function markReadLocal(id) {
  markedRead.add(id);
}

/** Does this message ask for the reader's attention at all? Chat between others does not. */
function addressedToMe(message) {
  if (!state.isGm) return true;
  return message.audience === 'player_to_gm' || message.audience === 'player_to_party';
}

function isUnread(message) {
  if (message.mine || !addressedToMe(message)) return false;
  if (state.isGm) return message.id > viewedId();
  return !message.read && !markedRead.has(message.id);
}

const BASE_TITLE = typeof document !== 'undefined' ? document.title : 'Table Companion';

/** Keeps the Messages tab badge and the page title in step with what is unread. */
export function trackMessages(list) {
  lastList = Array.isArray(list) ? list : [];
  paintUnread();
}

/** How many of these messages are unread for the reader (used for the per-thread counts). */
export function countUnread(list) {
  return list.filter(isUnread).length;
}

function paintUnread() {
  const count = lastList.filter(isUnread).length;
  document.title = count ? `(${count}) ${BASE_TITLE}` : BASE_TITLE;
  const badge = document.querySelector('#tabs .tile[data-tab="messages"] .tile-badge');
  if (badge) {
    badge.textContent = count > 9 ? '9+' : String(count);
    badge.classList.toggle('hidden', count === 0);
  }
}

// ---------- messages ----------

async function loadMessages() {
  const list = state.isGm ? await api.gm.messages() : await api.messages();
  return Array.isArray(list) ? list : [];
}

function newestId(list) {
  return list.reduce((max, message) => (message.id > max ? message.id : max), 0);
}

function seenId() {
  const raw = localStorage.getItem(`${SEEN_PREFIX}:${scope}`);
  const value = raw === null ? Number.NaN : Number(raw);
  return Number.isFinite(value) ? value : null;
}

function saveSeen(id) {
  try {
    localStorage.setItem(`${SEEN_PREFIX}:${scope}`, String(id));
  } catch {
    // Storage blocked: cues still work for this page load.
  }
}

// ---------- how loud, and who it is for ----------

const PRIVATE_AUDIENCES = new Set(['gm_to_player', 'player_to_players', 'player_to_gm']);

/** 'secret' is silent, 'party' and 'private' buzz, 'chat' only moves the badge. */
function loudness(message) {
  if (message.kind === 'Secret') return 'secret';
  if (message.audience === 'gm_to_all') return 'party';
  if (PRIVATE_AUDIENCES.has(message.audience)) return 'private';
  return 'chat';
}

function audienceLabel(message) {
  switch (message.audience) {
    case 'gm_to_all':
      return 'GM → everyone';
    case 'gm_to_player':
      return message.recipientIds.length > 1 ? '🔒 GM → you and others' : '🔒 GM → you only';
    case 'player_to_gm':
      return '🔒 Private to the GM';
    case 'player_to_players':
      return '🔒 Private message';
    default:
      return 'Party chat';
  }
}

function senderOf(message) {
  if (message.fromGm) return 'Game Master';
  return [message.senderName, message.senderCharacter].filter(Boolean).join(' as ');
}

/** Whether the reader is already looking at the conversation this message belongs to. */
function looking(message) {
  if (document.hidden || state.tab !== 'messages') return false;
  if (state.isGm) return true;
  return threadOf(message, state.me?.playerId) === state.thread;
}

function preview(message) {
  return (message.body || '').replace(/\s+/g, ' ').trim().slice(0, 140);
}

function deliver(fresh, away) {
  const cueworthy = fresh.filter((message) => loudness(message) !== 'chat');

  // Banner: only for what the reader is not already looking at.
  const unseen = cueworthy.filter((message) => !looking(message));
  if (unseen.length) {
    const privateOnes = unseen.filter((message) => loudness(message) !== 'party');
    if (away || unseen.length > 2) {
      const lead = privateOnes[0] ?? unseen[unseen.length - 1];
      showBanner({
        label: `${unseen.length} new message${unseen.length === 1 ? '' : 's'}${away ? ' while you were away' : ''}`,
        detail: privateOnes.length ? `${privateOnes.length} private` : '',
        tone: privateOnes.length ? 'private' : 'party',
        thread: state.isGm ? null : threadOf(lead, state.me?.playerId),
      });
    } else {
      const latest = unseen[unseen.length - 1];
      showBanner({
        label: audienceLabel(latest),
        detail: `${senderOf(latest)}: ${preview(latest)}`,
        tone: loudness(latest) === 'party' ? 'party' : 'private',
        thread: state.isGm ? null : threadOf(latest, state.me?.playerId),
      });
    }
  }

  // Buzz and chime: private messages always, party messages only when not looking at them.
  // Nothing when the page just came back, and never for a Secret.
  if (!away) {
    const noisy = cueworthy.filter((message) => {
      const kind = loudness(message);
      return kind === 'private' || (kind === 'party' && !looking(message));
    });
    if (noisy.length) {
      const kind = noisy.some((message) => loudness(message) === 'private') ? 'private' : 'party';
      buzz(kind);
      chime(kind);
    }
  }

  // System notification (opt-in): only when the page is not in front, never for a Secret.
  if (!away && alertsEnabled() && (document.hidden || state.tab !== 'messages')) {
    systemNotify(fresh.filter((message) => loudness(message) !== 'secret'));
  }
}

function systemNotify(fresh) {
  if (!fresh.length) return;
  // The list is oldest first, so the last entry is the newest.
  const latest = fresh[fresh.length - 1];
  const sender = senderOf(latest);
  const anyPrivate = fresh.some((message) => loudness(message) === 'private');

  // A phone left face-up on a table shows its lock screen to everyone: private messages
  // say who they are from and nothing more.
  let title;
  let body;
  if (fresh.length === 1) {
    if (loudness(latest) === 'private') {
      title = latest.fromGm ? 'Private message from the GM' : `Private message from ${sender}`;
      body = 'Open Table Companion to read it.';
    } else {
      title = sender;
      body = preview(latest);
    }
  } else {
    title = `${fresh.length} new messages`;
    body = anyPrivate ? 'Including a private message.' : `${sender}: ${preview(latest)}`;
  }

  const bridge = nativeAlerts();
  if (bridge) {
    // The GM console on the hosting device already buzzes through the host service.
    if (state.isGm) return;
    try {
      bridge.notify(title, body);
    } catch {
      // The app refused; the next message tries again.
    }
    return;
  }

  try {
    const notification = new Notification(title, { body, tag: 'table-companion' });
    notification.onclick = () => {
      window.focus();
      document.dispatchEvent(new CustomEvent('tc:open-messages'));
      notification.close();
    };
  } catch {
    // Not every browser can build one from a page; the in-page cues already ran.
  }
}

// ---------- banner ----------

let bannerTimer = null;

function hideBanner() {
  const host = document.getElementById('msg-banner');
  if (host) host.className = 'msg-banner hidden';
  clearTimeout(bannerTimer);
}

function showBanner({ label, detail, tone, thread }) {
  const host = document.getElementById('msg-banner');
  if (!host) return;
  clear(host);
  host.className = `msg-banner ${tone}`;
  host.append(
    el('div', { class: 'msg-banner-text' }, [
      el('strong', { text: label }),
      detail ? el('span', { class: 'msg-banner-detail', text: detail }) : null,
    ]),
    el('button', {
      class: 'btn',
      type: 'button',
      text: 'View',
      onclick: () => {
        hideBanner();
        document.dispatchEvent(new CustomEvent('tc:open-thread', { detail: { thread } }));
      },
    }),
    el('button', { class: 'icon-btn', type: 'button', 'aria-label': 'Dismiss', text: '×', onclick: hideBanner }),
  );
  clearTimeout(bannerTimer);
  bannerTimer = setTimeout(hideBanner, 9000);
}

// ---------- buzz, chime, screen ----------

const CUE_PREFIX = 'tc.cue.';
const CUE_DEFAULTS = { buzz: true, chime: false, awake: false };

export function cuePref(name) {
  const raw = localStorage.getItem(CUE_PREFIX + name);
  return raw === null ? CUE_DEFAULTS[name] : raw === 'on';
}

/** Returns an error message when the device could not honour the change, otherwise ''. */
export async function setCuePref(name, value) {
  try {
    localStorage.setItem(CUE_PREFIX + name, value ? 'on' : 'off');
  } catch {
    // Storage blocked: the choice lasts until the page reloads.
  }
  if (name === 'awake') return (await applyWakeLock()) ? '' : 'This browser would not keep the screen on.';
  if (name === 'chime' && value) chime('private', true); // a preview, so the volume can be judged
  if (name === 'buzz' && value) buzz('private');
  return '';
}

/** One pulse for the party, two for a private message. Android browsers only. */
function buzz(kind) {
  if (!cuePref('buzz')) return;
  try {
    navigator.vibrate?.(kind === 'private' ? [120, 90, 120] : [180]);
  } catch {
    // No vibration here.
  }
}

let audio = null;

function audioContext() {
  if (audio) return audio;
  const Context = window.AudioContext || window.webkitAudioContext;
  if (!Context) return null;
  try {
    audio = new Context();
  } catch {
    audio = null;
  }
  return audio;
}

/** A short synthesized chime (no sound files): one soft note, or two higher ones for private. */
function chime(kind, force = false) {
  if (!force && !cuePref('chime')) return;
  const context = audioContext();
  if (!context) return;
  if (context.state === 'suspended') context.resume().catch(() => {});
  const starts = kind === 'private' ? [0, 0.2] : [0];
  for (const offset of starts) {
    const oscillator = context.createOscillator();
    const gain = context.createGain();
    const at = context.currentTime + offset;
    oscillator.type = 'sine';
    oscillator.frequency.value = kind === 'private' ? 988 : 740;
    gain.gain.setValueAtTime(0.0001, at);
    gain.gain.exponentialRampToValueAtTime(0.08, at + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, at + 0.17);
    oscillator.connect(gain);
    gain.connect(context.destination);
    oscillator.start(at);
    oscillator.stop(at + 0.2);
  }
}

export function wakeLockSupported() {
  return typeof navigator !== 'undefined' && 'wakeLock' in navigator;
}

let wakeLock = null;

/** Holds or drops the screen wake lock to match the setting. Returns whether it is as asked. */
export async function applyWakeLock() {
  const want = cuePref('awake') && wakeLockSupported();
  if (!want) {
    if (wakeLock) {
      wakeLock.release().catch(() => {});
      wakeLock = null;
    }
    return !cuePref('awake'); // Asked for, but unsupported: report the failure.
  }
  if (wakeLock || document.hidden) return true; // A hidden page loses it; the page returning asks again.
  try {
    wakeLock = await navigator.wakeLock.request('screen');
    wakeLock.addEventListener('release', () => { wakeLock = null; });
    return true;
  } catch {
    wakeLock = null;
    return false;
  }
}

let started = false;

/** Registers the page-level listeners once, after the reader has entered the app. */
export function initCues() {
  if (started) return;
  started = true;
  // Browsers keep audio locked until the reader has touched the page.
  document.addEventListener('pointerdown', () => {
    if (cuePref('chime')) audioContext()?.resume?.().catch?.(() => {});
  }, { passive: true });
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) return;
    applyWakeLock();
    checkAlerts({ away: true });
  });
  applyWakeLock();
}
