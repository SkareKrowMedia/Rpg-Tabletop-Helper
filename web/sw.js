/**
 * App-shell and reference cache. Pages and reads are network-first so an online table always
 * sees the current build or answer, and everything falls back to the last saved copy when the
 * host cannot be reached.
 *
 * Scriptora, the bestiary and the shops are warmed after sign-in, so a phone that loses Wi-Fi
 * keeps reading them instead of only showing the offline banner.
 * Bump the version when the shell file list changes.
 */

const SHELL = 'tc-shell-v20';
const DATA = 'tc-data-v3';

// The reference sections a phone should keep reading at a table with no Wi-Fi.
const REFERENCE = ['/api/scriptora', '/api/bestiary', '/api/shops'];
// Long enough for a slow home network, short enough that a phone with no Wi-Fi is not left
// waiting on a read it already has.
const REFERENCE_TIMEOUT = 4000;

// The cache is shared by every person who uses this browser, so each read is stored under
// a key that names who it was for. Without this, two players on one device could read each
// other's cached Scriptora/bestiary/shops while offline.
function scopeOf(request) {
  return (request.headers && request.headers.get('X-TC-Scope')) || 'guest';
}
function cacheKey(request) {
  const url = new URL(request.url);
  return `${url.origin}${url.pathname}?tc_scope=${encodeURIComponent(scopeOf(request))}`;
}

const SHELL_FILES = [
  '/',
  '/index.html',
  '/css/theme.css',
  '/css/app.css',
  '/js/app.js',
  '/js/api.js',
  '/js/offline.js',
  '/js/notify.js',
  '/js/state.js',
  '/js/ui.js',
  '/js/views/messages.js',
  '/js/views/notes.js',
  '/js/views/journeys.js',
  '/js/views/mynotes.js',
  '/js/views/character.js',
  '/js/views/scriptora.js',
  '/js/views/books.js',
  '/js/views/bestiary.js',
  '/js/views/shops.js',
  '/js/views/dice.js',
  '/js/dice3d.js',
  '/js/vendor/dice/three.min.js',
  '/js/vendor/dice/cannon.min.js',
  '/js/vendor/dice/teal.js',
  '/js/vendor/dice/dice.js',
  '/js/views/setup.js',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(SHELL)
      // One file at a time: an older host that is missing a newer file must not leave the
      // whole shell un-updated, which would keep serving the build before it.
      .then((cache) => Promise.all(SHELL_FILES.map((file) => cache.add(file).catch(() => {}))))
      .then(() => self.skipWaiting()),
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(keys.filter((key) => key !== SHELL && key !== DATA).map((key) => caches.delete(key))),
      )
      .then(() => self.clients.claim()),
  );
});

/** Marks a copy served from the cache, so the page can keep saying it is offline. */
function fromCache(response) {
  const headers = new Headers(response.headers);
  headers.set('X-TC-Offline', '1');
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers,
  });
}

async function networkFirst(request, cacheName) {
  const cache = await caches.open(cacheName);
  const key = cacheName === DATA ? cacheKey(request) : request;
  try {
    const response = await fetch(request);
    if (response.ok) cache.put(key, response.clone());
    return response;
  } catch (error) {
    const saved = await cache.match(key);
    if (saved) return fromCache(saved);
    throw error;
  }
}

/**
 * Reference data: ask the host, but never let a dead network hold the page hostage. After a
 * few seconds the last saved answer is shown instead.
 */
async function referenceFirst(request) {
  const cache = await caches.open(DATA);
  const key = cacheKey(request);
  const saved = await cache.match(key);

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REFERENCE_TIMEOUT);
  try {
    const response = await fetch(request, { signal: controller.signal });
    if (response.ok) cache.put(key, response.clone());
    return response;
  } catch (error) {
    if (saved) return fromCache(saved);
    throw error;
  } finally {
    clearTimeout(timer);
  }
}

async function cacheFirst(request, cacheName) {
  const cache = await caches.open(cacheName);
  const saved = await cache.match(request);
  if (saved) {
    // Refresh in the background for the next visit.
    fetch(request).then((response) => {
      if (response.ok) cache.put(request, response.clone());
    }).catch(() => {});
    return saved;
  }
  const response = await fetch(request);
  if (response.ok) cache.put(request, response.clone());
  return response;
}

/** Reads the reference sections so they are on this device before the Wi-Fi drops. */
async function warmReference(scope = 'guest') {
  let cache;
  try {
    cache = await caches.open(DATA);
  } catch {
    return;
  }
  await Promise.all(
    REFERENCE.map(async (path) => {
      try {
        // Absolute, so the saved copy is found again by the read that comes through fetch.
        const url = new URL(path, self.location.origin);
        const response = await fetch(new Request(url.href, { credentials: 'same-origin', cache: 'no-store', headers: { 'X-TC-Scope': scope } }));
        if (response.ok) await cache.put(`${url.origin}${url.pathname}?tc_scope=${encodeURIComponent(scope)}`, response.clone());
      } catch {
        // The host is away: keep whatever this device already saved.
      }
    }),
  );
}

self.addEventListener('message', (event) => {
  if (event.data && event.data.type === 'tc:warm-reference') {
    event.waitUntil(warmReference(event.data.scope));
  }
});

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') return;

  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/ws')) return;

  if (url.pathname.startsWith('/api/')) {
    // Never hand back a stale answer for these.
    if (url.pathname === '/api/public' || url.pathname.startsWith('/api/qr')) return;
    // Reference reading keeps working when the host is gone or slow.
    if (REFERENCE.includes(url.pathname)) {
      event.respondWith(referenceFirst(request));
      return;
    }
    // Read-only data: never hand back a stale answer while the host is answering.
    event.respondWith(networkFirst(request, DATA));
    return;
  }

  if (request.mode === 'navigate') {
    event.respondWith(
      (async () => {
        try {
          const response = await fetch(request);
          const cache = await caches.open(SHELL);
          cache.put('/', response.clone());
          return response;
        } catch (error) {
          const saved = await caches.match('/');
          if (saved) return saved;
          throw error;
        }
      })(),
    );
    return;
  }

  event.respondWith(cacheFirst(request, SHELL));
});
