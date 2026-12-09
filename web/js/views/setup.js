import { api } from '../api.js';
import { el, clear, btn, empty, toast, contrastRatio } from '../ui.js';
import { state } from '../state.js';

export const id = 'setup';
export const label = 'Setup';
export const roles = ['gm'];

let themeDraft = null;
let imports = {
  scriptora: { file: null, preview: null, result: null },
  books: { file: null, preview: null, result: null },
  shops: { file: null, preview: null, result: null },
  bestiary: { file: null, preview: null, result: null },
};
let raceName = '';
let conditionDraft = { kind: 'blessing', name: '' };

export async function render() {
  if (!state.gm) state.gm = await api.gm.state();
  themeDraft = themeDraft ?? { ...state.gm.theme, ...state.info?.theme };

  const container = el('section');
  const paint = () => {
    clear(container);
    container.append(view(paint));
  };
  paint();
  return container;
}

export async function context() {
  return el('p', { class: 'meta', text: 'Host settings: theme, races and CSV imports. Re-importing a file replaces only that data set — notes and messages are untouched.' });
}

function view(paint) {
  const wrapper = el('div');
  wrapper.append(
    themeCard(paint),
    racesCard(paint),
    conditionsCard(paint),
    importsCard(paint),
    securityCard(),
    sessionCard(paint),
    startingOverCard(paint),
  );
  return wrapper;
}

function themeCard(paint) {
  const card = el('div', { class: 'card' });
  card.append(el('h3', { text: 'Look and feel' }));

  const color = (key, label) =>
    el('label', { class: 'field' }, [
      el('span', { text: label }),
      el('input', {
        type: 'color',
        value: themeDraft[key],
        oninput: (event) => {
          themeDraft[key] = event.target.value;
          updateWarning();
        },
      }),
    ]);

  const warning = el('p', { class: 'meta' });
  const updateWarning = () => {
    const ratio = contrastRatio(themeDraft.bg, themeDraft.text);
    warning.textContent = ratio < 3
      ? `Low contrast (${ratio.toFixed(1)}:1) — the text may be hard to read at the table.`
      : `Contrast ${ratio.toFixed(1)}:1 — readable.`;
    warning.className = ratio < 3 ? 'error' : 'meta';
  };

  const font = el('select', {
    onchange: (event) => { themeDraft.font = event.target.value; },
  }, [
    'Georgia, serif',
    'Arial, sans-serif',
    'Verdana, sans-serif',
    '"Times New Roman", serif',
    '"Courier New", monospace',
  ].map((value) => el('option', { value, text: value.split(',')[0].split('"').join(''), selected: themeDraft.font === value })));

  const size = el('select', {
    onchange: (event) => { themeDraft.fontSize = event.target.value; },
  }, [
    ['14px', 'Small'], ['16px', 'Medium'], ['18px', 'Large'],
  ].map(([value, text]) => el('option', { value, text, selected: themeDraft.fontSize === value })));

  const preview = el('div', {
    class: 'card',
    style: `background:${themeDraft.bg};color:${themeDraft.text};font-family:${themeDraft.font};font-size:${themeDraft.fontSize}`,
  }, [el('strong', { text: 'Preview' }), el('p', { text: 'The party reads this at the table.' })]);

  card.append(
    el('div', { class: 'row' }, [color('bg', 'Background'), color('text', 'Text'), color('accent', 'Accent')]),
    el('div', { class: 'row' }, [
      el('label', { class: 'field' }, [el('span', { text: 'Font' }), font]),
      el('label', { class: 'field' }, [el('span', { text: 'Size' }), size]),
    ]),
    warning,
    preview,
    el('div', { class: 'row' }, [
      btn('Apply theme for everyone', async () => {
        try {
          const saved = await api.gm.theme(themeDraft);
          themeDraft = { ...saved };
          toast('Theme pushed to every device.');
          paint();
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn primary' }),
    ]),
  );

  updateWarning();
  return card;
}

function racesCard(paint) {
  const card = el('div', { class: 'card' });
  card.append(el('h3', { text: 'Races' }), el('p', { class: 'meta', text: 'The join dropdown uses this list (up to 12).' }));

  const list = el('div', { class: 'checks' });
  for (const race of state.gm?.races ?? []) {
    list.append(
      el('span', { class: 'chip' }, [
        el('span', { text: race.name }),
        el('button', {
          type: 'button',
          class: 'icon-btn',
          style: 'min-width:auto;min-height:auto;padding:0 .35em',
          text: '×',
          onclick: async () => {
            try {
              await api.gm.removeRace(race.id);
              state.gm = await api.gm.state();
              state.info = await api.publicInfo();
              paint();
            } catch (error) {
              toast(error.message);
            }
          },
        }),
      ]),
    );
  }
  card.append(list);

  card.append(
    el('div', { class: 'row' }, [
      el('label', { class: 'field' }, [
        el('span', { text: 'Add a race' }),
        el('input', { value: raceName, maxlength: 40, oninput: (event) => { raceName = event.target.value; } }),
      ]),
      el('label', { class: 'field' }, [
        el('span', { text: ' ' }),
        btn('Add race', async () => {
          if (!raceName.trim()) return;
          try {
            await api.gm.addRace(raceName.trim());
            raceName = '';
            state.gm = await api.gm.state();
            state.info = await api.publicInfo();
            paint();
          } catch (error) {
            toast(error.message);
          }
        }, { class: 'btn' }),
      ]),
    ]),
  );

  return card;
}

function conditionsCard(paint) {
  const card = el('div', { class: 'card' });
  card.append(
    el('h3', { text: 'Blessings & curses' }),
    el('p', { class: 'meta', text: 'The list you hand out from the Table panel: a god’s favour, a curse from a shrine — or just well rested because the party slept in an inn.' }),
  );

  const catalog = state.gm?.conditions ?? [];
  if (!catalog.length) card.append(empty('No entries yet. Add the first one below.'));

  for (const kind of ['blessing', 'curse']) {
    const group = catalog.filter((entry) => entry.kind === kind);
    if (!group.length) continue;
    card.append(el('h4', { text: kind === 'blessing' ? 'Blessings' : 'Curses' }));
    const list = el('div', { class: 'checks' });
    for (const entry of group) {
      list.append(
        el('span', { class: 'chip' }, [
          el('span', { text: entry.name }),
          el('button', {
            type: 'button',
            class: 'icon-btn',
            style: 'min-width:auto;min-height:auto;padding:0 .35em',
            text: '×',
            title: `Remove ${entry.name} from the list`,
            onclick: async () => {
              try {
                await api.gm.removeCondition(entry.id);
                state.gm = await api.gm.state();
                paint();
              } catch (error) {
                toast(error.message);
              }
            },
          }),
        ]),
      );
    }
    card.append(list);
  }

  const kind = (value, label) =>
    el('label', { class: 'chip' }, [
      el('input', {
        type: 'radio',
        name: 'condition-kind',
        value,
        checked: conditionDraft.kind === value,
        style: 'width:auto;min-height:auto',
        onchange: () => { conditionDraft.kind = value; },
      }),
      el('span', { text: label }),
    ]);

  card.append(
    el('div', { class: 'row' }, [
      el('label', { class: 'field' }, [
        el('span', { text: 'Name' }),
        el('input', {
          value: conditionDraft.name,
          maxlength: 60,
          placeholder: 'Well rested',
          oninput: (event) => { conditionDraft.name = event.target.value; },
        }),
      ]),
      el('div', { class: 'field' }, [
        el('span', { text: 'Kind' }),
        el('div', { class: 'checks' }, [kind('blessing', 'Blessing'), kind('curse', 'Curse')]),
      ]),
    ]),
    el('div', { class: 'row' }, [
      btn('Add to the list', async () => {
        if (!conditionDraft.name.trim()) {
          toast('Give it a name first.');
          return;
        }
        try {
          await api.gm.addCondition(conditionDraft.kind, conditionDraft.name.trim());
          conditionDraft = { kind: conditionDraft.kind, name: '' };
          state.gm = await api.gm.state();
          paint();
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn primary' }),
    ]),
  );

  return card;
}

function importsCard(paint) {
  const card = el('div', { class: 'card' });
  card.append(
    el('h3', { text: 'Import CSV data' }),
    el('p', { class: 'meta', text: 'Preview first, then import. Re-importing replaces only that data set and keeps unlocks, reveals and visited towns where names match.' }),
  );

  for (const kind of ['scriptora', 'books', 'shops', 'bestiary']) {
    const entry = imports[kind];
    const block = el('div', { class: 'item' });
    block.append(el('h3', { text: kind[0].toUpperCase() + kind.slice(1) }));

    const fileInput = el('input', {
      type: 'file',
      accept: '.csv,text/csv',
      onchange: (event) => {
        entry.file = event.target.files?.[0] ?? null;
        entry.preview = null;
        entry.result = null;
        paint();
      },
    });
    block.append(fileInput);

    if (entry.file) {
      block.append(
        el('div', { class: 'row' }, [
          btn('Preview', async () => {
            try {
              entry.preview = await api.gm.importPreview(kind, entry.file);
              paint();
            } catch (error) {
              toast(error.message);
            }
          }, { class: 'btn small' }),
          btn('Import', async () => {
            try {
              entry.result = await api.gm.importCommit(kind, entry.file);
              entry.preview = null;
              toast(`Imported ${entry.result.imported} rows.`);
              paint();
            } catch (error) {
              toast(error.message);
            }
          }, { class: 'btn primary small' }),
        ]),
      );
    }

    if (entry.preview) {
      const preview = entry.preview;
      block.append(
        el('p', { class: 'meta', text: `${preview.totalRows} rows · ${preview.encoding}` }),
        el('div', { class: 'scroll-list' }, preview.rows.map((row) =>
          el('p', { class: 'meta', text: row.join(' · ') }),
        )),
        ...preview.warnings.map((warning) => el('p', { class: 'meta', text: `⚠ ${warning}` })),
      );
    }

    if (entry.result) {
      block.append(
        el('p', { class: 'ok', text: `Imported ${entry.result.imported} rows, skipped ${entry.result.skipped}.` }),
        ...(entry.result.warnings ?? []).map((warning) => el('p', { class: 'meta', text: `⚠ ${warning}` })),
      );
    }

    card.append(block);
  }

  return card;
}

function securityCard() {
  const card = el('div', { class: 'card' });
  card.append(
    el('h3', { text: 'Who can be the Game Master' }),
    el('p', {
      class: 'meta',
      text: 'There is no password to keep: the host mints a one-time console address, and only ' +
        'that address starts a session in a browser. It is dead once used, and after a couple ' +
        'of minutes either way.',
    }),
  );

  const fingerprint = state.gm?.host?.certificateFingerprint;
  if (fingerprint) {
    card.append(
      el('p', { class: 'meta' }, [
        el('span', { text: 'Certificate SHA-256: ' }),
        el('code', { text: fingerprint }),
      ]),
      el('p', {
        class: 'meta',
        text: 'A player can read this out and compare it with the fingerprint their device shows ' +
          'the first time it trusts the host, so a hostile device on the same Wi-Fi cannot ' +
          'quietly take the host’s place.',
      }),
    );
  }

  card.append(
    el('div', { class: 'row' }, [
      btn('Sign out other browsers', async () => {
        const sure = window.confirm(
          'Sign out every browser except this one? A browser that wants back in needs a fresh ' +
            'console address from the host.',
        );
        if (!sure) return;
        try {
          const result = await api.gm.revokeSessions();
          toast(result.message || 'Every other browser is signed out.');
          location.reload();
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn' }),
    ]),
  );

  return card;
}

function sessionCard(paint) {
  const card = el('div', { class: 'card' });
  card.append(el('h3', { text: 'Session' }));

  card.append(
    el('div', { class: 'row' }, [
      btn('Save a backup copy', async () => {
        try {
          const result = await api.gm.saveSession();
          toast(result.message || 'Session saved.');
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn' }),
      btn(state.gm?.partyChatPaused ? 'Resume party chat' : 'Pause party chat', async () => {
        try {
          await api.gm.pauseParty(!state.gm.partyChatPaused);
          state.gm = await api.gm.state();
          paint();
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn' }),
      btn('New join code', async () => {
        try {
          const result = await api.gm.newJoinCode();
          toast(`New join code: ${result.message}`);
          state.gm = await api.gm.state();
          paint();
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn' }),
    ]),
  );

  card.append(el('p', { class: 'meta', text: 'Backups are written to data/sessions/ next to the campaign database.' }));
  if (!(state.gm?.players ?? []).some((player) => !player.revoked)) card.append(empty('No players have joined yet.'));
  return card;
}

/**
 * Two separate jobs, so two separate buttons: clearing ends this session and the party joins
 * again; purging only drops the players the GM already kicked. Both back up first.
 */
function startingOverCard(paint) {
  const card = el('div', { class: 'card' });
  const revoked = (state.gm?.players ?? []).filter((player) => player.revoked);
  const names = revoked.map((player) => player.realName).join(', ');

  card.append(
    el('h3', { text: 'Starting over' }),
    el('p', {
      class: 'meta',
      text: 'Clearing the table erases what the session produced and sends everyone back to the join ' +
        'screen with a new join code. Purging only deletes the players you kicked, with everything ' +
        'of theirs. Archiving keeps the players, their characters and journals, but backs up and ' +
        'clears the chat log, GM notes and dice rolls, then mints a new join code. All three write ' +
        'a backup copy into data/sessions/ before touching anything.',
    }),
  );

  card.append(
    el('div', { class: 'row' }, [
      btn('Archive & new chapter', async () => {
        const sure = window.confirm(
          'Archive this chapter?\n\n' +
            'The chat log, GM notes and dice rolls are backed up and cleared, and a new join code ' +
            'is minted so the party joins the next chapter.\n\n' +
            'Players, their characters, private journals, unlocks, towns and shops carry over. ' +
            'A backup copy is written first.',
        );
        if (!sure) return;
        try {
          const result = await api.gm.archive();
          toast(result.message || 'Chapter archived.');
          state.gm = await api.gm.state();
          paint();
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn' }),
      btn('Clear the table', async () => {
        const sure = window.confirm(
          'Clear the table?\n\n' +
            'Every player, character, message, note, player journal, dice roll and Scriptora unlock ' +
            'is erased, and the join code changes so the party joins again.\n\n' +
            'The theme, races, blessings and curses, and the imported reference data stay. ' +
            'A backup copy is written first.',
        );
        if (!sure) return;
        try {
          const result = await api.gm.clearTable();
          toast(result.message || 'The table is clear.');
          state.gm = await api.gm.state();
          paint();
        } catch (error) {
          toast(error.message);
        }
      }, { class: 'btn danger' }),
      btn(
        revoked.length ? `Purge kicked players (${revoked.length})` : 'Purge kicked players',
        async () => {
          if (!revoked.length) {
            toast('Nobody has been kicked, so there is nothing to purge.');
            return;
          }
          const sure = window.confirm(
            `Delete ${revoked.length === 1 ? 'the kicked player' : `all ${revoked.length} kicked players`} ` +
              `(${names}) and everything of theirs? Their characters, private journals, rolls and ` +
              'unlocks go too. A backup copy is written first.',
          );
          if (!sure) return;
          try {
            const result = await api.gm.purgeRevoked();
            toast(result.message || 'Kicked players purged.');
            state.gm = await api.gm.state();
            paint();
          } catch (error) {
            toast(error.message);
          }
        },
        { class: 'btn danger' },
      ),
    ]),
  );

  card.append(
    el('p', {
      class: 'meta',
      text: revoked.length
        ? `Kicked, still on record: ${names}.`
        : 'No kicked players are on record.',
    }),
  );

  return card;
}
