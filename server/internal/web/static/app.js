// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import { del, get, post, send } from './api.js';
import { Home } from './home.js';
import { NotePane } from './note.js';
import { settings } from './settings.js';
import { newID, Store } from './store.js';
import { button, confirm, dialog, h, icon, iconButton, plural, redraw, toast, when } from './ui.js';

const main = document.body;

// --- Signing in ---

function signIn(message) {
  const field = (name, label, more) => h('label', {}, label, h('input', { name, required: true, ...more }));
  const error = h('p', { class: 'error', role: 'alert' }, message ?? '');
  const passcode = field('passcode', 'Code from your authenticator app', { inputmode: 'numeric', autocomplete: 'one-time-code', required: false });
  passcode.hidden = true;
  const go = h('button', { class: 'primary' }, 'Sign in');
  const form = h('form', {
    class: 'card narrow',
    onsubmit: async (e) => {
      e.preventDefault();
      const f = Object.fromEntries(new FormData(form));
      go.disabled = true;
      error.textContent = '';
      try {
        const r = await post('token', { ...f, device: browserName(), cookie: true });
        if (!r.passcode) return start();
        if (!passcode.hidden) error.textContent = 'That code is wrong.';
        passcode.hidden = false;
        passcode.querySelector('input').focus();
      } catch (e) {
        error.textContent = e.message;
      } finally {
        go.disabled = false;
      }
    },
  },
  h('h1', {}, h('img', { src: '/icon.svg', alt: '' }), 'Memillo'),
  field('user', 'Name', { autocomplete: 'username', autocapitalize: 'none', autofocus: true }),
  field('password', 'Password', { type: 'password', autocomplete: 'current-password' }),
  passcode, error, go);
  main.replaceChildren(form);
  form.querySelector('input').focus();
}

function browserName() {
  const ua = navigator.userAgent;
  const browser = [['Edg/', 'Edge'], ['Firefox', 'Firefox'], ['Chrome', 'Chrome'], ['Safari', 'Safari']].find(([s]) => ua.includes(s))?.[1] ?? 'Browser';
  const system = [['iPhone', 'iPhone'], ['iPad', 'iPad'], ['Android', 'Android'], ['Mac', 'Mac'], ['Windows', 'Windows'], ['Linux', 'Linux']]
    .find(([s]) => ua.includes(s))?.[1];
  return system ? `${browser} on ${system}` : browser;
}

// link lets a new device sign in, by the code it shows.
export function linkForm(user, first, done) {
  const error = h('p', { class: 'error', role: 'alert' });
  const input = h('input', { name: 'code', required: true, value: first, autocapitalize: 'characters', autocomplete: 'off', autofocus: true });
  const box = h('div', { class: 'stack' });
  const look = async (e) => {
    e?.preventDefault();
    error.textContent = '';
    const code = encodeURIComponent(input.value.trim());
    try {
      const { device } = await get('link/' + code);
      box.replaceChildren(
        h('p', {}, 'Sign in ', h('b', {}, device || 'a device'), ' as ', h('b', {}, user), '? It will be able to see and change all your notes.'),
        h('footer', {}, button('Cancel', done), button('Sign it in', async () => {
          try {
            await post('link/' + code);
            box.replaceChildren(h('p', {}, 'Done. The device is signing in now.'), h('footer', {}, button('OK', done, { class: 'primary' })));
          } catch (e) {
            ask();
            error.textContent = e.message;
          }
        }, { class: 'primary' })), error);
    } catch (e) {
      ask();
      error.textContent = e.message;
    }
  };
  const ask = () => box.replaceChildren(h('form', { onsubmit: look }, h('label', {}, 'The code the device shows', input), error,
    h('footer', {}, button('Cancel', done), h('button', { class: 'primary' }, 'Next'))));
  ask();
  if (first) look();
  return box;
}

// --- The app ---

let store;

async function start() {
  let user;
  for (let pause = 1000; !user; pause = Math.min(pause * 2, 30000)) {
    try {
      user = await get('me');
    } catch (e) {
      if (e.status === 401) return signIn();
      main.replaceChildren(h('p', { class: 'center' }, e.message + ' Trying again…'));
      await new Promise((r) => setTimeout(r, pause));
    }
  }
  if (location.pathname === '/link') {
    const leave = () => location.replace('/');
    main.replaceChildren(h('div', { class: 'card narrow' }, h('h1', {}, 'Link a device'),
      linkForm(user.name, new URLSearchParams(location.search).get('code') ?? '', leave)));
    return;
  }
  let storage = localStorage;
  store = new Store({ user: user.name, send, storage });
  new App(user, store);
  store.run();
}

class App {
  constructor(user, store) {
    this.user = user;
    this.store = store;
    this.nav = h('nav', { id: 'nav' });
    this.status = h('button', { type: 'button', class: 'status', onclick: () => this.explain() });
    this.search = h('input', {
      type: 'search', placeholder: 'Search', 'aria-label': 'Search', autocomplete: 'off',
      oninput: () => this.home.draw(),
    });
    this.banner = h('div', { class: 'banner', role: 'region', 'aria-label': 'Reminders' });
    this.home = new Home(this);
    this.layout = iconButton('grid', 'Grid or list', () => {
      localStorage.setItem('memillo.layout', this.home.grid ? 'list' : 'grid');
      this.home.draw();
    });
    this.side = h('section', { class: 'pane', 'aria-label': 'Note', hidden: true });
    main.replaceChildren(
      h('header', { class: 'top' },
        iconButton('menu', 'Menu', () => main.classList.toggle('nav-open')),
        h('a', { href: '#/', class: 'brand' }, h('img', { src: '/icon.svg', alt: '' }), h('span', {}, 'Memillo')),
        h('div', { class: 'search' }, icon('search'), this.search), this.status, this.layout),
      this.banner,
      h('div', { class: 'body' }, this.nav, h('main', {}, this.home.element), this.side),
      h('div', { class: 'add' },
        h('button', { type: 'button', onclick: () => this.create('list') }, icon('task'), 'List'),
        h('button', { type: 'button', onclick: () => this.create('text') }, icon('note'), 'Note')));
    main.addEventListener('click', (e) => {
      if (!e.target.closest('.top')) main.classList.remove('nav-open');
    });

    store.listeners.add(() => this.changed());
    store.onresult = (r, c) => this.result(r, c);
    store.onsignedout = () => {
      this.close();
      store.release();
      signIn(store.unsent ? 'You were signed out. What you changed is kept here until you sign in again.' : 'You were signed out.');
    };
    const on = (target, type, f) => target.addEventListener(type, f, { signal: this.over.signal });
    this.over = new AbortController();
    on(window, 'hashchange', () => this.route());
    on(window, 'resize', () => this.home.later());
    on(window, 'online', () => store.retry?.());
    on(window, 'keydown', (e) => this.key(e));
    on(window, 'pagehide', () => this.leave());
    on(window, 'pageshow', (e) => {
      if (!e.persisted) return;
      store.checkOwn();
      store.save();
      store.wake(0);
    });
    on(window, 'beforeunload', (e) => store.unsaved && store.unsent && e.preventDefault());
    on(document, 'visibilitychange', () => {
      if (document.visibilityState === 'visible') {
        store.checkOwn();
        store.retry?.();
        this.reminders();
      }
    });
    this.beat = setInterval(() => {
      store.checkOwn();
      if (store.unsent) store.save();
      this.reminders();
    }, 20000);
    this.route();
    this.changed();
  }

  // close takes the app off the page.
  close() {
    this.note?.close();
    this.over.abort();
    clearInterval(this.beat);
    this.store.stop();
  }

  // leave sends what's left as the tab closes. If that fails, it's still in
  // the browser's storage for the next tab.
  leave() {
    const { store } = this;
    this.note?.flush();
    if (!store.unsent) return;
    const changes = store.queue.slice(0, 100).map((e) => ((e.sent = true), e.change));
    const body = JSON.stringify({ epoch: store.epoch, after: store.rev, changes });
    store.release();
    if (body.length < 20000) {
      fetch('/api/sync', { method: 'POST', keepalive: true, body, headers: { 'X-Memillo': '1', 'Content-Type': 'application/json' } }).catch(() => {});
    }
  }

  route() {
    const [, page = '', id = ''] = location.hash.split('/');
    if (page === 'note') {
      if (this.note?.id !== id) {
        this.note?.close();
        this.note = null;
        this.open = id;
      }
    } else {
      this.note?.close();
      this.note = this.open = null;
      this.home.show(page, id);
      if (page === 'settings') this.home.element.replaceChildren(settings(this));
    }
    this.changed();
  }

  // back leaves a note.
  back() {
    location.hash = this.home.address;
  }

  changed() {
    const { store } = this;
    if (this.open && store.loaded && !this.note) {
      if (store.note(this.open)) this.note = new NotePane(this, this.open);
      else {
        toast('That note is gone.');
        this.open = null;
        this.back();
      }
    }
    this.side.hidden = !this.note;
    main.classList.toggle('reading', !!this.note);
    if (this.note) {
      if (this.side.firstChild !== this.note.element) this.side.replaceChildren(this.note.element);
      this.note.update();
    } else this.side.replaceChildren();
    this.home.later();
    this.drawNav();
    this.reminders();
    this.status.textContent = store.offline ? (store.unsent ? `Offline, ${store.unsent} unsent` : 'Offline')
      : store.unsent ? 'Saving…' : store.loaded ? 'Saved' : 'Loading…';
    this.status.classList.toggle('warn', store.offline);
    document.title = this.note ? `${store.note(this.note.id)?.title || 'Untitled'} – Memillo` : 'Memillo';
  }

  drawNav() {
    const at = this.home.address;
    const link = (href, name, i) => h('a', { href, 'aria-current': at === href ? 'page' : undefined, 'data-key': href }, icon(i), h('span', {}, name));
    redraw(this.nav, link('#/', 'Notes', 'note'), link('#/reminders', 'Reminders', 'bell'),
      this.store.labels().map((l) => link('#/label/' + l.id, l.name, 'label')),
      h('hr'), link('#/archive', 'Archive', 'archive'), link('#/trash', 'Trash', 'trash'), link('#/settings', 'Settings', 'settings'));
  }

  explain() {
    const { store } = this;
    if (store.offline) store.retry?.();
    toast(store.offline ? `The server can't be reached. ${store.unsent ? plural(store.unsent, 'change') + ' will be sent when it can.' : ''}`
      : store.unsent ? 'Sending what you changed.' : 'The server has everything.');
  }

  result(r, c) {
    if (r.copy) {
      const title = this.store.note(r.copy)?.title || 'a copy';
      toast(`Someone changed the same text. Yours is in “${title}”.`, 'Open', () => (location.hash = '#/note/' + r.copy));
    } else if (r.status === 'denied') toast("That's not allowed; only the note's owner can do it.");
    else if (r.status === 'gone') toast("A change couldn't be saved: the note was deleted, or isn't shared with you anymore.");
    else if (r.status === 'invalid') toast(`A change couldn't be saved: ${r.error}.`);
  }

  create(kind) {
    const id = newID();
    this.store.change('note', id, { kind });
    const label = this.home.page === 'label' && this.home.id;
    if (label) this.store.change('member', id, { labels: { [label]: true } });
    this.made = id;
    this.search.value = '';
    location.hash = '#/note/' + id;
  }

  // trash moves a note to the trash, or someone else's off this user's notes.
  async trash(id) {
    const n = this.store.note(id);
    if (n.owner !== this.user.name) {
      const name = n.title || 'this note';
      if (await confirm('Leave', `“${name}” is ${n.owner}'s. It will be gone from your notes, and stay for everyone else.`, 'Leave')) {
        this.store.change('share', id, { user: this.user.name, member: false });
      }
      return;
    }
    this.store.change('note', id, { trashed: true });
    toast('Moved to the trash.', 'Undo', () => this.store.change('note', id, { trashed: false }));
    if (this.note?.id === id) this.back();
  }

  key(e) {
    if (e.key === 'Escape' && this.note && !document.querySelector('dialog, .menu')) {
      if (this.note.escape()) return;
      this.back();
    }
    if (e.ctrlKey || e.metaKey || e.altKey || document.querySelector('dialog') ||
      e.target.closest?.('input, textarea, select')) return;
    if (e.key === '/') this.search.focus();
    else if (e.key === 'n') this.create('text');
    else if (e.key === 'l') this.create('list');
    else return;
    e.preventDefault();
  }

  // reminders shows those whose time has come.
  reminders() {
    const { store } = this;
    const now = Date.now();
    const list = [...store.view.reminders.values()].filter((r) => !r.done && !r.deleted && r.time <= now && store.note(r.note) && !store.note(r.note).trashed)
      .sort((a, b) => a.time - b.time);
    redraw(this.banner, list.slice(0, 3).map((r) => {
      const set = (set) => store.change('reminder', r.id, set);
      const item = store.view.items.get(r.item);
      return h('div', {}, icon('bell'),
        h('a', { href: '#/note/' + r.note, 'data-key': 'r' + r.id }, item?.text || store.note(r.note).title || 'Untitled'),
        h('span', { class: 'quiet' }, when(r.time)),
        button('Snooze', () => set({ time: Date.now() + 3600000 }), { title: 'Remind again in an hour' }),
        button('Done', () => set({ done: true })));
    }), list.length > 3 && h('div', {}, `and ${list.length - 3} more`));
  }

  async signOut() {
    const n = this.store.unsent;
    if (n && !await confirm('Sign out', `${plural(n, 'change')} couldn't be sent yet and will be lost.`, 'Sign out')) return;
    try {
      await del('token');
    } catch (e) {
      if (e.status !== 401) return toast(e.message);
    }
    this.store.queue = [];
    this.store.save();
    location.replace('/');
  }

  link() {
    dialog('Link a device', (close) => linkForm(this.user.name, '', () => close()));
  }
}

start();
