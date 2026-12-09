/**
 * The dice tray.
 *
 * The throw animation comes from the 3D dice library vendored in `js/vendor/dice/` —
 * three.js, cannon.js and the dice roller itself, all MIT (see NOTICE.md there). It is
 * served from this host like every other file, so the tray works with no internet.
 *
 * The host still owns the numbers: the animation is told which faces to land on, so what
 * lands on the tray is exactly what the shared roll log records. Nothing here rolls a die
 * of its own.
 */

const BASE = '/js/vendor/dice/';
const FILES = ['three.min.js', 'cannon.min.js', 'teal.js', 'dice.js'];
/** Long enough for a slow throw, short enough that a stuck simulation frees the button. */
const THROW_GUARD = 9000;

/**
 * The face colours the table can pick from. `ink` is the library's own look, so a tray that
 * is never asked for anything else stays exactly as it always was.
 */
export const DICE_COLORS = [
  { id: 'ink', name: 'Ink', dice: '#202020', label: '#aaaaaa' },
  { id: 'bone', name: 'Bone', dice: '#efe4c8', label: '#2b2418' },
  { id: 'blood', name: 'Blood', dice: '#8e1b1b', label: '#f7e7c8' },
  { id: 'emerald', name: 'Emerald', dice: '#17603f', label: '#e8f5ea' },
  { id: 'sapphire', name: 'Sapphire', dice: '#1b3f77', label: '#dbe6f6' },
  { id: 'amethyst', name: 'Amethyst', dice: '#5a3a86', label: '#f0e6fa' },
  { id: 'gold', name: 'Gold', dice: '#c9a227', label: '#241b08' },
  { id: 'steel', name: 'Steel', dice: '#8d97a1', label: '#14181c' },
];

/** The palette for an id, falling back to the default so a stored id cannot break the tray. */
export function diceColor(id) {
  return DICE_COLORS.find((entry) => entry.id === id) || DICE_COLORS[0];
}

/** What the library's face textures were last painted with. */
let applied = null;

let loading = null;

/** False when this device has no WebGL, which the throw needs to draw at all. */
function traySupported() {
  return Boolean(window.WebGLRenderingContext);
}

/** Loads the vendored scripts once; resolves false when they cannot run here. */
export function loadLibrary() {
  if (library()) return Promise.resolve(true);
  if (!loading) {
    loading = FILES.reduce(
      (chain, file) => chain.then((ok) => (ok ? loadScript(file) : false)),
      Promise.resolve(true),
    ).then((ok) => ok && Boolean(library()));
  }
  return loading;
}

/**
 * `dice.js` declares DICE with `const` at the top level of a classic script, which makes it
 * a global binding rather than a property of window.
 */
function library() {
  return typeof DICE !== 'undefined' && DICE && typeof DICE.dice_box === 'function' ? DICE : null;
}

function loadScript(file) {
  return new Promise((resolve) => {
    const script = document.createElement('script');
    script.src = BASE + file;
    // The library builds on globals, so the files have to run in this order.
    script.async = false;
    script.onload = () => resolve(true);
    script.onerror = () => resolve(false);
    document.head.append(script);
  });
}

/**
 * A tray to throw dice on. The element is handed back so the section can keep it across
 * repaints. It is always a tray, even on a device that cannot draw: a box that says what is
 * missing beats dice that silently never appear.
 */
export async function createTray(colors = DICE_COLORS[0]) {
  const node = document.createElement('div');
  node.className = 'dice-tray';
  node.setAttribute('aria-hidden', 'true');

  let box = null;
  let palette = colors;

  /** The one line the tray shows while it is holding nothing. */
  function note(text) {
    if (text) {
      node.dataset.note = text;
      // Something worth reading is not decoration any more.
      node.removeAttribute('aria-hidden');
    } else {
      delete node.dataset.note;
      node.setAttribute('aria-hidden', 'true');
    }
  }

  function ensureBox() {
    if (box) return box;
    // A tray that is off screen, or was just rebuilt by a repaint, measures zero and the
    // library cannot size its renderer from that. Skipping it here means the next throw
    // tries again with real dimensions, instead of latching a failure on the tray.
    if (node.clientWidth < 1 || node.clientHeight < 1) return null;
    try {
      // `new library().dice_box(node)` would parse as `(new library()).dice_box(node)`, which
      // calls the constructor as a method of the namespace: it appends its canvas, then dies on
      // the missing `this.reinit`. Name it first so `new` builds the dice box itself.
      const DiceBox = library().dice_box;
      // Repaint the faces when the table has picked a colour the library has not seen yet.
      if (typeof library().set_colors === 'function' && applied !== palette) {
        library().set_colors(palette.dice, palette.label);
        applied = palette;
      }
      // A canvas left behind by an attempt that died halfway would stack up in the tray.
      node.replaceChildren();
      box = new DiceBox(node);
      // A failure is only worth showing while it is true; a later throw that works clears it.
      note('');
    } catch {
      // No WebGL after all, or a driver that will not draw: the roll log still works.
      note('The 3D dice could not start on this device.');
      box = null;
    }
    return box;
  }

  /** One layout turn, so a tray that was just appended has a size before the box is built. */
  function settled() {
    return new Promise((resolve) => {
      if (node.clientWidth >= 1 && node.clientHeight >= 1) return resolve();
      requestAnimationFrame(() => requestAnimationFrame(() => resolve()));
    });
  }

  function dispose() {
    const renderer = box?.renderer;
    if (!box) return;
    try {
      box.clear();
    } catch {
      // A tray that never threw anything has nothing to clear.
    }
    try {
      if (renderer) {
        renderer.dispose();
        if (typeof renderer.forceContextLoss === 'function') renderer.forceContextLoss();
        renderer.domElement.remove();
      }
    } catch {
      // The context is going away anyway.
    }
    box = null;
  }

  /**
   * Swaps the face colours. Dice already sitting on the tray are painted with the old ones,
   * so they are cleared away rather than left looking like the wrong colour.
   */
  function setColors(entry) {
    palette = entry;
    const current = library();
    if (!current || typeof current.set_colors !== 'function') return;
    current.set_colors(entry.dice, entry.label);
    applied = entry;
    if (!box) return;
    try {
      box.clear();
    } catch {
      // A tray that never threw anything has nothing to clear.
    }
  }

  /** Throws `results` (the host's numbers) and resolves when the dice have settled. */
  async function throwDice(sides, results) {
    const shape = shapeFor(sides, results);
    if (!shape) return false;
    await settled();
    const target = ensureBox();
    if (!target) return false;
    // The section never throws while one is in the air, so a box that still calls itself
    // rolling is one whose animation was cut off (the tab was put away mid-throw). Left
    // alone it would refuse every later throw, and the tray would never animate again.
    if (target.rolling) {
      try {
        target.clear();
      } catch {
        // Nothing left to clear.
      }
      target.rolling = false;
    }

    // The tray may have been resized since the last throw (rotation, a wider window).
    target.reinit(node);
    target.setDice(shape.notation);

    return new Promise((resolve) => {
      let settled = false;
      const finish = () => {
        if (settled) return;
        settled = true;
        clearTimeout(guard);
        resolve(true);
      };
      const guard = setTimeout(finish, THROW_GUARD);
      try {
        target.start_throw(() => shape.values, finish);
      } catch {
        finish();
      }
    });
  }

  const tray = { node, throwDice, setColors, dispose };

  if (!traySupported()) {
    note('This device cannot draw the 3D dice: its browser has no WebGL. The roll log still works.');
    return tray;
  }
  if (!(await loadLibrary())) {
    note('The dice animation did not load from the host.');
    return tray;
  }
  return tray;
}

/**
 * The library's dice are labelled the traditional way: a d10 shows 0-9, so a ten is its 0
 * face, and a d100 is a tens die (00-90) thrown next to a units die. The host rolls 1-10 and
 * 1-100, so its numbers are folded into those faces instead of being shown as they are.
 */
function shapeFor(sides, results) {
  if (!Array.isArray(results) || !results.length) return null;
  if (!results.every((value) => Number.isInteger(value))) return null;

  const many = results.length;
  if (sides === 100) {
    const tens = results.map((value) => (value === 100 ? 0 : Math.floor(value / 10)));
    const units = results.map((value) => value % 10);
    return { notation: `${many}d100+${many}d10`, values: tens.concat(units) };
  }
  if (sides === 10) {
    return { notation: `${many}d10`, values: results.map((value) => value % 10) };
  }
  if ([4, 6, 8, 12, 20].includes(sides)) {
    return { notation: `${many}d${sides}`, values: results.slice() };
  }
  return null;
}
