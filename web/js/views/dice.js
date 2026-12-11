import { api } from '../api.js';
import { el, clear, chip, empty, formatTime, toast } from '../ui.js';
import { state } from '../state.js';
import { createTray, diceColor, DICE_COLORS } from '../dice3d.js';

export const id = 'dice';
export const label = 'Dice';
export const roles = ['player', 'gm'];

const DICE_SIDES = [4, 6, 8, 10, 20, 100];
// Chosen once and remembered on this device, so the table keeps the look it picked.
const COLOR_KEY = 'tc.diceColor';

let sides = 20;
let count = 1;
let modifier = 0;
let colorId = storedColor();
let rolls = [];

function storedColor() {
  try {
    return diceColor(localStorage.getItem(COLOR_KEY)).id;
  } catch {
    // Storage is off in this browser; the default colour is still fine.
    return diceColor(null).id;
  }
}

// The tray and the section holding it are kept between repaints: a live update must not
// pull the canvas out from under a throw that is still landing.
let tray = null;
let section = null;
let throwing = false;
let repaint = () => {};

export async function render() {
  // A throw is still in the air: keep the tray (and its canvas) on screen and let the dice
  // land, but keep the log live underneath.
  if (throwing && section) {
    rolls = await (state.isGm ? api.gm.rolls() : api.rolls());
    repaint();
    return section;
  }

  rolls = await (state.isGm ? api.gm.rolls() : api.rolls());
  // The tray always comes back: on a device that cannot draw, it says so where the dice
  // would have been.
  tray?.dispose();
  tray = await createTray(diceColor(colorId));

  section = el('section');
  repaint = () => {
    clear(section);
    section.append(view(repaint));
  };
  repaint();
  return section;
}

export async function context() {
  return el('p', { class: 'meta', text: 'Every roll happens on the server. Player rolls appear for the whole table; the GM\u2019s rolls stay on the GM console.' });
}

function view(paint) {
  const wrapper = el('div');

  const diceRow = el('div', { class: 'thread-row' });
  for (const value of DICE_SIDES) {
    diceRow.append(chip(`d${value}`, sides === value, () => { sides = value; paint(); }));
  }

  const rollButton = el('button', {
    class: 'btn primary',
    type: 'button',
    text: rollLabel(),
    disabled: throwing,
    onclick: () => roll(rollButton),
  });

  wrapper.append(
    el('div', { class: 'card' }, [
      // The tray stays first, so the dice land where the eye already is.
      tray?.node ?? null,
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
          el('span', { text: 'Colour' }),
          colorSelect(),
        ]),
        el('label', { class: 'field' }, [rollButton]),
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

function specString() {
  const bonus = modifier > 0 ? `+${modifier}` : modifier < 0 ? `${modifier}` : '';
  return `${count}d${sides}${bonus}`;
}

function rollLabel() {
  return `Roll ${specString()}`;
}

/** The face-colour picker. Disabled while a throw is in the air: repainting mid-throw would
 *  pull the dice out of it. */
function colorSelect() {
  const select = el('select', {
    onchange: (event) => {
      colorId = diceColor(event.target.value).id;
      try {
        localStorage.setItem(COLOR_KEY, colorId);
      } catch {
        // Storage is off: the colour still changes, it just is not remembered.
      }
      tray?.setColors(diceColor(colorId));
    },
  }, DICE_COLORS.map((entry) => el('option', {
    value: entry.id,
    text: entry.name,
    selected: entry.id === colorId,
  })));
  select.disabled = throwing;
  return select;
}

/**
 * The host rolls first, then the tray is told to land on those numbers, so the animation can
 * never disagree with the log. A roll that is not this one's (another phone at the table)
 * skips the tray and just appears in the log.
 */
async function roll(button) {
  if (throwing) return;
  const spec = specString();
  button.disabled = true;
  // Held across the whole round trip, not just the animation: the roll's own
  // "dice.changed" arrives before the reply does, and a repaint then would pull a fresh
  // tray (and a fresh canvas) in underneath a throw that had not started yet.
  throwing = true;

  try {
    rolls = await (state.isGm ? api.gm.roll({ count, sides, modifier }) : api.roll({ count, sides, modifier }));
    const latest = rolls[0];
    if (tray && latest && latest.diceSpec === spec && latest.results.length === count) {
      await tray.throwDice(sides, latest.results);
    }
  } catch (error) {
    toast(error.message);
  } finally {
    throwing = false;
    repaint();
  }
}
