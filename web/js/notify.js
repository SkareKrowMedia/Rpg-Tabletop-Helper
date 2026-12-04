/**
 * Browser notifications for chat that arrives while the table page is in the background.
 *
 * Alerts are off until the reader turns them on with the top bar button, because a browser
 * permission prompt out of nowhere is rude. The host's self-signed certificate does not stand
 * in the way (a page whose certificate warning was clicked through is still a secure context);
 * what does block them is the browser having refused the permission, which the button shows.
 */

import { api } from './api.js';
import { state } from './state.js';

const ENABLED_KEY = 'tc.alerts';
const SEEN_PREFIX = 'tc.alerts.seen';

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

export function alertsSupported() {
  return Boolean(nativeAlerts()) || typeof Notification !== 'undefined';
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

export async function primeAlerts() {
  if (!alertsEnabled()) return;
  try {
    saveSeen(newestId(await loadMessages()));
  } catch {
    // The host is unreachable; the first check after it returns primes the record.
  }
}

export async function checkAlerts() {
  if (!alertsEnabled() || checking) return;
  checking = true;
  try {
    const list = await loadMessages();
    const newest = newestId(list);
    const previous = seenId();
    saveSeen(newest);

    if (previous === null) return; // First run on this device: nothing is "new" yet.
    // Not looking at the messages: hidden page, or another tab in the app's own page.
    if (!document.hidden && state.tab === 'messages') return;
    if (newest <= previous) return;

    const fresh = list.filter((message) => message.id > previous && !message.mine);
    if (fresh.length) notify(fresh);
  } catch {
    // Offline or signed out: there is nothing to alert about, and the banner says so.
  } finally {
    checking = false;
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
    // Storage blocked: alerts still work for this page load.
  }
}

function notify(fresh) {
  // The list is oldest first, so the last entry is the newest.
  const latest = fresh[fresh.length - 1];
  const sender = latest.fromGm
    ? 'Game Master'
    : [latest.senderName, latest.senderCharacter].filter(Boolean).join(' as ');
  const preview = (latest.body || '').replace(/\s+/g, ' ').trim().slice(0, 140);
  const title = fresh.length === 1 ? sender : `${fresh.length} new messages`;
  const body = fresh.length === 1 ? preview : `${sender}: ${preview}`;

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
    // Chrome on Android only shows notifications built by a service worker, and the service
    // worker cannot register without a trusted certificate: the app posts its own instead.
  }
}
