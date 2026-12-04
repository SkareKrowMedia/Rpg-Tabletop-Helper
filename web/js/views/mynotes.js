import { api } from '../api.js';
import { el, clear, btn, empty, formatTime, pill, toast } from '../ui.js';

export const id = 'mynotes';
export const label = 'My Notes';
export const roles = ['player'];

/** The shelf: current campaign first, closed campaigns underneath. */
let volumes = [];
let expanded = new Set();
let selectedId = null;
let saveTimer = null;
let saveState = '';

export async function render() {
  volumes = await api.journal();
  if (selectedId && !findEntry(selectedId)) selectedId = null;

  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(view(paint));
  };
  paint();
  return container;
}

export async function context() {
  const file = el('input', { type: 'file', accept: 'application/json,.json', class: 'hidden' });
  file.addEventListener('change', async () => {
    const chosen = file.files?.[0];
    if (!chosen) return;
    try {
      const payload = JSON.parse(await chosen.text());
      const result = await api.importJournal(payload);
      toast(result.message || 'Backup restored.');
      document.dispatchEvent(new CustomEvent('tc:rerender'));
    } catch (error) {
      toast(error.message || 'That file could not be read.');
    } finally {
      file.value = '';
    }
  });

  return el('div', { class: 'stack' }, [
    btn('New entry', newEntry, { class: 'btn primary' }),
    el('a', { class: 'btn', href: '/api/me/notes/export', text: 'Export Markdown' }),
    el('a', { class: 'btn', href: '/api/me/journal/backup', text: 'Download backup' }),
    btn('Restore backup', () => file.click()),
    file,
    el('p', {
      class: 'meta',
      text: 'Private to you — the GM cannot read this. A backup file is how the shelf moves to another host.',
    }),
  ]);
}

async function newEntry() {
  try {
    const created = await api.createMyNote('New entry', '');
    volumes = await api.journal();
    selectedId = created.id;
    saveState = '';
    document.dispatchEvent(new CustomEvent('tc:rerender'));
  } catch (error) {
    toast(error.message);
  }
}

function findEntry(entryId) {
  for (const volume of volumes) {
    const entry = volume.entries.find((row) => row.id === entryId);
    if (entry) return { volume, entry };
  }
  return null;
}

function view(paint) {
  const wrapper = el('div');
  const current = volumes.find((volume) => !volume.closedAt);
  const closed = volumes.filter((volume) => volume.closedAt);

  if (!current && !closed.length) {
    wrapper.append(empty('Your shelf is empty. "New entry" opens the first volume.'));
    return wrapper;
  }

  if (current) {
    wrapper.append(
      el('section', { class: 'card volume' }, [
        el('div', { class: 'volume-head' }, [
          el('h3', { text: volumeTitle(current) }),
          pill('current', 'accent'),
        ]),
        el('p', { class: 'meta', text: volumeSummary(current) }),
        entryList(current, paint),
      ]),
    );
  }

  if (closed.length) {
    const shelf = el('section', { class: 'card' }, [el('h3', { text: 'Earlier volumes' })]);
    for (const volume of closed) shelf.append(closedVolume(volume, paint));
    wrapper.append(shelf);
  }

  const editor = editorCard(paint);
  if (editor) wrapper.append(editor);
  return wrapper;
}

function closedVolume(volume, paint) {
  const open = expanded.has(volume.id);
  const block = el('div', { class: 'volume closed' });

  block.append(
    el(
      'button',
      {
        type: 'button',
        class: 'volume-toggle',
        'aria-expanded': open ? 'true' : 'false',
        onclick: () => {
          if (open) expanded.delete(volume.id);
          else expanded.add(volume.id);
          paint();
        },
      },
      [
        el('span', { class: 'volume-lines' }, [
          el('span', { class: 'entry-title-row' }, [
            el('span', { class: 'entry-title', text: volumeTitle(volume) }),
            volume.imported ? pill('restored', 'accent') : null,
          ]),
          el('span', { class: 'meta', text: volumeSummary(volume) }),
        ]),
        el('span', { class: 'meta', text: open ? 'Hide' : 'Open' }),
      ],
    ),
  );

  if (open) block.append(entryList(volume, paint));
  return block;
}

function entryList(volume, paint) {
  if (!volume.entries.length) return empty('No entries in this volume yet.');

  const list = el('div', { class: 'entry-list' });
  for (const entry of volume.entries) {
    list.append(
      el(
        'button',
        {
          type: 'button',
          class: 'entry',
          dataset: { entryId: String(entry.id) },
          'aria-current': entry.id === selectedId ? 'true' : 'false',
          onclick: () => {
            selectedId = entry.id;
            saveState = '';
            paint();
          },
        },
        [
          el('span', { class: 'entry-title', text: entry.title || 'Untitled' }),
          el('span', { class: 'meta', text: formatTime(entry.updatedAt) }),
        ],
      ),
    );
  }
  return list;
}

function editorCard(paint) {
  const found = selectedId ? findEntry(selectedId) : null;
  if (!found) return null;
  const { volume, entry } = found;

  const titleInput = el('input', {
    value: entry.title,
    maxlength: 120,
    oninput: (event) => {
      const value = event.target.value;
      schedule(() => {
        entry.title = value;
        const row = document.querySelector(`.entry[data-entry-id="${entry.id}"] .entry-title`);
        if (row) row.textContent = value || 'Untitled';
      });
    },
  });

  const bodyInput = el('textarea', {
    rows: 12,
    value: entry.body,
    oninput: (event) => schedule(() => {
      entry.body = event.target.value;
    }),
  });

  return el('section', { class: 'card' }, [
    el('div', { class: 'volume-head' }, [el('h3', { text: 'Entry' }), pill(volumeTitle(volume))]),
    el('label', { class: 'field' }, [el('span', { text: 'Title' }), titleInput]),
    el('label', { class: 'field' }, [el('span', { text: 'Entry' }), bodyInput]),
    el('div', { class: 'row' }, [
      el('span', { class: 'meta', text: saveState || `Saved ${formatTime(entry.updatedAt)}` }),
      btn(
        'Delete',
        async () => {
          if (!window.confirm('Delete this entry?')) return;
          try {
            await api.deleteMyNote(entry.id);
            selectedId = null;
            volumes = await api.journal();
            document.dispatchEvent(new CustomEvent('tc:rerender'));
          } catch (error) {
            toast(error.message);
          }
        },
        { class: 'btn small danger shrink' },
      ),
    ]),
  ]);
}

function volumeTitle(volume) {
  return `Volume ${volume.number} — ${volume.campaignName}`;
}

function volumeSummary(volume) {
  const parts = [];
  if (volume.characterName) parts.push(volume.characterName);
  parts.push(volume.closedAt ? `closed ${formatTime(volume.closedAt)}` : `opened ${formatTime(volume.openedAt)}`);
  parts.push(`${volume.entries.length} ${volume.entries.length === 1 ? 'entry' : 'entries'}`);
  return parts.join(' · ');
}

function schedule(mutate) {
  mutate();
  saveState = 'Saving…';
  clearTimeout(saveTimer);
  saveTimer = setTimeout(persist, 800);
}

async function persist() {
  const found = selectedId ? findEntry(selectedId) : null;
  if (!found) return;
  const { entry } = found;
  try {
    const saved = await api.saveMyNote(entry);
    entry.revision = saved.revision;
    entry.updatedAt = saved.updatedAt;
    saveState = 'Saved';
  } catch (error) {
    if (error.status === 409) {
      toast('This entry changed elsewhere. Reloading the latest version.');
      volumes = await api.journal();
      document.dispatchEvent(new CustomEvent('tc:rerender'));
      return;
    }
    toast(error.message);
    saveState = 'Not saved';
  }
}
