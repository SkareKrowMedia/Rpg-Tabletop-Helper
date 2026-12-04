/**
 * Read-only offline copy of what this device last read.
 *
 * The app shell is normally cached by sw.js, but Chromium refuses to register a service
 * worker on a page whose certificate it does not trust, which is exactly how a home-network
 * table runs. So the last successful answer for every read is also kept here, scoped to the
 * person using the device, and served back while the host is unreachable. Nothing is ever
 * written to the host from this copy: api.js rejects every change request while offline.
 */

const STORE_KEY = 'tc.offline.v1';
// The last person this device signed in as, so a phone can reopen its material when
// the app starts while the host is away.
const ME_KEY = 'tc.me.v1';
const PROBE_MILLIS = 5000;

export const offline = { active: false, scope: 'guest' };

const listeners = new Set();

export function setScope(scope) {
  offline.scope = scope;
}

export function onOfflineChange(listener) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function allData() {
  try {
    const raw = localStorage.getItem(STORE_KEY);
    const parsed = raw ? JSON.parse(raw) : null;
    return parsed && typeof parsed === 'object' ? parsed : {};
  } catch {
    return {};
  }
}

function scopeData(data, create) {
  const current = data[offline.scope];
  if (current && typeof current === 'object') return current;
  if (!create) return null;
  const fresh = {};
  data[offline.scope] = fresh;
  return fresh;
}

/** Keeps the newest answer for one read so it can be shown when the host is gone. */
export function remember(path, payload) {
  if (payload === undefined) return;
  const data = allData();
  scopeData(data, true)[path] = { at: Date.now(), payload };
  try {
    localStorage.setItem(STORE_KEY, JSON.stringify(data));
  } catch {
    // Storage full or blocked: the app keeps working, just without the offline copy.
  }
}

/** The saved answer for a read, or undefined when this device has never loaded it. */
export function recall(path) {
  const data = allData();
  const scoped = scopeData(data, false);
  if (scoped && scoped[path]) return scoped[path].payload;
  // The join screen and campaign name were read before anyone signed in.
  const shared = data.guest;
  return shared && shared[path] ? shared[path].payload : undefined;
}

let probe = null;

function startProbe() {
  if (probe) return;
  probe = setInterval(async () => {
    try {
      const response = await fetch('/api/public', { cache: 'no-store' });
      if (response.ok) setOffline(false);
    } catch {
      // Still away from the host.
    }
  }, PROBE_MILLIS);
}

function stopProbe() {
  clearInterval(probe);
  probe = null;
}

export function setOffline(active) {
  if (offline.active === active) return;
  offline.active = active;

  const banner = document.getElementById('offline-banner');
  if (banner) banner.classList.toggle('hidden', !active);
  document.body.classList.toggle('offline', active);

  if (active) startProbe();
  else stopProbe();

  for (const listener of listeners) listener(active);
}

export function isBlocked() {
  return offline.active;
}

/** Keeps who this device was, for the offline start after the app was closed. */
export function rememberMe(me) {
  if (!me || !me.playerId) return;
  try {
    localStorage.setItem(ME_KEY, JSON.stringify(me));
  } catch {
    // Storage full or blocked: the app still works, it just cannot reopen offline.
  }
}

export function cachedMe() {
  try {
    const raw = localStorage.getItem(ME_KEY);
    const parsed = raw ? JSON.parse(raw) : null;
    return parsed && parsed.playerId ? parsed : null;
  } catch {
    return null;
  }
}

/** Leave session: the offline copy belongs to this person on this device only. */
export async function clearOfflineCache() {
  try {
    localStorage.removeItem(STORE_KEY);
    localStorage.removeItem(ME_KEY);
    localStorage.removeItem('tc.joinToken');
  } catch {
    // Nothing to clear.
  }
  try {
    if (window.caches) {
      const keys = await caches.keys();
      await Promise.all(keys.map((key) => caches.delete(key)));
    }
  } catch {
    // Cache storage unavailable; the localStorage copy is already gone.
  }
  try {
    // The worker serves what it cached to whoever holds this browser, so a phone that is
    // no longer at the table must not keep one running either.
    const registrations = await navigator.serviceWorker?.getRegistrations?.();
    await Promise.all((registrations ?? []).map((registration) => registration.unregister()));
  } catch {
    // No service worker in this browser, or it is already gone.
  }
}

if (typeof window !== 'undefined') {
  window.addEventListener('offline', () => setOffline(true));
  window.addEventListener('online', () => {
    fetch('/api/public', { cache: 'no-store' }).then((response) => {
      if (response.ok) setOffline(false);
    }).catch(() => {});
  });
}
