import { api } from '../api.js';
import { el, clear, btn, empty, pill, field, toast } from '../ui.js';
import { state } from '../state.js';

export const id = 'journeys';
export const label = 'Journeys';
export const roles = ['player', 'gm'];

let entries = [];
let editing = null;
let draft = { title: '', goal: '', reward: '' };
const partDrafts = {};

export async function render() {
  entries = await reloadEntries();
  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(view(paint));
  };
  paint();
  return container;
}

export async function context() {
  if (!state.isGm) {
    return el('p', { class: 'meta', text: 'Goals the GM has posted for the party. The GM ticks a part when the party finishes it.' });
  }
  const menu = el('div');
  menu.append(
    btn('New journey', () => {
      editing = 'new';
      draft = { title: '', goal: '', reward: '' };
      document.dispatchEvent(new CustomEvent('tc:rerender'));
    }),
    el('p', {
      class: 'meta',
      text: 'A journey has a goal and may have parts (sub-quests). Tick a part when the party finishes it. Players see the whole list and how far they have got. The reward line is optional.',
    }),
  );
  return menu;
}

async function reloadEntries() {
  return state.isGm ? api.gm.journeys() : api.journeys();
}

async function reload(paint) {
  entries = await reloadEntries();
  paint();
}

function view(paint) {
  const wrapper = el('div');

  if (state.isGm) {
    wrapper.append(
      el('div', { class: 'row' }, [
        btn('New journey', () => openEditor(null, paint), { class: 'btn primary small shrink' }),
      ]),
    );
    if (editing === 'new') {
      wrapper.append(editor(paint, null));
    } else if (editing) {
      const existing = entries.find((journey) => journey.id === Number(editing));
      if (existing) wrapper.append(editor(paint, existing));
    }
  }

  if (!entries.length) {
    wrapper.append(empty(state.isGm
      ? 'No journeys yet. Add the first goal for the party.'
      : 'The GM has not posted a journey yet.'));
    return wrapper;
  }

  for (const journey of entries) wrapper.append(card(journey, paint));
  return wrapper;
}

function card(journey, paint) {
  const total = journey.parts.length;
  const done = journey.parts.filter((part) => part.done).length;
  const complete = total > 0 && done === total;
  const box = el('article', { class: 'card' });

  box.append(
    el('div', { class: 'badge-row' }, [
      el('h3', { text: journey.title }),
      complete ? pill('complete', 'accent') : null,
      total ? el('span', { class: 'meta', text: `${done} of ${total} ${total === 1 ? 'part' : 'parts'} done` }) : null,
    ]),
    el('p', { class: 'meta', text: 'Goal' }),
    el('p', { class: 'prose', text: journey.goal }),
  );

  if (total) {
    const list = el('div', { class: 'journey-parts' });
    for (const part of journey.parts) list.append(partRow(part, paint));
    box.append(list);
  } else {
    box.append(el('p', {
      class: 'meta',
      text: state.isGm ? 'No parts yet. Add the first step below.' : 'The GM has not listed the parts of this journey yet.',
    }));
  }

  if (journey.reward) {
    box.append(
      el('p', { class: 'journey-reward' }, [
        el('strong', { text: 'Reward: ' }),
        el('span', { text: journey.reward }),
      ]),
    );
  }

  if (state.isGm) {
    box.append(
      partAdder(journey, paint),
      el('div', { class: 'row' }, [
        btn('Edit', () => openEditor(journey, paint), { class: 'btn small shrink' }),
        btn('Delete', async () => {
          if (!window.confirm(`Delete the journey "${journey.title}" and all its parts?`)) return;
          try {
            await api.gm.deleteJourney(journey.id);
            if (Number(editing) === journey.id) editing = null;
            await reload(paint);
          } catch (error) {
            toast(error.message);
          }
        }, { class: 'btn small danger shrink' }),
      ]),
    );
  }

  return box;
}

/** One part of a journey: the GM ticks the box; players read it as a ticked or empty box. */
function partRow(part, paint) {
  const row = el('div', { class: `journey-part${part.done ? ' done' : ''}` });
  row.append(
    el('input', {
      type: 'checkbox',
      checked: part.done,
      disabled: !state.isGm,
      'aria-label': part.text,
      onchange: async (event) => {
        if (!state.isGm) return;
        try {
          await api.gm.setJourneyPartDone(part.id, event.target.checked);
          await reload(paint);
        } catch (error) {
          event.target.checked = !event.target.checked;
          toast(error.message);
        }
      },
    }),
    el('span', { class: 'journey-part-text', text: part.text }),
  );
  if (state.isGm) {
    row.append(
      btn('Remove', async () => {
        try {
          await api.gm.deleteJourneyPart(part.id);
          await reload(paint);
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn small shrink' }),
    );
  }
  return row;
}

function partAdder(journey, paint) {
  const submit = async () => {
    const text = input.value.trim();
    if (!text) return;
    try {
      await api.gm.addJourneyPart(journey.id, text);
      partDrafts[journey.id] = '';
      await reload(paint);
    } catch (error) {
      toast(error.message);
    }
  };

  const input = el('input', {
    type: 'text',
    maxlength: 160,
    placeholder: 'Add a part (sub-quest)…',
    value: partDrafts[journey.id] ?? '',
    oninput: (event) => { partDrafts[journey.id] = event.target.value; },
    onkeydown: (event) => {
      if (event.key === 'Enter') {
        event.preventDefault();
        submit();
      }
    },
  });

  return el('div', { class: 'row' }, [
    input,
    btn('Add part', submit, { class: 'btn small shrink' }),
  ]);
}

function openEditor(journey, paint) {
  editing = journey ? String(journey.id) : 'new';
  draft = journey
    ? { title: journey.title, goal: journey.goal, reward: journey.reward || '' }
    : { title: '', goal: '', reward: '' };
  paint();
}

function editor(paint, journey) {
  const wrap = el('div', { class: 'card' });

  const save = async () => {
    const payload = {
      title: draft.title.trim(),
      goal: draft.goal.trim(),
      reward: draft.reward.trim(),
    };
    if (!payload.title) {
      toast('Give the journey a title.');
      return;
    }
    if (!payload.goal) {
      toast('Give the journey a goal. The party needs to know where it leads.');
      return;
    }
    try {
      if (journey) await api.gm.updateJourney(journey.id, payload);
      else await api.gm.createJourney(payload);
      editing = null;
      await reload(paint);
    } catch (error) {
      toast(error.message);
    }
  };

  wrap.append(
    el('h3', { text: journey ? 'Edit journey' : 'New journey' }),
    field('Title', el('input', {
      value: draft.title,
      maxlength: 120,
      placeholder: 'For example: Find the Sunken Crown',
      oninput: (event) => { draft.title = event.target.value; },
    })),
    field('Goal', el('textarea', {
      rows: 3,
      value: draft.goal,
      maxlength: 1000,
      placeholder: 'Where the party must go, and what they must do there.',
      oninput: (event) => { draft.goal = event.target.value; },
    })),
    field('Reward (optional)', el('input', {
      value: draft.reward,
      maxlength: 300,
      placeholder: 'For example: 200 XP and the silver key',
      oninput: (event) => { draft.reward = event.target.value; },
    })),
    el('div', { class: 'row' }, [
      btn(journey ? 'Save journey' : 'Add journey', save, { class: 'btn primary shrink' }),
      btn('Cancel', () => { editing = null; paint(); }, { class: 'btn shrink' }),
    ]),
  );

  return wrap;
}
