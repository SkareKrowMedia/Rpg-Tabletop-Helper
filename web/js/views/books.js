import { api } from '../api.js';
import { el, clear, btn, chip, empty, toast } from '../ui.js';
import { state } from '../state.js';

export const id = 'books';
export const label = 'Books';
export const roles = ['player', 'gm'];

let entries = [];

export async function render() {
  entries = state.isGm ? await api.gm.books() : await api.books();
  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(view(paint));
  };
  paint();
  return container;
}

export async function context() {
  if (state.isGm) {
    return el('p', { class: 'meta', text: 'Unlock a book for a player and it appears in their Books. Unlocks belong to the player, so a new character keeps them.' });
  }
  return el('p', { class: 'meta', text: 'You only see books the GM has unlocked for you. Locked books are not shown at all.' });
}

function view(paint) {
  const wrapper = el('div');
  wrapper.append(el('p', {
    class: 'meta',
    text: state.isGm ? `${entries.length} books` : `${entries.length} unlocked`,
  }));

  if (!entries.length) {
    wrapper.append(empty(state.isGm
      ? 'No books yet. Import the Books CSV from Setup.'
      : 'Nothing unlocked yet. Ask the GM when your character studies a book.'));
    return wrapper;
  }

  const search = el('input', {
    type: 'search',
    placeholder: 'Search title, author, skills or bonus…',
    oninput: (event) => {
      const needle = event.target.value.trim().toLowerCase();
      wrapper.querySelectorAll('[data-search]').forEach((node) => {
        node.classList.toggle('hidden', needle.length > 0 && !node.dataset.search.includes(needle));
      });
    },
  });
  wrapper.append(search);

  const list = el('div');
  for (const entry of entries) {
    const haystack = `${entry.title} ${entry.author} ${entry.skills} ${entry.volumes} ${entry.studyYield} ${entry.setBonus}`.toLowerCase();
    list.append(entryCard(entry, paint, haystack));
  }
  wrapper.append(list);
  return wrapper;
}

function entryCard(entry, paint, haystack) {
  const card = el('article', { class: 'card item', dataset: { search: haystack } });

  card.append(
    el('div', { class: 'badge-row' }, [
      el('h3', { text: entry.title }),
      el('span', { class: 'meta', text: entry.author }),
    ]),
  );

  card.append(
    el('p', { class: 'meta', text: `Skills: ${entry.skills}` }),
    el('p', { class: 'meta', text: entry.volumes }),
    el('p', { class: 'prose', text: `Study yield: ${entry.studyYield}` }),
    el('p', { class: 'prose', text: `Set bonus: ${entry.setBonus}` }),
  );

  if (state.isGm) {
    const players = state.gm?.players.filter((player) => !player.revoked) ?? [];
    const unlocked = new Set(entry.unlockedPlayerIds ?? []);
    const chips = el('div', { class: 'checks' });

    for (const player of players) {
      const active = unlocked.has(player.id);
      chips.append(
        chip(
          `${player.realName}${active ? ' ✓' : ''}`,
          active,
          async () => {
            try {
              if (active) await api.gm.revokeUnlockBook({ itemId: entry.id, playerId: player.id });
              else await api.gm.unlockBook({ itemIds: [entry.id], playerIds: [player.id] });
              entries = await api.gm.books();
              paint();
            } catch (error) {
              toast(error.message);
            }
          },
        ),
      );
    }

    const allActive = players.length > 0 && players.every((player) => unlocked.has(player.id));
    chips.append(
      chip(allActive ? 'Everyone ✓' : 'Everyone', allActive, async () => {
        try {
          if (allActive) {
            for (const player of players) {
              await api.gm.revokeUnlockBook({ itemId: entry.id, playerId: player.id });
            }
          } else {
            await api.gm.unlockBook({ itemIds: [entry.id], all: true });
          }
          entries = await api.gm.books();
          paint();
        } catch (error) {
          toast(error.message);
        }
      }),
    );

    card.append(el('p', { class: 'meta', text: 'Unlocked for' }), chips);
  }

  return card;
}
