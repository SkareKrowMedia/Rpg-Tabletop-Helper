import { api } from '../api.js';
import { el, clear, btn, chip, pill, empty, formatTime, toast } from '../ui.js';
import { state } from '../state.js';

export const id = 'notes';
export const label = 'Notes';
export const roles = ['player', 'gm'];

let editing = null;
let draft = { title: '', body: '', visibility: 'all', pinned: false, recipients: new Set() };
let notesCache = [];

export async function render() {
  notesCache = state.isGm ? await api.gm.notes() : await api.notes();
  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(state.isGm ? gmView(paint) : playerView());
  };
  paint();
  return container;
}

export async function context() {
  if (!state.isGm) {
    return el('p', { class: 'meta', text: 'Notes shared by the GM. Only they can edit these.' });
  }
  const menu = el('div');
  menu.append(
    btn('New note', () => {
      editing = 'new';
      draft = { title: '', body: '', visibility: 'all', pinned: false, recipients: new Set() };
      document.dispatchEvent(new CustomEvent('tc:rerender'));
    }),
  );
  return menu;
}

function playerView() {
  const wrapper = el('div');

  if (!notesCache.length) {
    wrapper.append(empty('The GM has not shared any notes yet.'));
    return wrapper;
  }

  for (const note of notesCache) {
    wrapper.append(
      el('article', { class: 'card' }, [
        el('div', { class: 'badge-row' }, [
          el('h3', { text: note.title }),
          note.pinned ? pill('pinned', 'accent') : null,
          note.visibility === 'selected' ? pill('for you') : null,
        ]),
        el('p', { class: 'prose', text: note.body }),
        el('p', { class: 'meta', text: `Updated ${formatTime(note.updatedAt)}` }),
      ]),
    );
  }
  return wrapper;
}

function gmView(paint) {
  const wrapper = el('div');
  wrapper.append(
    el('div', { class: 'row' }, [
      btn('New note', () => {
        editing = 'new';
        draft = { title: '', body: '', visibility: 'all', pinned: false, recipients: new Set() };
        paint();
      }, { class: 'btn primary small shrink' }),
    ]),
  );

  if (editing === 'new') wrapper.append(editor(paint, null));
  else if (editing) {
    const existing = notesCache.find((note) => note.id === Number(editing));
    if (existing) wrapper.append(editor(paint, existing));
  }

  if (!notesCache.length) wrapper.append(empty('No notes yet. Write the first one for this session.'));

  for (const note of notesCache) {
    wrapper.append(
      el('article', { class: 'card' }, [
        el('div', { class: 'badge-row' }, [
          el('h3', { text: note.title }),
          note.pinned ? pill('pinned', 'accent') : null,
          note.visibility === 'all' ? pill('everyone') : note.visibility === 'gm' ? pill('GM only', 'danger') : pill('selected'),
        ]),
        el('p', { class: 'prose', text: note.body }),
        el('div', { class: 'row' }, [
          btn('Edit', () => {
            editing = String(note.id);
            draft = {
              title: note.title,
              body: note.body,
              visibility: note.visibility,
              pinned: note.pinned,
              recipients: new Set(note.recipientIds),
            };
            paint();
          }, { class: 'btn small' }),
          btn('Delete', async () => {
            if (!window.confirm('Delete this note?')) return;
            await api.gm.deleteNote(note.id).catch((error) => toast(error.message));
            notesCache = await api.gm.notes();
            paint();
          }, { class: 'btn small danger' }),
        ]),
      ]),
    );
  }

  return wrapper;
}

function editor(paint, note) {
  const players = state.gm?.players.filter((player) => !player.revoked) ?? [];
  const wrap = el('div', { class: 'card' });

  const targets = el('div', { class: 'checks' });
  const paintTargets = () => {
    clear(targets);
    if (draft.visibility !== 'selected') return;
    for (const player of players) {
      targets.append(
        chip(
          player.character ? `${player.character.name} (${player.realName})` : player.realName,
          draft.recipients.has(player.id),
          () => {
            if (draft.recipients.has(player.id)) draft.recipients.delete(player.id);
            else draft.recipients.add(player.id);
            paintTargets();
          },
        ),
      );
    }
  };
  paintTargets();

  const visibility = el('select', {
    onchange: (event) => {
      draft.visibility = event.target.value;
      paintTargets();
    },
  }, [
    el('option', { value: 'all', text: 'Everyone', selected: draft.visibility === 'all' }),
    el('option', { value: 'selected', text: 'Selected players', selected: draft.visibility === 'selected' }),
    el('option', { value: 'gm', text: 'GM only', selected: draft.visibility === 'gm' }),
  ]);

  const save = async () => {
    const payload = {
      title: draft.title.trim() || 'Untitled note',
      body: draft.body,
      visibility: draft.visibility,
      recipientIds: [...draft.recipients],
      pinned: draft.pinned,
    };
    try {
      if (note) await api.gm.updateNote(note.id, payload);
      else await api.gm.createNote(payload);
      editing = null;
      notesCache = await api.gm.notes();
      paint();
    } catch (error) {
      toast(error.message);
    }
  };

  wrap.append(
    el('h3', { text: note ? 'Edit note' : 'New note' }),
    el('label', { class: 'field' }, [
      el('span', { text: 'Title' }),
      el('input', {
        value: draft.title,
        maxlength: 120,
        oninput: (event) => { draft.title = event.target.value; },
      }),
    ]),
    el('label', { class: 'field' }, [
      el('span', { text: 'Note' }),
      el('textarea', {
        rows: 6,
        value: draft.body,
        oninput: (event) => { draft.body = event.target.value; },
      }),
    ]),
    el('div', { class: 'row' }, [
      el('label', { class: 'field' }, [el('span', { text: 'Visible to' }), visibility]),
    ]),
    targets,
    el('label', { class: 'chip' }, [
      el('input', {
        type: 'checkbox',
        checked: draft.pinned,
        style: 'width:auto;min-height:auto',
        onchange: (event) => { draft.pinned = event.target.checked; },
      }),
      el('span', { text: 'Pin to the top' }),
    ]),
    el('div', { class: 'row' }, [
      btn('Save note', save, { class: 'btn primary' }),
      btn('Cancel', () => { editing = null; paint(); }),
    ]),
  );

  return wrap;
}
