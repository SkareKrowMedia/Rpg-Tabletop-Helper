import { api } from '../api.js';
import { el, clear, btn, chip, pill, empty, toast } from '../ui.js';
import { state } from '../state.js';

export const id = 'bestiary';
export const label = 'Bestiary';
export const roles = ['player', 'gm'];

let entries = [];

export async function render() {
  entries = state.isGm ? await api.gm.bestiary() : await api.bestiary();
  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(view(paint));
  };
  paint();
  return container;
}

export async function context() {
  return el('p', { class: 'meta', text: state.isGm
    ? 'Reveal a monster to put it in the players\u2019 bestiary. Stubs stay hidden until they have stats.'
    : 'Monsters the GM has revealed so far.' });
}

function view(paint) {
  const wrapper = el('div');
  wrapper.append(el('p', { class: 'meta', text: `${entries.length} entries` }));

  if (!entries.length) {
    wrapper.append(empty(state.isGm
      ? 'No monsters yet. Import the bestiary CSV from Setup.'
      : 'The GM has not revealed any monsters yet.'));
    return wrapper;
  }

  const search = el('input', {
    type: 'search',
    placeholder: 'Search monsters…',
    oninput: (event) => {
      const needle = event.target.value.trim().toLowerCase();
      wrapper.querySelectorAll('[data-search]').forEach((node) => {
        node.classList.toggle('hidden', needle.length > 0 && !node.dataset.search.includes(needle));
      });
      wrapper.querySelectorAll('[data-group]').forEach((section) => {
        const visible = [...section.querySelectorAll('[data-search]')].some((node) => !node.classList.contains('hidden'));
        section.classList.toggle('hidden', !visible);
      });
    },
  });
  wrapper.append(search);

  const groups = new Map();
  for (const entry of entries) {
    if (!groups.has(entry.group)) groups.set(entry.group, []);
    groups.get(entry.group).push(entry);
  }

  for (const [group, monsters] of groups) {
    const section = el('section', { dataset: { group } });
    section.append(el('h3', { class: 'section-head', text: group }));
    for (const monster of monsters) section.append(card(monster, paint));
    wrapper.append(section);
  }

  return wrapper;
}

function card(monster, paint) {
  const haystack = `${monster.group} ${monster.name} ${monster.tier} ${monster.primaryAttack}`.toLowerCase();
  const node = el('article', { class: 'card', dataset: { search: haystack } });

  node.append(
    el('div', { class: 'badge-row' }, [
      el('h3', { text: monster.tier ? `${monster.name} — ${monster.tier}` : monster.name }),
      monster.governingTrait ? pill(monster.governingTrait, 'accent') : null,
      monster.incomplete ? pill('incomplete') : null,
      state.isGm && monster.visible ? pill('revealed', 'accent') : null,
    ]),
  );

  const stats = [];
  if (monster.level != null) stats.push(`Lvl ${monster.level}`);
  if (monster.hp != null) stats.push(`HP ${monster.hp}`);
  if (monster.ac != null) stats.push(`AC ${monster.ac}`);
  if (monster.exp) stats.push(`EXP ${monster.exp}`);
  if (stats.length) node.append(el('p', { class: 'meta', text: stats.join(' · ') }));

  if (monster.primaryAttack) node.append(el('p', { class: 'prose', text: monster.primaryAttack }));

  const traits = Object.entries(monster.traits ?? {}).filter(([, value]) => value !== 8);
  if (traits.length) {
    const grid = el('div', { class: 'trait-grid' });
    for (const [name, value] of traits) {
      grid.append(
        el('div', { class: 'trait' }, [
          el('span', { text: name }),
          el('span', { class: 'trait-bar' }, [
            el('span', { style: `width:${Math.min(100, (value / 20) * 100)}%` }),
          ]),
          el('span', { text: String(value) }),
        ]),
      );
    }
    node.append(grid);
  }

  if (state.isGm) {
    node.append(
      el('div', { class: 'row' }, [
        btn(monster.visible ? 'Hide from players' : 'Reveal to players', async () => {
          try {
            await api.gm.setBestiaryVisible(monster.id, !monster.visible);
            entries = await api.gm.bestiary();
            paint();
          } catch (error) {
            toast(error.message);
          }
        }, { class: 'btn small' }),
      ]),
    );
  }

  return node;
}
