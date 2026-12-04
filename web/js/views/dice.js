import { api } from '../api.js';
import { el, clear, btn, chip, empty, formatTime, toast } from '../ui.js';
import { state } from '../state.js';

export const id = 'dice';
export const label = 'Dice';
export const roles = ['player', 'gm'];

let sides = 20;
let count = 1;
let modifier = 0;
let rolls = [];

export async function render() {
  rolls = await (state.isGm ? api.gm.rolls() : api.rolls());
  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(view(paint));
  };
  paint();
  return container;
}

export async function context() {
  return el('p', { class: 'meta', text: 'Every roll happens on the server and appears for the whole table — no hidden rolls.' });
}

function view(paint) {
  const wrapper = el('div');

  const diceRow = el('div', { class: 'thread-row' });
  for (const value of [4, 6, 8, 10, 20, 100]) {
    diceRow.append(chip(`d${value}`, sides === value, () => { sides = value; paint(); }));
  }

  const roll = async () => {
    try {
      rolls = await (state.isGm ? api.gm.roll({ count, sides, modifier }) : api.roll({ count, sides, modifier }));
      paint();
    } catch (error) {
      toast(error.message);
    }
  };

  wrapper.append(
    el('div', { class: 'card' }, [
      diceRow,
      el('div', { class: 'row' }, [
        el('label', { class: 'field' }, [
          el('span', { text: 'Dice' }),
          el('input', {
            type: 'number', min: 1, max: 20, value: count,
            oninput: (event) => { count = Math.max(1, Math.min(20, Number(event.target.value) || 1)); },
          }),
        ]),
        el('label', { class: 'field' }, [
          el('span', { text: 'Modifier' }),
          el('input', {
            type: 'number', value: modifier,
            oninput: (event) => { modifier = Number(event.target.value) || 0; },
          }),
        ]),
        el('label', { class: 'field' }, [
          el('button', { class: 'btn primary', type: 'button', text: `Roll ${count}d${sides}${modifier ? (modifier > 0 ? `+${modifier}` : modifier) : ''}`, onclick: roll }),
        ]),
      ]),
    ]),
  );

  const log = el('div', { class: 'card' }, [el('h3', { text: 'Roll log' })]);
  if (!rolls.length) log.append(empty('No rolls yet.'));
  for (const entry of rolls) {
    log.append(
      el('div', { class: 'item' }, [
        el('div', { class: 'badge-row' }, [
          el('strong', { text: entry.characterName || entry.playerName }),
          el('span', { class: 'pill', text: entry.diceSpec }),
          el('span', { class: 'pill accent', text: `= ${entry.total}` }),
          el('span', { class: 'meta', text: formatTime(entry.createdAt) }),
        ]),
        el('p', { class: 'meta', text: `Rolled ${entry.results.join(', ')}` }),
      ]),
    );
  }
  wrapper.append(log);
  return wrapper;
}

export const rollsView = {};
