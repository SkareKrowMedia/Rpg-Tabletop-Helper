import { api } from '../api.js';
import { el, clear, btn, chip, pill, empty, toast } from '../ui.js';
import { state } from '../state.js';

export const id = 'shops';
export const label = 'Shops';
export const roles = ['player', 'gm'];

let towns = [];

export async function render() {
  towns = state.isGm ? await api.gm.towns() : await api.shops();
  const container = el('section');
  const paint = async () => {
    towns = state.isGm ? await api.gm.towns() : await api.shops();
    clear(container);
    container.append(view(paint));
  };
  clear(container);
  container.append(view(paint));
  return container;
}

export async function context() {
  return el('p', { class: 'meta', text: state.isGm
    ? 'Mark a town visited to share it with the whole party. Move characters to set who is where.'
    : 'You only see towns the party has visited. Your own town is highlighted.' });
}

function view(paint) {
  const wrapper = el('div');

  if (!towns.length) {
    wrapper.append(empty(state.isGm
      ? 'No towns yet. Import the shops CSV from Setup.'
      : 'The party has not visited a town yet.'));
    return wrapper;
  }

  if (state.isGm) wrapper.append(locationControls(paint));

  for (const town of towns) {
    if (!state.isGm && !town.visited) continue;
    if (state.isGm && !town.visited && !town.shops.length) continue;

    const section = el('section', { class: 'card' });
    const head = el('div', { class: 'badge-row' }, [
      el('h3', { text: town.name }),
      town.current ? pill('you are here', 'accent') : null,
      state.isGm ? pill(town.visited ? 'visited' : 'hidden') : null,
    ]);
    section.append(head);

    if (state.isGm) {
      const controls = el('div', { class: 'row' }, [
        btn(town.visited ? 'Hide town' : 'Mark visited', async () => {
          try {
            await api.gm.setTownVisited(town.id, !town.visited);
            await paint();
          } catch (error) {
            toast(error.message);
          }
        }, { class: 'btn small' }),
        btn('Move party here', async () => {
          try {
            await api.gm.moveParty(town.id);
            toast(`Party moved to ${town.name}.`);
            await paint();
          } catch (error) {
            toast(error.message);
          }
        }, { class: 'btn small' }),
      ]);
      section.append(controls);
    }

    if (!town.shops.length) {
      section.append(el('p', { class: 'muted', text: 'No shops here.' }));
    }

    for (const shop of town.shops) {
      if (!state.isGm && shop.hidden) continue;

      const shopCard = el('div', { class: 'item' });
      shopCard.append(
        el('div', { class: 'badge-row' }, [
          el('h3', { text: shop.name }),
          el('span', { class: 'meta', text: shop.keeper }),
          shop.category ? pill(shop.category) : null,
          state.isGm && shop.hidden ? pill('hidden', 'danger') : null,
        ]),
      );

      if (state.isGm) {
        shopCard.append(
          btn(shop.hidden ? 'Show shop' : 'Hide shop', async () => {
            try {
              await api.gm.setShopHidden(shop.id, !shop.hidden);
              await paint();
            } catch (error) {
              toast(error.message);
            }
          }, { class: 'btn small' }),
        );
      }

      for (const item of shop.items) {
        const itemRow = el('div', { class: 'item' }, [
          el('div', { class: 'badge-row' }, [
            el('strong', { text: item.name }),
            el('span', { class: 'pill accent', text: item.costText }),
          ]),
          item.description ? el('p', { class: 'prose', text: item.description }) : null,
          el('p', { class: 'meta', text: item.availability }),
        ]);

        if (state.isGm) {
          itemRow.append(
            el('label', { class: 'field' }, [
              el('span', { text: 'Stock note' }),
              el('input', {
                value: item.availability,
                onchange: async (event) => {
                  try {
                    await api.gm.setAvailability(item.id, event.target.value);
                    toast('Stock updated.');
                  } catch (error) {
                    toast(error.message);
                  }
                },
              }),
            ]),
          );
        }

        shopCard.append(itemRow);
      }

      section.append(shopCard);
    }

    wrapper.append(section);
  }

  return wrapper;
}

function locationControls(paint) {
  const card = el('div', { class: 'card' });
  const players = state.gm?.players.filter((player) => !player.revoked && player.character) ?? [];
  card.append(el('h3', { text: 'Where is everyone?' }));

  if (!players.length) {
    card.append(el('p', { class: 'muted', text: 'No active characters yet.' }));
    return card;
  }

  for (const player of players) {
    const select = el('select', {
      onchange: async (event) => {
        try {
          await api.gm.moveCharacter(player.character.id, Number(event.target.value));
          await paint();
        } catch (error) {
          toast(error.message);
        }
      },
    }, towns.map((town) => el('option', { value: town.id, text: town.name, selected: town.id === player.townId })));

    card.append(
      el('label', { class: 'field' }, [
        el('span', { text: `${player.character.name} (${player.realName})` }),
        select,
      ]),
    );
  }

  return card;
}
