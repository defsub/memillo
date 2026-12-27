// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import { plain } from './markdown.js';
import { arrange, byPosition } from './position.js';
import { button, confirm, dialog, due, h, icon, iconButton, menu, plural, when } from './ui.js';

const fold = new WeakMap();
// folded is a row's text to search in, without case and accents.
function folded(row, text) {
  if (!fold.has(row)) fold.set(row, simple(text));
  return fold.get(row);
}
export const simple = (s) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();

// Home shows notes as cards.
export class Home {
  constructor(app) {
    this.app = app;
    this.element = h('div', { class: 'home' });
    this.page = '';
    this.id = '';
    this.more = new IntersectionObserver((e) => {
      if (!e.some((x) => x.isIntersecting)) return;
      this.limit += 60;
      this.draw();
    }, { rootMargin: '600px' });
  }

  get grid() {
    return localStorage.getItem('memillo.layout') !== 'list';
  }

  get address() {
    return '#/' + [this.page, this.id].filter(Boolean).join('/');
  }

  show(page, id) {
    this.page = page;
    this.id = id;
    this.limit = 60;
    this.app.search.value = '';
    this.element.parentElement?.scrollTo(0, 0);
    this.draw();
  }

  // later draws soon, but not for each key that's typed in a note.
  later() {
    this.timer ??= setTimeout(() => this.draw(), this.app.note ? 300 : 0);
  }

  notes(words) {
    const { store } = this.app;
    const v = store.view;
    let list = [...v.notes.values()];
    if (words.length > 0) {
      const items = Map.groupBy([...v.items.values()].filter((i) => !i.deleted), (i) => i.note);
      list = list.filter((n) => {
        if (n.trashed) return false;
        const labels = store.member(n.id).labels.map((l) => simple(v.labels.get(l)?.name ?? '')).join('\n');
        const text = [folded(n, n.title + '\n' + n.body), labels, ...(items.get(n.id) ?? []).map((i) => folded(i, i.text))].join('\n');
        return words.every((w) => text.includes(w));
      });
    } else if (this.page === 'label') {
      const name = v.labels.get(this.id)?.name;
      const ids = store.labels().filter((l) => l.id === this.id || l.name.startsWith(name + '/')).map((l) => l.id);
      list = list.filter((n) => !n.trashed && store.member(n.id).labels.some((l) => ids.includes(l)));
    } else if (this.page === 'reminders') {
      const times = new Map();
      for (const r of v.reminders.values()) {
        if (!r.deleted && !r.done) times.set(r.note, Math.min(r.time, times.get(r.note) ?? Infinity));
      }
      return list.filter((n) => !n.trashed && times.has(n.id)).sort((a, b) => times.get(a.id) - times.get(b.id));
    } else {
      list = list.filter((n) => (this.page === 'trash' ? n.trashed : !n.trashed && store.member(n.id).archived === (this.page === 'archive')));
    }
    return list.sort((a, b) => b.changed - a.changed);
  }

  draw() {
    clearTimeout(this.timer);
    this.timer = undefined;
    const { app } = this;
    const { store } = app;
    const words = simple(app.search.value).split(/\s+/).filter(Boolean);
    if (this.page === 'settings' && words.length === 0) return;
    if (!store.loaded && store.unsent === 0) {
      this.element.replaceChildren(h('p', { class: 'center' }, store.offline ? "The server can't be reached. Trying again…" : 'Loading…'));
      return;
    }
    const list = this.notes(words);
    const shown = list.slice(0, this.limit);
    const pinned = words.length || ['trash', 'reminders'].includes(this.page) ? [] : shown.filter((n) => store.member(n.id).pinned);
    const rest = shown.filter((n) => !pinned.includes(n));
    this.items = Map.groupBy([...store.view.items.values()].filter((i) => !i.deleted), (i) => i.note);
    this.reminders = Map.groupBy([...store.view.reminders.values()].filter((r) => !r.deleted && !r.done), (r) => r.note);
    const focus = this.element.contains(document.activeElement) ? document.activeElement.getAttribute('href') : null;

    this.more.disconnect();
    const end = h('div');
    this.element.replaceChildren(...[
      this.heading(words, list.length),
      list.length === 0 && h('p', { class: 'center' }, words.length ? 'Nothing found.' : {
        trash: 'The trash is empty.', archive: 'Nothing is archived.', label: 'No notes have this label.', reminders: 'No reminders are set.',
      }[this.page] ?? 'No notes yet. Make a list or a note with the buttons below.'),
      pinned.length > 0 && h('h2', { class: 'quiet' }, 'Pinned'), this.cards(pinned),
      pinned.length > 0 && rest.length > 0 && h('h2', { class: 'quiet' }, 'Others'), this.cards(rest), end,
    ].filter(Boolean));
    if (list.length > this.limit) this.more.observe(end);
    if (focus) this.element.querySelector(`a[href="${CSS.escape(focus)}"]`)?.focus({ preventScroll: true });
  }

  heading(words, count) {
    const { store } = this.app;
    if (words.length > 0) return h('div', { class: 'heading' }, h('h1', {}, plural(count, 'note') + ' found'));
    if (this.page === 'trash') {
      const mine = this.notes([]).filter((n) => n.owner === store.user);
      return h('div', { class: 'heading' }, h('h1', {}, 'Trash'), h('span', { class: 'quiet' }, 'Notes are deleted after 30 days here.'),
        mine.length > 0 && button('Empty', async () => {
          if (await confirm('Empty the trash', `${plural(mine.length, 'note')} will be deleted for good.`, 'Delete')) {
            for (const n of mine) store.change('note', n.id, { deleted: true });
          }
        }));
    }
    if (this.page === 'label') {
      const label = store.view.labels.get(this.id);
      if (!label || label.deleted) return h('div', { class: 'heading' }, h('h1', {}, 'This label was deleted'));
      return h('div', { class: 'heading' }, h('h1', {}, label.name), iconButton('more', 'Rename or delete', (e) => menu(e.currentTarget, [
        ['Rename', () => this.rename(label), 'edit'],
        ['Delete', async () => {
          if (await confirm('Delete label', `“${label.name}” is taken off its notes. The notes stay.`, 'Delete')) {
            store.change('label', label.id, { deleted: true });
            location.hash = '#/';
          }
        }, 'trash']])));
    }
    const title = { archive: 'Archive', reminders: 'Reminders' }[this.page];
    return title && h('div', { class: 'heading' }, h('h1', {}, title));
  }

  rename(label) {
    dialog('Rename label', (close) => h('form', {
      onsubmit: (e) => {
        e.preventDefault();
        const name = e.target.name.value.trim();
        if (name && name !== label.name) this.app.store.change('label', label.id, { name });
        close();
      },
    }, h('input', { name: 'name', value: label.name, maxlength: 333, autofocus: true, 'aria-label': 'Name' }),
    h('footer', {}, h('button', { class: 'primary' }, 'Rename'))));
  }

  // cards puts each card in the shortest column, so that they read left to
  // right, the latest first.
  cards(notes) {
    if (notes.length === 0) return null;
    const width = this.element.clientWidth || 800;
    const n = this.grid ? Math.max(1, Math.min(6, Math.floor(width / 230))) : 1;
    const columns = Array.from({ length: n }, () => ({ height: 0, e: h('div') }));
    for (const note of notes) {
      const c = this.card(note);
      const to = columns.reduce((a, b) => (b.height < a.height ? b : a));
      to.height += 3 + c.textContent.length / 30 + c.querySelectorAll('li').length;
      to.e.append(c);
    }
    return h('div', { class: this.grid ? 'cards' : 'cards wide' }, columns.map((c) => c.e));
  }

  card(n) {
    const { store, user } = this.app;
    const m = store.member(n.id);
    const items = (this.items.get(n.id) ?? []).sort(byPosition);
    const open = arrange(items, store.of('sections', n.id).sort(byPosition)).filter((r) => r.item);
    const max = 8;
    const text = plain(n.body.slice(0, 700));
    const next = (this.reminders.get(n.id) ?? []).sort((a, b) => a.time - b.time)[0];
    const others = n.owner === user.name ? n.members : [n.owner];
    const chips = [
      this.app.search.value && m.archived && h('span', { class: 'chip' }, 'archived'),
      next && h('span', { class: next.time < Date.now() ? 'chip late' : 'chip' }, icon('bell'), when(next.time)),
      others.length > 0 && h('span', { class: 'chip' }, icon('share'), others.join(', ')),
      ...m.labels.map((l) => store.view.labels.get(l)).filter((l) => l && !l.deleted).map((l) => h('span', { class: 'chip' }, l.name)),
    ].filter(Boolean);
    const link = n.trashed ? {} : { href: '#/note/' + n.id };
    return h('article', { class: `card c-${m.color || 'none'}`, 'aria-current': this.app.note?.id === n.id ? 'true' : undefined },
      h('a', { ...link, class: 'open' }, h('h3', {}, n.title || (text || items.length ? '' : 'Untitled')),
        text && h('p', {}, text.length > 400 ? text.slice(0, 400) + '…' : text),
        open.length > 0 && h('ul', {}, open.slice(0, max).map(({ item, sub }) => h('li', { class: sub ? 'sub' : undefined }, item.text, item.due && due(item.due)))),
        items.length > 0 && (open.length > max || open.length < items.length) && h('p', { class: 'quiet' }, [
          open.length > max && `${open.length - max} more`, open.length < items.length && `${items.length - open.length} checked`,
        ].filter(Boolean).join(', ')),
        chips.length > 0 && h('div', { class: 'chips' }, chips)),
      n.trashed
        ? n.owner === user.name && h('footer', {}, button('Restore', () => store.change('note', n.id, { trashed: false })),
          button('Delete', async () => {
            if (await confirm('Delete for good', `“${n.title || 'Untitled'}” can't be brought back.`, 'Delete')) store.change('note', n.id, { deleted: true });
          }))
        : iconButton('pin', m.pinned ? 'Unpin' : 'Pin', () => store.change('member', n.id, { pinned: !m.pinned }), { 'aria-pressed': String(m.pinned) }));
  }
}
