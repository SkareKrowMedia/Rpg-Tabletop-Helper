export function el(tag, props = {}, children = []) {
  const node = document.createElement(tag);

  for (const [key, value] of Object.entries(props)) {
    if (value === undefined || value === null || value === false) continue;

    if (key === 'class') {
      node.className = String(value);
    } else if (key === 'text') {
      node.textContent = String(value);
    } else if (key === 'dataset') {
      Object.assign(node.dataset, value);
    } else if (key.startsWith('on') && typeof value === 'function') {
      node.addEventListener(key.slice(2), value);
    } else if (key === 'style') {
      // Through the style object rather than setAttribute: the Content-Security-Policy
      // allows styles set this way, and blocks them where they look like markup.
      node.style.cssText = String(value);
    } else if (key === 'value' || key === 'checked' || key === 'disabled' || key === 'selected') {
      node[key] = value;
    } else {
      node.setAttribute(key, String(value));
    }
  }

  append(node, children);
  return node;
}

export function append(node, children) {
  const list = Array.isArray(children) ? children : [children];
  for (const child of list) {
    if (child === null || child === undefined || child === false) continue;
    node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return node;
}

export function clear(node) {
  while (node.firstChild) node.removeChild(node.firstChild);
}

/** Line icon from a bare <svg> body, so views and tabs share one look. */
export function icon(paths, size = 20) {
  const node = el('span', { class: 'icon', 'aria-hidden': 'true' });
  node.innerHTML =
    `<svg viewBox="0 0 24 24" width="${size}" height="${size}" fill="none" stroke="currentColor" ` +
    `stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">${paths}</svg>`;
  return node;
}

export function btn(label, onClick, options = {}) {
  return el('button', {
    class: options.class || 'btn',
    type: 'button',
    disabled: options.disabled,
    title: options.title,
    text: label,
    onclick: onClick,
  });
}

export function field(labelText, input) {
  return el('label', { class: 'field' }, [el('span', { text: labelText }), input]);
}

export function chip(label, pressed, onClick) {
  return el('button', {
    type: 'button',
    class: 'chip',
    'aria-pressed': pressed ? 'true' : 'false',
    text: label,
    onclick: onClick,
  });
}

export function pill(label, variant) {
  return el('span', { class: `pill${variant ? ' ' + variant : ''}`, text: label });
}

export function empty(message) {
  return el('p', { class: 'muted', text: message });
}

let toastTimer = null;

export function toast(message) {
  const node = document.getElementById('toast');
  if (!node) return;
  node.textContent = message;
  node.classList.remove('hidden');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => node.classList.add('hidden'), 3200);
}

export function formatTime(iso) {
  if (!iso) return '';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  return date.toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
}

export function initials(name) {
  return (name || '?')
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0].toUpperCase())
    .join('');
}

/** Warns when GM colours would be unreadable (section 9 contrast safeguard). */
export function contrastRatio(background, text) {
  const parse = (hex) => {
    const value = hex.replace('#', '');
    const full = value.length === 3 ? value.split('').map((c) => c + c).join('') : value;
    return [0, 2, 4].map((i) => parseInt(full.slice(i, i + 2), 16) / 255);
  };
  const luminance = (hex) => {
    const [r, g, b] = parse(hex).map((channel) =>
      channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4),
    );
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
  };
  const first = luminance(background);
  const second = luminance(text);
  const lighter = Math.max(first, second);
  const darker = Math.min(first, second);
  return (lighter + 0.05) / (darker + 0.05);
}
