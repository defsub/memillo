// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Small helpers to make elements, menus and dialogs.

export function h(tag, props = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) {
    if (v === undefined || v === null || v === false) continue;
    if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (k === 'value' || k === 'checked' || k === 'disabled') e[k] = v;
    else e.setAttribute(k, v === true ? '' : v);
  }
  e.append(...kids.flat().filter((k) => k !== undefined && k !== null && k !== false));
  return e;
}

const paths = {
  add: 'M12 5v14M5 12h14',
  archive: 'M4 8h16v12H4zM3 4h18v4H3zM10 12h4',
  back: 'M19 12H5M11 6l-6 6 6 6',
  bell: 'M6 17V11a6 6 0 0 1 12 0v6l1.500 2h-15zM10 21h4',
  bold: 'M7 5h6a3.500 3.500 0 0 1 0 7H7zM7 12h7a3.500 3.500 0 0 1 0 7H7z',
  cart: 'M3 4h3l2.500 11h9L20 8H7M10 20h.01M17 20h.01',
  check: 'M5 12.500l5 5L20 7',
  close: 'M6 6l12 12M18 6L6 18',
  code: 'M9 7l-5 5 5 5M15 7l5 5-5 5',
  color: 'M12 3c4 5 6 8 6 11a6 6 0 0 1-12 0c0-3 2-6 6-11z',
  down: 'M6 9l6 6 6-6',
  drag: 'M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01',
  edit: 'M4 20l1-4L16 5l3 3L8 19z',
  grid: 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z',
  heading: 'M6 5v14M18 5v14M6 12h12',
  italic: 'M10 5h7M7 19h7M14 5l-4 14',
  label: 'M4 5h9l7 7-7 7H4z',
  link: 'M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1',
  list: 'M9 6h11M9 12h11M9 18h11M4 6h.01M4 12h.01M4 18h.01',
  menu: 'M4 7h16M4 12h16M4 17h16',
  more: 'M12 5h.01M12 12h.01M12 19h.01',
  note: 'M6 3h9l4 4v14H6zM9 10h6M9 14h6',
  pin: 'M9 4h6l-1 6 3 3H7l3-3zM12 13v7',
  search: 'M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM16 16l4.500 4.500',
  settings: 'M4 7h9M17 7h3M4 17h3M11 17h9M15 5a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM9 15a2 2 0 1 0 0 4 2 2 0 0 0 0-4z',
  share: 'M9 5a3.500 3.500 0 1 0 0 7 3.500 3.500 0 0 0 0-7zM3 20c0-4 3-5.500 6-5.500s6 1.500 6 5.500M18 8v6M15 11h6',
  task: 'M4 4h16v16H4zM8 12l3 3 5-6',
  trash: 'M5 7h14M9 7V4h6v3M7 7l1 13h8l1-13',
};

export function icon(name) {
  const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  s.setAttribute('viewBox', '0 0 24 24');
  s.setAttribute('aria-hidden', 'true');
  const p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  p.setAttribute('d', paths[name]);
  s.append(p);
  if (name === 'more') s.classList.add('dots');
  return s;
}

export function iconButton(name, label, onclick, more = {}) {
  return h('button', { type: 'button', class: 'icon', title: label, 'aria-label': label, onclick, ...more }, icon(name));
}

export function button(text, onclick, more = {}) {
  return h('button', { type: 'button', onclick, ...more }, text);
}

// menu shows choices next to a button: [text, action, icon], or null for a line.
export function menu(at, entries) {
  const m = h('div', { class: 'menu', role: 'menu', popover: 'auto' }, entries.filter((e) => e !== undefined && e !== false).map((e) => e
    ? h('button', { type: 'button', role: 'menuitem', onclick: () => { m.hidePopover(); e[1](); } }, icon(e[2] ?? 'check'), e[0])
    : h('hr')));
  m.addEventListener('toggle', (e) => e.newState === 'closed' && setTimeout(() => m.remove()));
  m.addEventListener('keydown', (e) => {
    const step = { ArrowDown: 1, ArrowUp: -1 }[e.key];
    if (!step) return;
    e.preventDefault();
    const all = [...m.querySelectorAll('button')];
    all.at((all.indexOf(document.activeElement) + step) % all.length).focus();
  });
  document.body.append(m);
  m.showPopover();
  const r = at.getBoundingClientRect();
  m.style.left = `${Math.max(8, Math.min(r.left, innerWidth - m.offsetWidth - 8))}px`;
  m.style.top = `${r.bottom + m.offsetHeight + 8 > innerHeight ? Math.max(8, r.top - m.offsetHeight - 4) : r.bottom + 4}px`;
  m.querySelector('button')?.focus();
}

// dialog shows content until close(value) is called; it returns that value,
// or undefined if it was dismissed. A form's submit is up to the content.
export function dialog(title, content) {
  return new Promise((resolve) => {
    let value;
    const close = (v) => {
      value = v;
      d.close();
    };
    const d = h('dialog', { 'aria-label': title }, h('header', {}, h('h2', {}, title), iconButton('close', 'Close', () => d.close())));
    d.append(...[content(close)].flat());
    d.addEventListener('close', () => {
      d.remove();
      resolve(value);
    });
    let outside = false; // a drag that began inside, to select text, doesn't count
    d.addEventListener('pointerdown', (e) => (outside = e.target === d));
    d.addEventListener('click', (e) => e.target === d && outside && d.close());
    document.body.append(d);
    d.showModal();
    d.querySelector('[autofocus]')?.focus();
  });
}

export function confirm(title, text, yes) {
  return dialog(title, (close) => [
    h('p', {}, text),
    h('footer', {}, button('Cancel', () => close(false)), button(yes, () => close(true), { class: 'danger', autofocus: true })),
  ]);
}

let toastTimer;
export function toast(text, action, run) {
  document.querySelector('.toast')?.remove();
  clearTimeout(toastTimer);
  const t = h('div', { class: 'toast', role: 'status', popover: 'manual' }, h('span', {}, text),
    action && button(action, () => { t.remove(); run(); }));
  document.body.append(t);
  t.showPopover(); // above dialogs
  toastTimer = setTimeout(() => t.remove(), action ? 8000 : 5000);
}

// redraw replaces what's in an element but keeps the focus and scroll.
export function redraw(e, ...kids) {
  const key = e.contains(document.activeElement) ? document.activeElement.dataset.key : undefined;
  const top = e.scrollTop;
  e.replaceChildren(...kids.flat().filter((k) => k));
  e.scrollTop = top;
  if (key) e.querySelector(`[data-key="${CSS.escape(key)}"]`)?.focus({ preventScroll: true });
}

export const plural = (n, one, many = one + 's') => `${n} ${n === 1 ? one : many}`;

export function when(ms) {
  const d = new Date(ms);
  const now = new Date();
  const time = d.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  const day = (x) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
  const days = Math.round((day(d) - day(now)) / 86400000);
  if (days === 0) return time;
  if (days === -1) return `yesterday ${time}`;
  if (days === 1) return `tomorrow ${time}`;
  return `${date(d)} ${time}`;
}

function date(d) {
  const year = d.getFullYear() === new Date().getFullYear() ? undefined : 'numeric';
  return d.toLocaleDateString([], { month: 'short', day: 'numeric', year });
}

export const isoDay = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;

// due describes a date without a time, such as 2027-01-31.
export function due(iso) {
  const today = isoDay(new Date());
  const [y, m, d] = iso.split('-').map(Number);
  const text = iso === today ? 'today' : date(new Date(y, m - 1, d));
  return h('span', { class: iso < today ? 'chip late' : 'chip' }, text);
}
