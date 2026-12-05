/**
 * App-shell cache. Pages are network-first so an online table always sees the current build,
 * and every read falls back to the last saved copy when the host cannot be reached.
 * Bump the version when the shell file list changes.
 */

const SHELL = 'tc-shell-v7';
const DATA = 'tc-data-v1';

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
  '/js/views/mynotes.js',
  '/js/views/scriptora.js',
  '/js/views/books.js',
  '/js/views/bestiary.js',
  '/js/views/shops.js',
  '/js/views/dice.js',
  '/js/views/character.js',
  '/js/views/setup.js',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(SHELL)
      .then((cache) => cache.addAll(SHELL_FILES))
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

async function networkFirst(request, cacheName) {
  const cache = await caches.open(cacheName);
  try {
    const response = await fetch(request);
    if (response.ok) cache.put(request, response.clone());
    return response;
  } catch (error) {
    const saved = await cache.match(request);
    if (saved) return saved;
    throw error;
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

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') return;

  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/ws')) return;

  if (url.pathname.startsWith('/api/')) {
    // Read-only data: never hand back a stale answer while the host is answering.
    if (url.pathname === '/api/public' || url.pathname.startsWith('/api/qr')) return;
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
