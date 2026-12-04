import { api } from '../api.js';
import { el, clear, btn, empty, formatTime, toast } from '../ui.js';
import { state } from '../state.js';

export const id = 'character';
export const label = 'My Character';
export const roles = ['player'];

let pending = null;
let pollTimer = null;
let form = { characterName: '', race: '' };

export async function render() {
  state.me = await api.me();
  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(view(paint));
  };
  paint();
  return container;
}

export async function context() {
  return el('p', { class: 'meta', text: 'When your character dies, start a new one. The GM has to approve it, and your old notes stay archived.' });
}

function view(paint) {
  const wrapper = el('div');
  const me = state.me;

  if (me.character) {
    wrapper.append(
      el('div', { class: 'card' }, [
        el('h3', { text: me.character.name }),
        el('p', { class: 'meta', text: me.character.race }),
        el('p', { class: 'muted', text: `Player: ${me.realName}` }),
      ]),
    );
  } else {
    wrapper.append(empty('No active character. Ask the GM to approve a new one.'));
  }

  if (me.retiredCharacters?.length) {
    const retired = el('div', { class: 'card' }, [el('h3', { text: 'Retired characters' })]);
    for (const character of me.retiredCharacters) {
      retired.append(
        el('div', { class: 'item' }, [
          el('strong', { text: character.name }),
          el('p', { class: 'meta', text: `${character.race} · ${character.status}` }),
        ]),
      );
    }
    wrapper.append(retired);
  }

  wrapper.append(pending ? pendingCard() : newCharacterCard(paint));
  return wrapper;
}

function newCharacterCard(paint) {
  const races = state.info?.races ?? [{ name: 'Human' }];
  const card = el('div', { class: 'card' });
  card.append(el('h3', { text: 'New character' }));

  if (!form.race) form.race = races[0]?.name ?? 'Human';

  const nameInput = el('input', {
    maxlength: 60,
    value: form.characterName,
    placeholder: 'Character name',
    oninput: (event) => { form.characterName = event.target.value; },
  });

  const raceSelect = el('select', {
    onchange: (event) => { form.race = event.target.value; },
  }, races.map((race) => el('option', { value: race.name, text: race.name, selected: race.name === form.race })));

  card.append(
    el('p', { class: 'muted', text: 'Your current character is retired when the GM approves the new one. Unlocked Scriptora and visited towns carry over.' }),
    el('label', { class: 'field' }, [el('span', { text: 'Name' }), nameInput]),
    el('label', { class: 'field' }, [el('span', { text: 'Race' }), raceSelect]),
    el('div', { class: 'row' }, [
      btn('Ask the GM to approve', async () => {
        if (!form.characterName.trim()) {
          toast('Give the new character a name first.');
          return;
        }
        try {
          pending = await api.newCharacter({ characterName: form.characterName.trim(), race: form.race });
          startPolling(paint);
          paint();
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn primary' }),
    ]),
  );

  return card;
}

function pendingCard() {
  return el('div', { class: 'card' }, [
    el('h3', { text: 'Waiting for the GM' }),
    el('p', { class: 'muted', text: `Approval requested for ${form.characterName}.` }),
    el('div', { class: 'row' }, [
      btn('Cancel request', () => {
        clearInterval(pollTimer);
        pending = null;
        document.dispatchEvent(new CustomEvent('tc:rerender'));
      }, { class: 'btn small' }),
    ]),
  ]);
}

function startPolling(paint) {
  clearInterval(pollTimer);
  pollTimer = setInterval(async () => {
    if (!pending) return;
    try {
      const status = await api.joinStatus(pending.pollToken);
      if (status.status === 'approved') {
        clearInterval(pollTimer);
        pending = null;
        location.reload();
      } else if (status.status === 'denied') {
        clearInterval(pollTimer);
        pending = null;
        toast('The GM declined the new character.');
        paint();
      }
    } catch {
      /* keep waiting */
    }
  }, 3000);
}

export const unused = formatTime;
