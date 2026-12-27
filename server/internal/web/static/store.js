// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// The page's copy of the notes, and the changes it hasn't sent yet. The rules
// are in docs/design/sync.md.

export function newID() {
  const b = new Uint8Array(16);
  if (globalThis.crypto) crypto.getRandomValues(b);
  else for (let i = 0; i < 16; i++) b[i] = Math.random() * 256; // only in the tests
  let ms = Date.now();
  for (let i = 5; i >= 0; i--) {
    b[i] = ms % 256;
    ms = Math.floor(ms / 256);
  }
  b[6] = (b[6] & 0x0f) | 0x70;
  b[8] = (b[8] & 0x3f) | 0x80;
  const h = [...b].map((x) => x.toString(16).padStart(2, '0')).join('');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

const kinds = ['notes', 'items', 'sections', 'members', 'labels', 'reminders'];
const mostChanges = 500; // in one request, and of characters, as the server takes 32 MB
const mostText = 5e6;
const abandoned = 3 * 60 * 1000; // after this long without a sign of life, a tab is gone

export class Store {
  // send(path, body, signal) does a request, and throws an error with a status
  // if the server refused, or without one if it couldn't be reached.
  constructor({ user, send, storage, now = Date.now }) {
    this.user = user;
    this.send = send;
    this.storage = storage;
    this.now = now;
    this.key = `memillo.queue.${user}.${newID()}`;
    this.epoch = '';
    this.rev = 0;
    this.loaded = false;
    this.offline = false;
    this.queue = []; // {change, sent}
    this.listeners = new Set();
    this.onresult = () => {};
    this.onsignedout = () => {};
    this.forget();
    this.adopt();
  }

  forget() {
    this.rows = Object.fromEntries(kinds.map((k) => [k, new Map()]));
    this.cached = null;
  }

  // --- Unsent changes, kept in the browser until the server has them ---

  save() {
    try {
      if (this.queue.length === 0) this.storage.removeItem(this.key);
      else this.storage.setItem(this.key, JSON.stringify({ at: this.now(), queue: this.queue.map((e) => e.change) }));
      this.unsaved = false;
    } catch {
      this.unsaved = true; // full, or not allowed: closing the tab would lose them
    }
  }

  // release lets the next tab take over what this one hasn't sent.
  release() {
    if (this.queue.length === 0) return;
    this.save();
    try {
      const all = JSON.parse(this.storage.getItem(this.key));
      this.storage.setItem(this.key, JSON.stringify({ ...all, at: 0 }));
    } catch {}
  }

  // adopt takes over changes from tabs that were closed or reloaded.
  adopt() {
    const prefix = `memillo.queue.${this.user}.`;
    const keys = [];
    for (let i = 0; i < this.storage.length; i++) {
      const k = this.storage.key(i);
      if (k.startsWith(prefix) && k !== this.key) keys.push(k);
    }
    for (const k of keys.sort()) {
      let left;
      try {
        left = JSON.parse(this.storage.getItem(k));
      } catch {}
      if (!left || this.now() - left.at < abandoned) continue;
      // They may have been sent already, so they must stay as they are.
      this.queue.push(...left.queue.map((change) => ({ change, sent: true })));
      this.save();
      if (!this.unsaved) this.storage.removeItem(k);
    }
    this.cached = null;
  }

  // checkOwn notices if another tab took over this one's changes, which can
  // happen if the browser froze this one for long.
  checkOwn() {
    if (this.queue.length > 0 && !this.unsaved && this.storage.getItem(this.key) === null) {
      for (const e of this.queue) e.sent = true;
    }
  }

  // --- Making changes ---

  change(type, row, set, base) {
    this.checkOwn();
    const change = { id: newID(), type, row, time: this.now(), set };
    if (base !== undefined) change.base = base;
    this.queue.push({ change, sent: false });
    this.changed(0);
    return row;
  }

  // editText is for text as it's typed: it goes into the last change of the
  // same thing if that can't have been sent yet.
  editText(type, row, field, value, from) {
    this.checkOwn();
    const e = this.queue.findLast((e) => e.change.type === type && e.change.row === row && field in e.change.set);
    if (e && !e.sent && (field !== 'body' || e.change.set.body === from)) {
      e.change.set[field] = value;
      e.change.time = this.now();
      this.changed(700);
    } else {
      this.change(type, row, { [field]: value }, field === 'body' ? from : undefined);
      this.wake(700);
    }
  }

  changed(delay) {
    this.cached = null;
    this.save();
    this.emit();
    this.wake(delay);
  }

  emit() {
    for (const f of this.listeners) f();
  }

  // --- Sending and receiving ---

  async push() {
    let count = 0;
    for (let size = 0; count < Math.min(this.queue.length, mostChanges); count++) {
      const { base, set } = this.queue[count].change;
      size += 300 + (base?.length ?? 0) + (set.body?.length ?? 0) + (set.text?.length ?? 0);
      if (count > 0 && size > mostText) break;
    }
    const now = this.queue.slice(0, count);
    for (const e of now) e.sent = true;
    const answer = await this.send('sync', { epoch: this.epoch, after: this.rev, changes: now.map((e) => e.change) });
    if (answer.results?.length !== now.length) throw new Error('not an answer to what was sent');
    // More may have been added at the end meanwhile, and none taken off.
    this.queue.splice(0, now.length);
    this.take(answer);
    this.save();
    this.emit();
    answer.results.forEach((r, i) => this.onresult(r, now[i].change));
  }

  async pull(wait, signal) {
    const q = `sync?epoch=${this.epoch}&after=${this.rev}&wait=${wait}`;
    const answer = await this.send(q, undefined, signal);
    this.take(answer);
    this.emit();
  }

  take(c) {
    if (!c.epoch) throw new Error('not an answer from Memillo');
    if (c.reset) this.forget();
    this.epoch = c.epoch;
    this.rev = c.rev;
    this.loaded = true;
    for (const kind of kinds) {
      for (const row of c[kind]) this.rows[kind].set(kind === 'members' ? row.note : row.id, row);
    }
    for (const id of c.gone) {
      this.rows.notes.delete(id);
      this.rows.members.delete(id);
      for (const kind of ['items', 'sections', 'reminders']) {
        for (const [k, row] of this.rows[kind]) if (row.note === id) this.rows[kind].delete(k);
      }
    }
    this.cached = null;
  }

  // run keeps in touch with the server until stop.
  async run() {
    let pause = 1000;
    this.due = this.queue.length > 0;
    while (!this.stopped) {
      try {
        if (this.due && this.queue.length > 0) {
          await this.push();
          this.due = this.queue.length > 0;
        } else {
          this.due = false;
          this.poll = new AbortController();
          await this.pull(this.loaded ? 50 : 0, this.poll.signal);
        }
        pause = 1000;
        if (this.offline) {
          this.offline = false;
          this.emit();
        }
      } catch (e) {
        if (this.stopped) return;
        if (e.name === 'AbortError') continue;
        if (e.status === 401) {
          this.stop();
          this.onsignedout();
          return;
        }
        if (!e.status && !e.network) console.error(e);
        this.offline = true;
        this.due = this.queue.length > 0;
        this.emit();
        await new Promise((resolve) => {
          this.retry = resolve;
          setTimeout(resolve, pause);
        });
        pause = Math.min(pause * 2, 30000);
      }
    }
  }

  // wake sends what's waiting, after a delay that begins again with each key.
  wake(delay) {
    clearTimeout(this.timer);
    this.timer = setTimeout(() => {
      this.due = true;
      this.poll?.abort();
    }, delay);
  }

  stop() {
    this.stopped = true;
    clearTimeout(this.timer);
    this.poll?.abort();
    this.retry?.();
  }

  get unsent() {
    return this.queue.length;
  }

  // --- What to show: the server's rows with the unsent changes on top ---

  get view() {
    if (!this.cached) {
      const v = Object.fromEntries(kinds.map((k) => [k, new Map(this.rows[k])]));
      for (const e of this.queue) overlay(v, e.change, this.user);
      this.cached = v;
    }
    return this.cached;
  }

  note(id) {
    return this.view.notes.get(id);
  }

  member(id) {
    return this.view.members.get(id) ?? { note: id, pinned: false, color: '', archived: false, labels: [] };
  }

  // of returns a note's rows of a kind that aren't deleted.
  of(kind, note) {
    return [...this.view[kind].values()].filter((r) => r.note === note && !r.deleted);
  }

  labels() {
    return [...this.view.labels.values()].filter((l) => !l.deleted).sort((a, b) => a.name.localeCompare(b.name));
  }
}

const blank = {
  notes: { title: '', body: '', trashed: 0, members: [] },
  items: { parent: '', section: '', text: '', checked: false, position: 'zzzzi', due: '', deleted: false },
  sections: { name: '', position: 'zzzzi', deleted: false },
  labels: { name: '', deleted: false },
  reminders: { item: '', time: 0, done: false, deleted: false },
};

// overlay does to the rows what the server will do, as far as can be known.
function overlay(v, c, user) {
  const { type, row, set, time } = c;
  const put = (kind, id, more) => v[kind].set(id, { ...v[kind].get(id), ...more });
  const touch = (note) => {
    const n = v.notes.get(note);
    if (n) put('notes', note, { changed: Math.max(n.changed, time) });
  };
  const drop = (note) => {
    v.notes.delete(note);
    v.members.delete(note);
    for (const kind of ['items', 'sections', 'reminders']) {
      for (const [k, r] of v[kind]) if (r.note === note) v[kind].delete(k);
    }
  };
  switch (type) {
    case 'note': {
      const had = v.notes.get(row);
      if (!had && !set.kind) return;
      if (set.deleted) return drop(row);
      const { trashed, ...rest } = set;
      if (!had) {
        v.notes.set(row, { ...blank.notes, id: row, owner: user, created: time, changed: time, ...rest });
        v.members.set(row, { note: row, pinned: false, color: '', archived: false, labels: [] });
      } else {
        put('notes', row, rest);
        if (Object.keys(rest).length) touch(row);
      }
      if (trashed !== undefined) put('notes', row, { trashed: trashed ? time : 0 });
      return;
    }
    case 'item':
    case 'section':
    case 'reminder': {
      const kind = type + 's';
      const had = v[kind].get(row);
      const note = had?.note ?? set.note;
      if (!v.notes.has(note)) return;
      v[kind].set(row, { ...(had ?? { ...blank[kind], id: row, created: time }), ...set });
      if (set.deleted && type !== 'reminder') {
        const by = type === 'item' ? 'parent' : 'section';
        for (const [k, i] of v.items) if (i[by] === row) put('items', k, { [by]: '' });
      }
      if (type !== 'reminder') touch(note);
      return;
    }
    case 'member': {
      const had = v.members.get(row);
      if (!had) return;
      const { labels, ...rest } = set;
      const now = new Set(had.labels);
      for (const [id, on] of Object.entries(labels ?? {})) on ? now.add(id) : now.delete(id);
      put('members', row, { ...rest, labels: [...now] });
      return;
    }
    case 'share': {
      const n = v.notes.get(row);
      if (!n) return;
      if (!set.member && set.user === user && n.owner !== user) return drop(row);
      const others = n.members.filter((m) => m !== set.user);
      put('notes', row, { members: set.member ? [...others, set.user].sort() : others });
      return;
    }
    case 'label': {
      if (!v.labels.has(row) && !set.name) return;
      v.labels.set(row, { ...(v.labels.get(row) ?? { ...blank.labels, id: row }), ...set });
      if (set.deleted) {
        for (const [k, m] of v.members) {
          if (m.labels.includes(row)) put('members', k, { labels: m.labels.filter((l) => l !== row) });
        }
      }
    }
  }
}
