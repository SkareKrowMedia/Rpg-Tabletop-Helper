import { api } from '../api.js';
import { el, clear, btn, field, toast } from '../ui.js';
import { state } from '../state.js';

export const id = 'character';
export const label = 'Character';
export const roles = ['player'];

// The new-character form stays closed until the button is pressed, so the page is one card
// and one button until somebody actually needs a new character.
let formOpen = false;

export async function render() {
  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(view(paint));
  };
  paint();
  return container;
}

export async function context() {
  return el('p', {
    class: 'meta',
    text: 'The GM approves every new character, so the table always knows who is playing whom.',
  });
}

function view(paint) {
  const wrapper = el('div');
  const me = state.me ?? {};
  const character = me.character;

  const card = el('article', { class: 'card' });
  if (character) {
    card.append(el('h3', { text: character.name }), el('p', { class: 'meta', text: character.race }));
    if (me.realName) card.append(el('p', { class: 'muted', text: `Played by ${me.realName}.` }));
  } else {
    card.append(
      el('h3', { text: 'No active character' }),
      el('p', { class: 'muted', text: 'Ask the GM for a new one.' }),
    );
  }

  const retired = me.retiredCharacters ?? [];
  if (retired.length) {
    card.append(
      el('p', {
        class: 'meta',
        text: `Earlier: ${retired.map((entry) => `${entry.name} (${entry.race})`).join(', ')}.`,
      }),
    );
  }
  wrapper.append(card);

  if (!formOpen) {
    wrapper.append(
      el('div', { class: 'row' }, [
        btn(character ? 'New character' : 'Start a character', () => {
          formOpen = true;
          paint();
        }, { class: 'btn primary' }),
      ]),
      el('p', {
        class: 'meta',
        text:
          'Use this when your character dies. The GM approves the new one, and your Scriptora ' +
          'unlocks and the towns the party has visited stay with you.',
      }),
    );
    return wrapper;
  }

  wrapper.append(newCharacterForm(paint));
  return wrapper;
}

function newCharacterForm(paint) {
  const races = state.info?.races ?? [{ name: 'Human' }];
  const nameInput = el('input', {
    type: 'text',
    maxlength: 60,
    autocomplete: 'off',
    placeholder: 'Character name',
    'aria-label': 'New character name',
  });
  const raceSelect = el(
    'select',
    { 'aria-label': 'New character race' },
    races.map((race) => el('option', { value: race.name, text: race.name })),
  );

  const error = el('p', { class: 'error', role: 'alert' });
  const send = btn('Ask the GM', () => sendRequest(), { class: 'btn primary' });

  const form = el('form', { class: 'card' }, [
    el('h3', { text: 'New character' }),
    field('Character name', nameInput),
    field('Race', raceSelect),
    error,
    el('div', { class: 'row' }, [
      send,
      btn('Cancel', () => {
        formOpen = false;
        paint();
      }, { class: 'btn ghost' }),
    ]),
  ]);

  form.addEventListener('submit', (event) => {
    event.preventDefault();
    sendRequest();
  });

  async function sendRequest() {
    const name = nameInput.value.trim();
    error.textContent = '';
    if (!name) {
      error.textContent = 'Give the new character a name.';
      return;
    }
    send.disabled = true;
    try {
      await api.newCharacter({ characterName: name, race: raceSelect.value });
      formOpen = false;
      toast(`Asked the GM to approve ${name}. It shows here once approved.`);
      paint();
    } catch (problem) {
      error.textContent = problem.message;
      send.disabled = false;
    }
  }

  return form;
}
