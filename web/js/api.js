import { isBlocked, offline, recall, remember, setOffline } from './offline.js';

async function readBody(response) {
  const contentType = response.headers.get('content-type') || '';
  if (contentType.includes('application/json')) return response.json();
  if (contentType.startsWith('text/')) return response.text();
  return null;
}

async function request(method, path, body, options = {}) {
  const init = {
    method,
    credentials: 'same-origin',
    headers: Object.assign({}, options.headers),
  };

  if (body !== undefined && body !== null) {
    if (body instanceof Blob || body instanceof ArrayBuffer) {
      init.body = body;
      init.headers['Content-Type'] = 'application/octet-stream';
    } else {
      init.body = JSON.stringify(body);
      init.headers['Content-Type'] = 'application/json';
    }
  }

  // Tag every read with who is on this device, so the service worker keeps each person's
  // cached pages separate (no cross-person reads on a shared browser).
  init.headers['X-TC-Scope'] = offline.scope;

  if (method !== 'GET' && isBlocked()) {
    throw new Error('You are offline — this is read-only until the host is reachable again.');
  }

  let response;
  try {
    response = await fetch(path, init);
  } catch (error) {
    setOffline(true);
    if (method !== 'GET') {
      throw new Error('You are offline — that change was not saved. Try again when the host is reachable.');
    }
    const saved = recall(path);
    if (saved !== undefined) return saved;
    throw new Error('You are offline and this page has not been saved on this device yet.');
  }

  const payload = await readBody(response);

  if (!response.ok) {
    const message = (payload && payload.error) || response.statusText || 'Request failed';
    const error = new Error(message);
    error.status = response.status;
    throw error;
  }

  if (method === 'GET') {
    remember(path, payload);
    // The worker marks a copy it served from its cache, so the banner stays honest.
    setOffline(response.headers.get('X-TC-Offline') === '1');
  }

  return payload;
}

export const api = {
  publicInfo: () => request('GET', '/api/public'),
  me: () => request('GET', '/api/me'),
  leave: () => request('POST', '/api/leave'),

  // Asks the GM to approve a replacement character when this one dies.
  newCharacter: (body) => request('POST', '/api/me/new-character', body),

  join: (body) => request('POST', '/api/join/request', body),
  joinStatus: (token) => request('GET', '/api/join/status', undefined, { headers: { 'X-Join-Token': token } }),

  messages: () => request('GET', '/api/messages'),
  sendMessage: (body) => request('POST', '/api/messages', body),
  markRead: (id) => request('POST', `/api/messages/${id}/read`),

  notes: () => request('GET', '/api/notes'),
  journeys: () => request('GET', '/api/journeys'),
  journal: () => request('GET', '/api/me/journal'),
  createMyNote: (title, body) => request('POST', '/api/me/notes', { title, body, revision: 1 }),
  importJournal: (payload) => request('POST', '/api/me/journal/import', payload),
  saveMyNote: (note) => request('PUT', `/api/me/notes/${note.id}`, { title: note.title, body: note.body, revision: note.revision }),
  deleteMyNote: (id) => request('DELETE', `/api/me/notes/${id}`),

  scriptora: () => request('GET', '/api/scriptora'),
  books: () => request('GET', '/api/books'),
  studyBook: (body) => request('POST', '/api/books/study', body),
  bestiary: () => request('GET', '/api/bestiary'),
  shops: () => request('GET', '/api/shops'),

  rolls: () => request('GET', '/api/dice/rolls'),
  roll: (body) => request('POST', '/api/dice/roll', body),

  gm: {
    state: () => request('GET', '/api/gm/state'),
    approve: (id, linkPlayerId) =>
      request('POST', `/api/gm/requests/${id}/approve${linkPlayerId ? `?linkPlayerId=${linkPlayerId}` : ''}`),
    deny: (id) => request('POST', `/api/gm/requests/${id}/deny`),
    kick: (id) => request('POST', `/api/gm/players/${id}/kick`),
    mute: (id, muted) => request('POST', `/api/gm/players/${id}/mute`, { muted }),
    revokeDevice: (id) => request('POST', `/api/gm/devices/${id}/revoke`),
    retire: (id) => request('POST', `/api/gm/characters/${id}/retire`),
    pauseParty: (paused) => request('POST', '/api/gm/party-chat', { paused }),
    newJoinCode: () => request('POST', '/api/gm/join-code/regenerate'),
    revokeSessions: () => request('POST', '/api/gm/sessions/revoke'),

    conditions: () => request('GET', '/api/gm/conditions'),
    addCondition: (kind, name) => request('POST', '/api/gm/conditions', { kind, name }),
    removeCondition: (id) => request('DELETE', `/api/gm/conditions/${id}`),
    setCondition: (playerId, conditionId, active) =>
      request('POST', `/api/gm/players/${playerId}/conditions`, { conditionId, active }),

    messages: () => request('GET', '/api/gm/messages'),
    sendMessage: (body) => request('POST', '/api/gm/messages', body),

    notes: () => request('GET', '/api/gm/notes'),
    createNote: (body) => request('POST', '/api/gm/notes', body),
    updateNote: (id, body) => request('PUT', `/api/gm/notes/${id}`, body),
    deleteNote: (id) => request('DELETE', `/api/gm/notes/${id}`),

    journeys: () => request('GET', '/api/gm/journeys'),
    createJourney: (body) => request('POST', '/api/gm/journeys', body),
    updateJourney: (id, body) => request('PUT', `/api/gm/journeys/${id}`, body),
    deleteJourney: (id) => request('DELETE', `/api/gm/journeys/${id}`),
    addJourneyPart: (id, text) => request('POST', `/api/gm/journeys/${id}/parts`, { text }),
    setJourneyPartDone: (id, value) => request('POST', `/api/gm/journey-parts/${id}/done`, { value }),
    deleteJourneyPart: (id) => request('DELETE', `/api/gm/journey-parts/${id}`),

    scriptora: () => request('GET', '/api/gm/scriptora'),
    unlock: (body) => request('POST', '/api/gm/scriptora/unlock', body),
    revokeUnlock: (body) => request('POST', '/api/gm/scriptora/revoke', body),

    books: () => request('GET', '/api/gm/books'),
    unlockBook: (body) => request('POST', '/api/gm/books/unlock', body),
    revokeUnlockBook: (body) => request('POST', '/api/gm/books/revoke', body),

    bestiary: () => request('GET', '/api/gm/bestiary'),
    setBestiaryVisible: (id, visible) => request('POST', `/api/gm/bestiary/${id}/visible`, { visible }),

    towns: () => request('GET', '/api/gm/towns'),
    setTownVisited: (id, value) => request('POST', `/api/gm/towns/${id}/visited`, { value }),
    setShopHidden: (id, hidden) => request('POST', `/api/gm/shops/${id}/hidden`, { hidden }),
    setAvailability: (id, text) => request('POST', `/api/gm/items/${id}/availability`, { text }),
    moveCharacter: (id, townId) => request('POST', `/api/gm/characters/${id}/location`, { townId }),
    moveParty: (townId) => request('POST', '/api/gm/party/location', { townId }),

    addRace: (name) => request('POST', '/api/gm/races', { name }),
    removeRace: (id) => request('DELETE', `/api/gm/races/${id}`),

    theme: (theme) => request('POST', '/api/gm/theme', theme),

    importPreview: (kind, file) => request('POST', `/api/gm/import/preview?kind=${encodeURIComponent(kind)}`, file),
    importCommit: (kind, file) => request('POST', `/api/gm/import/commit?kind=${encodeURIComponent(kind)}`, file),

    saveSession: () => request('POST', '/api/gm/session/save'),
    clearTable: () => request('POST', '/api/gm/reset'),
    archive: () => request('POST', '/api/gm/archive'),
    purgeRevoked: () => request('POST', '/api/gm/players/purge-revoked'),
    stopHosting: () => request('POST', '/api/gm/host/stop'),
    roll: (body) => request('POST', '/api/gm/dice/roll', body),
    rolls: () => request('GET', '/api/gm/dice/rolls'),
  },
};
