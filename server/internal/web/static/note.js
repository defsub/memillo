// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import { get } from './api.js';
import { moved } from './cursor.js';
import { simple } from './home.js';
import { render } from './markdown.js';
import { arrange, between, byPosition } from './position.js';
import { newID } from './store.js';
import { button, dialog, due, h, icon, iconButton, isoDay, menu, plural, redraw, toast, when } from './ui.js';

const colors = ['', 'red', 'orange', 'yellow', 'green', 'teal', 'blue', 'purple', 'pink', 'brown', 'gray'];

// Text shows a field of a note in an input or textarea. "shown" is the text
// that both the box and the store have had; edits are made to that.
class Text {
  constructor(store, id, field, element) {
    Object.assign(this, { store, id, field, element });
    this.shown = element.value = store.note(id)[field];
    element.addEventListener('input', (e) => {
      if (!e.isComposing) this.save();
      this.fit();
    });
    element.addEventListener('compositionend', () => this.save());
    element.addEventListener('compositionstart', () => (this.composing = true));
  }

  save() {
    this.composing = false;
    const { value } = this.element;
    if (value === this.shown) return;
    const from = this.shown;
    this.shown = value;
    this.store.editText('note', this.id, this.field, value, from);
  }

  // update shows what others wrote, and leaves the cursor where it was.
  update() {
    const now = this.store.note(this.id)[this.field];
    const e = this.element;
    if (this.composing || now === this.shown || e.value !== this.shown) return;
    const at = [moved(this.shown, now, e.selectionStart), moved(this.shown, now, e.selectionEnd)];
    this.shown = e.value = now;
    if (document.activeElement === e) e.setSelectionRange(...at);
    this.fit();
  }

  fit() {
    const e = this.element;
    if (e.tagName !== 'TEXTAREA' || CSS.supports('field-sizing', 'content')) return;
    const scroller = e.closest('.scroll');
    const top = scroller?.scrollTop;
    e.style.height = 'auto';
    e.style.height = `${e.scrollHeight + 2}px`;
    if (scroller) scroller.scrollTop = top;
  }
}

export class NotePane {
  constructor(app, id) {
    this.app = app;
    this.store = app.store;
    this.id = id;
    const note = this.store.note(id);
    this.isNew = app.made === id;
    this.bar = h('div', { class: 'bar' });
    this.title = h('input', { class: 'title', placeholder: 'Title', 'aria-label': 'Title', maxlength: 333, autocomplete: 'off' });
    this.body = h('textarea', {
      class: 'text', placeholder: 'Write in Markdown', 'aria-label': 'Text', maxlength: 690000, rows: 6,
      onkeydown: (e) => this.textKey(e),
    });
    this.texts = [new Text(this.store, id, 'title', this.title), new Text(this.store, id, 'body', this.body)];
    this.title.addEventListener('keydown', (e) => {
      if (e.key !== 'Enter' || e.isComposing) return;
      e.preventDefault();
      if (this.store.note(id).kind === 'list') this.adder.focus();
      else this.edit();
    });
    this.reading = h('div', { class: 'markdown', onclick: (e) => {
      if (!e.target.closest('a, input') && getSelection().isCollapsed) this.edit();
    } });
    this.format = h('div', { class: 'format', role: 'toolbar', 'aria-label': 'Formatting' }, [
      ['bold', 'Bold', () => this.wrap('**')], ['italic', 'Italic', () => this.wrap('*')], ['heading', 'Heading', () => this.prefix('## ')],
      ['list', 'List', () => this.prefix('- ')], ['task', 'Checkbox', () => this.prefix('- [ ] ')], ['code', 'Code', () => this.wrap('`')],
      ['link', 'Link', () => this.wrap('[', '](https://)')],
    ].map(([i, name, run]) => iconButton(i, name, run, { onpointerdown: (e) => e.preventDefault() })),
    button('Done', () => this.read()));
    this.list = new List(this);
    this.adder = this.list.input;
    this.foot = h('p', { class: 'quiet foot' });
    this.element = h('div', { class: 'note' }, this.bar,
      h('div', { class: 'scroll' }, this.title, this.format, this.body, this.reading, this.list.element, this.foot));
    this.editing = note.kind === 'text' && !note.body && !note.trashed;
    this.kind = note.kind;
    this.awake = () => this.shopping && document.visibilityState === 'visible' && this.wake();
    document.addEventListener('visibilitychange', this.awake);
    if (this.isNew) setTimeout(() => this.title.focus());
  }

  flush() {
    for (const t of this.texts) t.save();
  }

  close() {
    this.closed = true;
    this.shop(false);
    document.removeEventListener('visibilitychange', this.awake);
    const n = this.store.note(this.id);
    if (!n) return;
    this.flush();
    // A new note that nothing was written in isn't worth keeping.
    if (this.isNew && !n.title && !this.store.note(this.id).title && !this.store.note(this.id).body && !n.members.length &&
      this.store.of('items', this.id).length === 0 && this.store.of('sections', this.id).length === 0) {
      this.store.change('note', this.id, { deleted: true });
    }
    this.app.made = null;
  }

  // escape leaves what is open inside the note, and says if there was something.
  escape() {
    if (this.shopping) this.shop(false);
    else if (this.editing && this.store.note(this.id).body) this.read();
    else return false;
    this.update();
    return true;
  }

  update() {
    const { store, app } = this;
    const n = store.note(this.id);
    if (!n) {
      if (this.closed) return;
      this.closed = true;
      app.note = app.open = null;
      toast('This note was deleted, or is no longer shared with you.');
      app.back();
      return;
    }
    const m = store.member(this.id);
    if (this.kind !== n.kind) this.editing = false; // it was turned into the other
    this.kind = n.kind;
    this.element.className = `note c-${m.color || 'none'}${this.shopping ? ' shopping' : ''}`;
    for (const t of this.texts) t.update();
    const off = !!n.trashed;
    this.title.disabled = this.body.disabled = off;
    this.body.hidden = this.format.hidden = !this.editing || off;
    this.reading.hidden = !this.body.hidden || !n.body;
    if (!this.reading.hidden && this.drawn !== n.body + off) {
      this.drawn = n.body + off;
      this.reading.replaceChildren(render(n.body, off ? undefined : (line, on) => this.tick(line, on)));
    }
    this.list.element.hidden = n.kind !== 'list';
    if (n.kind === 'list') this.list.update();
    this.drawBar(n, m);
    const others = [n.owner, ...n.members].filter((u) => u !== app.user.name);
    this.foot.textContent = [`Changed ${when(n.changed)}`, others.length && `shared with ${others.join(', ')}`].filter(Boolean).join(', ');
    if (!this.fitted) {
      this.fitted = true;
      setTimeout(() => this.texts[1].fit());
    }
  }

  drawBar(n, m) {
    const { store, id } = this;
    const mine = (set) => store.change('member', id, set);
    const key = (k) => ({ 'data-key': k });
    if (this.shopping) {
      redraw(this.bar, h('strong', {}, n.title || 'List'), h('span', { class: 'fill' }),
        button('Done shopping', () => { this.shop(false); this.update(); }, key('shop')));
      return;
    }
    if (n.trashed) {
      redraw(this.bar, iconButton('back', 'Back', () => this.app.back()), 'In the trash', h('span', { class: 'fill' }),
        n.owner === this.app.user.name && button('Restore', () => store.change('note', id, { trashed: false })));
      return;
    }
    const reminders = store.of('reminders', id).filter((r) => !r.done && !r.item);
    redraw(this.bar, iconButton('back', 'Back', () => this.app.back(), key('back')), h('span', { class: 'fill' }),
      n.kind === 'list' && iconButton('cart', 'Shopping view: large, and the screen stays on', () => { this.shop(true); this.update(); }, key('shop')),
      n.kind === 'text' && !this.editing && iconButton('edit', 'Edit', () => this.edit(), key('edit')),
      iconButton('pin', m.pinned ? 'Unpin' : 'Pin', () => mine({ pinned: !m.pinned }), { 'aria-pressed': String(m.pinned), ...key('pin') }),
      iconButton('bell', 'Remind me', () => this.remind(''), { 'aria-pressed': String(reminders.length > 0), ...key('bell') }),
      iconButton('share', 'Share', () => this.share(), { 'aria-pressed': String(n.members.length > 0), ...key('share') }),
      iconButton('more', 'More', (e) => menu(e.currentTarget, [
        ['Color', () => this.color(), 'color'],
        ['Labels', () => this.labels(), 'label'],
        [m.archived ? 'Take out of the archive' : 'Archive', () => {
          mine({ archived: !m.archived });
          toast(m.archived ? 'Taken out of the archive.' : 'Archived.', 'Undo', () => mine({ archived: m.archived }));
          if (!m.archived) this.app.back();
        }, 'archive'],
        null,
        n.kind === 'list' && !this.editing && [n.body ? 'Edit the text' : 'Add a text', () => this.edit(), 'edit'],
        n.kind === 'list' && ['Add a section', () => this.list.addSection(), 'add'],
        n.kind === 'list' ? ['Turn into a note', () => this.toText(), 'note'] : ['Turn into a list', () => this.toList(), 'task'],
        ['Earlier versions', () => this.versions(), 'back'],
        null,
        [n.owner === this.app.user.name ? 'Move to the trash' : 'Leave', () => this.app.trash(id), 'trash'],
      ]), key('more')));
  }

  // --- Text ---

  edit() {
    if (this.store.note(this.id).trashed) return;
    this.editing = true;
    this.update();
    this.texts[1].fit();
    this.body.focus();
  }

  read() {
    this.flush();
    this.editing = false;
    this.update();
  }

  // insert replaces the selection in a way that the browser can undo.
  insert(text) {
    this.body.focus();
    if (!document.execCommand('insertText', false, text)) {
      this.body.setRangeText(text, this.body.selectionStart, this.body.selectionEnd, 'end');
      this.body.dispatchEvent(new InputEvent('input'));
    }
  }

  wrap(before, after = before) {
    const b = this.body;
    const [from, to] = [b.selectionStart, b.selectionEnd];
    this.insert(before + b.value.slice(from, to) + after);
    b.setSelectionRange(from + before.length, to + before.length);
  }

  prefix(mark) {
    const b = this.body;
    const from = b.value.lastIndexOf('\n', b.selectionStart - 1) + 1;
    const next = b.value.indexOf('\n', b.selectionEnd);
    const to = next < 0 ? b.value.length : next;
    const lines = b.value.slice(from, to).split('\n');
    const off = lines.every((l) => l.startsWith(mark));
    b.setSelectionRange(from, to);
    this.insert(lines.map((l) => (off ? l.slice(mark.length) : mark + l)).join('\n'));
  }

  textKey(e) {
    if (e.isComposing) return;
    if ((e.ctrlKey || e.metaKey) && (e.key === 'b' || e.key === 'i')) {
      e.preventDefault();
      this.wrap(e.key === 'b' ? '**' : '*');
    }
    const b = this.body;
    if (e.key !== 'Enter' || e.shiftKey || b.selectionStart !== b.selectionEnd) return;
    // Enter goes on with a list, and ends it on an empty item.
    const from = b.value.lastIndexOf('\n', b.selectionStart - 1) + 1;
    const m = /^(\s*)(?:([-*+])|(\d+)([.)])) (\[[ xX]\] )?/.exec(b.value.slice(from, b.selectionStart));
    if (!m) return;
    e.preventDefault();
    if (b.value.slice(from, b.selectionStart) === m[0]) {
      b.setSelectionRange(from, b.selectionStart);
      this.insert('\n');
    } else this.insert(`\n${m[1]}${m[2] ?? Number(m[3]) + 1 + m[4]} ${m[5] ? '[ ] ' : ''}`);
  }

  setBody(body) {
    this.flush();
    this.store.editText('note', this.id, 'body', body, this.store.note(this.id).body);
  }

  tick(line, on) {
    const lines = this.store.note(this.id).body.split('\n');
    lines[line] = lines[line].replace(/\[[ xX]\]/, on ? '[x]' : '[ ]');
    this.setBody(lines.join('\n'));
  }

  // --- Between a note and a list ---

  toList() {
    this.flush();
    const { store, id } = this;
    const body = store.note(id).body;
    store.change('note', id, { kind: 'list', body: '' }, body);
    let position = '';
    let section = '';
    let parent = '';
    let sectionAt = '';
    for (const line of body.split('\n')) {
      if (!line.trim()) continue;
      position = between(position, '');
      const head = /^#{1,6}\s+(.*)$/.exec(line);
      if (head && head[1].length <= 300) {
        section = newID();
        parent = '';
        sectionAt = between(sectionAt, '');
        store.change('section', section, { note: id, name: head[1], position: sectionAt });
        continue;
      }
      const m = /^(\s*)(?:[-*+]|\d+[.)])?\s*(?:\[([ xX])\]\s*)?(.*)$/.exec(line);
      const under = m[1] && parent;
      const item = newID();
      // A very long line is split over items, as it wouldn't fit in one.
      for (const [i, text] of (m[3].match(/[^]{1,6000}/g) ?? [line.trim()]).entries()) {
        store.change('item', i ? newID() : item, { note: id, text, checked: !!m[2] && m[2] !== ' ', section: under ? '' : section, parent: under || '', position });
        position = between(position, '');
      }
      if (!under) parent = item;
    }
  }

  toText() {
    this.flush();
    const { store, id } = this;
    const { body } = store.note(id);
    const items = store.of('items', id).sort(byPosition);
    const out = body ? [body, ''] : [];
    const add = (section) => {
      for (const i of items.filter((i) => !i.parent && i.section === section)) {
        for (const [x, indent] of [[i, ''], ...items.filter((c) => c.parent === i.id).map((c) => [c, '    '])]) {
          out.push(`${indent}- [${x.checked ? 'x' : ' '}] ${x.text.replace(/\n/g, ' ')}${x.due ? ` (due ${x.due})` : ''}`);
        }
      }
    };
    add('');
    for (const s of store.of('sections', id).sort(byPosition)) {
      out.push(...(out.length ? [''] : []), `## ${s.name}`, '');
      add(s.id);
    }
    store.change('note', id, { kind: 'text', body: out.join('\n') }, body);
    for (const i of items) store.change('item', i.id, { deleted: true });
    for (const s of store.of('sections', id)) store.change('section', s.id, { deleted: true });
  }

  // --- Dialogs ---

  color() {
    const now = this.store.member(this.id).color;
    dialog('Color', (close) => h('div', { class: 'colors' }, colors.map((c) => h('button', {
      type: 'button', class: `c-${c || 'none'}`, title: c || 'none', 'aria-label': c || 'none', 'aria-pressed': String(c === now),
      onclick: () => {
        this.store.change('member', this.id, { color: c });
        close();
      },
    }, c === now && icon('check')))));
  }

  labels() {
    const { store, id } = this;
    dialog('Labels', () => {
      const list = h('div', { class: 'stack' });
      const set = (label, on) => store.change('member', id, { labels: { [label]: on } });
      const draw = () => redraw(list, store.labels().map((l) => h('label', { class: 'line' },
        h('input', { type: 'checkbox', checked: store.member(id).labels.includes(l.id), 'data-key': l.id, onchange: (e) => set(l.id, e.target.checked) }), l.name)));
      draw();
      return [list, h('form', {
        class: 'line',
        onsubmit: (e) => {
          e.preventDefault();
          const name = e.target.name.value.trim();
          if (!name) return;
          const known = store.labels().find((l) => l.name.toLowerCase() === name.toLowerCase());
          set(known?.id ?? store.change('label', newID(), { name }), true);
          e.target.reset();
          draw();
        },
      }, h('input', { name: 'name', placeholder: 'New label', maxlength: 333, autocomplete: 'off', 'aria-label': 'New label' }), h('button', {}, 'Add'))];
    });
  }

  share() {
    const { store, id, app } = this;
    dialog('Share', (close) => {
      const list = h('div', { class: 'stack' });
      const set = (user, member) => store.change('share', id, { user, member });
      const draw = () => {
        const n = store.note(id);
        if (!n) return close();
        const own = n.owner === app.user.name;
        redraw(list, h('p', {}, own ? 'People on this server who can see and change this note:' : `This is ${n.owner}'s. They choose who has it.`),
          n.members.map((u) => h('div', { class: 'line' }, h('span', { class: 'fill' }, u), own && button('Remove', () => { set(u, false); draw(); }))),
          own && h('form', {
            class: 'line',
            onsubmit: (e) => {
              e.preventDefault();
              const user = e.target.user.value.trim();
              if (user === app.user.name) return toast('That is you.');
              if (user) set(user, true);
              draw();
            },
          }, h('input', { name: 'user', placeholder: 'Their user name', autocapitalize: 'none', autocomplete: 'off', 'data-key': 'user', autofocus: true, 'aria-label': 'User name' }),
          h('button', {}, 'Share')));
      };
      draw();
      const stop = () => (list.isConnected ? draw() : store.listeners.delete(stop));
      store.listeners.add(stop);
      return list;
    });
  }

  remind(item) {
    const { store, id } = this;
    dialog('Remind me', (close) => {
      const now = store.of('reminders', id).find((r) => r.item === item && !r.done);
      const at = (days, hour) => new Date(new Date().getFullYear(), new Date().getMonth(), new Date().getDate() + days, hour);
      const local = (d) => `${isoDay(d)}T${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
      const input = h('input', { type: 'datetime-local', required: true, value: local(new Date(now?.time ?? at(1, 9))), 'aria-label': 'When' });
      const set = (time) => {
        if (now) store.change('reminder', now.id, { time });
        else store.change('reminder', newID(), { note: id, item, time });
        toast(`You'll be reminded ${when(time)}, while this page is open.`);
        close();
      };
      return h('form', { onsubmit: (e) => { e.preventDefault(); set(new Date(input.value).getTime()); } },
        h('div', { class: 'line wrap' }, new Date().getHours() < 18 && button('This evening', () => set(at(0, 18).getTime())),
          button('Tomorrow', () => set(at(1, 9).getTime())), button('Next week', () => set(at(7, 9).getTime()))),
        input,
        h('footer', {}, now && button('No reminder', () => { store.change('reminder', now.id, { deleted: true }); close(); }), h('button', { class: 'primary' }, 'Set')));
    });
  }

  async versions() {
    this.flush();
    let list;
    try {
      list = await get(`notes/${this.id}/versions`);
    } catch (e) {
      return toast(e.message);
    }
    dialog('Earlier versions', (close) => {
      if (list.length === 0) return h('p', {}, 'There are none yet. They are kept as the title and text change; items have none.');
      const view = h('div', { class: 'markdown old' });
      let v;
      const show = (i) => {
        v = list[i];
        view.replaceChildren(h('h1', {}, v.title || 'Untitled'), render(v.body));
      };
      show(0);
      return [h('select', { 'aria-label': 'Version', onchange: (e) => show(e.target.value) },
        list.map((x, i) => h('option', { value: i }, `until ${when(x.time)}, then changed by ${x.user}`))), view,
      h('footer', {}, button('Bring back', () => {
        this.store.change('note', this.id, { title: v.title, body: v.body }, this.store.note(this.id).body);
        toast('Brought back. What was there before is an earlier version now.');
        close();
      }, { class: 'primary' }))];
    });
  }

  // --- Shopping ---

  shop(on) {
    this.shopping = on;
    if (on) this.wake();
    else {
      this.lock?.release();
      this.lock = null;
    }
  }

  async wake() {
    try {
      const lock = await navigator.wakeLock.request('screen');
      if (this.shopping) this.lock = lock;
      else lock.release();
    } catch {
      if (!navigator.wakeLock) toast("This browser can't keep the screen on; that needs HTTPS.");
    }
  }
}

// List is the items of a note.
class List {
  constructor(pane) {
    this.pane = pane;
    this.store = pane.store;
    this.id = pane.id;
    this.input = h('input', {
      class: 'item', placeholder: 'Add an item', 'aria-label': 'Add an item', maxlength: 6000, autocomplete: 'off', enterkeyhint: 'enter',
      role: 'combobox', 'aria-expanded': 'false', 'aria-controls': 'suggestions',
      oninput: () => this.suggest(), onfocus: () => this.suggest(), onblur: () => setTimeout(() => this.suggest(), 150),
      onkeydown: (e) => this.addKey(e),
      onpaste: (e) => {
        const lines = e.clipboardData.getData('text').split('\n').map((l) => l.replace(/^\s*(?:[-*+•]\s+)?(?:\[[ xX]?\]\s*)?/, '').trim()).filter(Boolean);
        if (lines.length < 2) return;
        e.preventDefault();
        for (const l of lines) for (const part of l.match(/[^]{1,6000}/g)) this.add(part, true);
        toast(`${plural(lines.length, 'item')} added.`);
      },
    });
    this.section = h('select', { 'aria-label': 'Section' });
    this.choices = h('div', { class: 'suggestions', id: 'suggestions', role: 'listbox' });
    this.rows = h('div', { class: 'rows' });
    this.checked = h('div', { class: 'rows checked' });
    this.element = h('div', { class: 'list' },
      h('div', { class: 'adder' }, icon('add'), this.input, this.section, this.choices), this.rows, this.checked);
  }

  update() {
    if (this.dragging) return; // it draws when it's dropped
    const { store, id } = this;
    const off = !!store.note(id).trashed;
    this.input.parentElement.hidden = off;
    const items = store.of('items', id).sort(byPosition);
    this.sections = store.of('sections', id).sort(byPosition);
    const known = new Set(this.sections.map((s) => s.id));
    const open = items.filter((i) => !i.checked);

    this.flat = arrange(items, this.sections);

    redraw(this.rows, this.flat.map((r) => (r.head ? this.head(r.head, off) : this.row(r.item, r.sub, off))),
      open.length === 0 && items.length > 0 && h('p', { class: 'center' }, 'All done.'));
    const done = items.filter((i) => i.checked);
    const hide = localStorage.getItem('memillo.hidechecked') === '1';
    redraw(this.checked, done.length > 0 && h('div', { class: 'head' },
      h('button', { type: 'button', class: 'fold', 'aria-expanded': String(!hide), 'data-key': 'fold', onclick: () => {
        localStorage.setItem('memillo.hidechecked', hide ? '0' : '1');
        this.update();
      } }, icon('down'), `Checked (${done.length})`), h('span', { class: 'fill' }),
      !off && iconButton('more', 'Uncheck or delete all', (e) => menu(e.currentTarget, [
        ['Uncheck all', () => this.each(done, { checked: false }, { checked: true }, 'unchecked'), 'back'],
        ['Delete checked', () => this.each(done, { deleted: true }, { deleted: false }, 'deleted'), 'trash'],
      ]), { 'data-key': 'all' })),
    !hide && done.map((i) => this.row(i, !!i.parent, off)));

    const at = this.section.value;
    this.section.hidden = this.sections.length === 0;
    if (document.activeElement !== this.section) {
      this.section.replaceChildren(h('option', { value: '' }, 'No section'), ...this.sections.map((s) => h('option', { value: s.id }, s.name)));
      this.section.value = known.has(at) ? at : '';
    }
    this.suggest();
  }

  each(items, set, back, what) {
    for (const i of items) this.store.change('item', i.id, set);
    toast(`${plural(items.length, 'item')} ${what}.`, 'Undo', () => {
      for (const i of items) this.store.change('item', i.id, { note: this.id, text: i.text, parent: i.parent, ...back });
    });
  }

  row(i, sub, off) {
    const alarm = this.store.of('reminders', this.id).find((r) => r.item === i.id && !r.done);
    return h('div', { class: `row${sub ? ' sub' : ''}${i.checked ? ' done' : ''}`, 'data-id': i.id },
      !off && !i.checked && h('button', {
        type: 'button', class: 'icon drag', title: 'Drag, or use the arrow keys', 'aria-label': `Move ${i.text}`, 'data-key': 'd' + i.id,
        onpointerdown: (e) => this.drag(e, i), onkeydown: (e) => this.dragKey(e, i),
      }, icon('drag')),
      h('button', { type: 'button', class: 'tick', role: 'checkbox', 'aria-checked': String(i.checked), 'aria-label': i.text, disabled: off, 'data-key': 'c' + i.id, onclick: () => this.check(i) },
        h('span', { class: 'box' }, icon('check'))),
      // Beside the button, so that a stray tap on it checks nothing.
      h('div', { class: 'said' }, h('span', { class: 'words' }, i.text), i.due && due(i.due), alarm && h('span', { class: 'chip' }, icon('bell'), when(alarm.time))),
      !off && iconButton('more', `Edit ${i.text}`, () => this.edit(i), { 'data-key': 'm' + i.id }));
  }

  head(s, off) {
    return h('div', { class: 'head', 'data-id': s.id }, h('h3', {}, s.name), h('span', { class: 'fill' }),
      !off && iconButton('add', `Add to ${s.name}`, () => { this.section.value = s.id; this.input.focus(); }, { 'data-key': 'a' + s.id }),
      !off && iconButton('more', `Section ${s.name}`, (e) => {
        const n = this.sections.findIndex((x) => x.id === s.id);
        const at = (k) => this.sections[k]?.position ?? '';
        const set = (set) => this.store.change('section', s.id, set);
        menu(e.currentTarget, [
          ['Rename', () => this.name('Rename section', s.name, (name) => set({ name })), 'edit'],
          n > 0 && ['Move up', () => set({ position: between(at(n - 2), at(n - 1)) }), 'down'],
          n < this.sections.length - 1 && ['Move down', () => set({ position: between(at(n + 1), at(n + 2)) }), 'down'],
          ['Delete, keep its items', () => set({ deleted: true }), 'trash'],
        ]);
      }, { 'data-key': 's' + s.id }));
  }

  name(title, value, then) {
    return dialog(title, (close) => h('form', { onsubmit: (e) => {
      e.preventDefault();
      const name = e.target.name.value.trim();
      if (name) then(name);
      close(name);
    } }, h('input', { name: 'name', value, maxlength: 333, autofocus: true, autocomplete: 'off', placeholder: 'Such as Dairy', 'aria-label': 'Name' }),
    h('footer', {}, h('button', { class: 'primary' }, 'Save'))));
  }

  addSection() {
    let id = '';
    return this.name('New section', '', (name) => {
      id = this.store.change('section', newID(), { note: this.id, name, position: between(this.sections.at(-1)?.position ?? '', '') });
    }).then(() => id);
  }

  check(i) {
    const on = !i.checked;
    // What belongs to it goes with it.
    const all = [i, ...(on ? this.store.of('items', this.id).filter((c) => c.parent === i.id && !c.checked) : [])];
    for (const x of all) this.store.change('item', x.id, { checked: on });
    if (on) toast(`Checked: ${i.text}`, 'Undo', () => all.forEach((x) => this.store.change('item', x.id, { checked: false })));
  }

  // --- Adding ---

  end(section) {
    return between(this.store.of('items', this.id).filter((i) => !i.parent && i.section === section).map((i) => i.position).sort().at(-1) ?? '', '');
  }

  // past finds an item by its text: one that's there if possible, or else the
  // latest that was deleted.
  past(text) {
    const want = simple(text.trim());
    const rank = (i) => (i.deleted ? 0 : i.checked ? 1 : 2);
    return [...this.store.view.items.values()].filter((i) => i.note === this.id && simple(i.text.trim()) === want)
      .sort((a, b) => rank(b) - rank(a) || b.created - a.created)[0];
  }

  add(text, again = false) {
    text = text.trim();
    if (!text) return;
    const old = this.past(text);
    let section = this.section.value;
    if (old && !old.deleted && old.checked) {
      this.store.change('item', old.id, { checked: false });
    } else if (old && !old.deleted && !again) {
      toast(`“${old.text}” is on the list already.`, 'Add again', () => this.insert(text, section));
    } else {
      if (old && !section && this.sections.some((s) => s.id === old.section)) section = old.section;
      // One that was deleted comes back, instead of a new one each week.
      this.insert(text, section, old?.deleted ? old.id : undefined);
    }
  }

  insert(text, section, id = newID()) {
    this.store.change('item', id, { note: this.id, text, section, parent: '', checked: false, deleted: false, due: '', position: this.end(section) });
  }

  matches() {
    const words = simple(this.input.value).split(/\s+/).filter(Boolean);
    if (!words.length || document.activeElement !== this.input) return [];
    const seen = new Set();
    return [...this.store.view.items.values()].filter((i) => i.note === this.id)
      .sort((a, b) => a.deleted - b.deleted || b.created - a.created)
      .filter((i) => {
        const text = simple(i.text.trim());
        const parts = text.split(/\s+/);
        if (seen.has(text) || !words.every((w) => parts.some((p) => p.startsWith(w)))) return false;
        seen.add(text);
        return i.deleted || i.checked;
      }).slice(0, 6);
  }

  suggest() {
    const list = this.matches();
    if (this.chosen >= list.length) this.chosen = -1;
    this.input.setAttribute('aria-expanded', String(list.length > 0));
    this.choices.hidden = list.length === 0;
    this.choices.replaceChildren(...list.map((i, n) => h('button', {
      type: 'button', role: 'option', tabindex: -1, 'aria-selected': String(n === this.chosen), onpointerdown: (e) => e.preventDefault(),
      onclick: () => this.take(i),
    }, i.text, h('span', { class: 'quiet' }, i.deleted ? this.sections.find((s) => s.id === i.section)?.name ?? '' : 'checked'))));
  }

  take(i) {
    this.input.value = '';
    this.chosen = -1;
    this.add(i.text);
    this.suggest();
  }

  addKey(e) {
    if (e.isComposing) return;
    const list = this.matches();
    if ((e.key === 'ArrowDown' || e.key === 'ArrowUp') && list.length) {
      e.preventDefault();
      const n = list.length + 1; // one more, for none
      this.chosen = (((this.chosen ?? -1) + 1 + (e.key === 'ArrowDown' ? 1 : -1) + n) % n) - 1;
      this.suggest();
    } else if (e.key === 'Enter') {
      e.preventDefault();
      if (list[this.chosen]) return this.take(list[this.chosen]);
      const text = this.input.value;
      this.input.value = '';
      this.add(text);
      this.suggest();
    } else if (e.key === 'Escape' && this.input.value) {
      e.stopPropagation();
      this.input.value = '';
      this.suggest();
    } else this.chosen = -1;
  }

  // --- One item ---

  edit(i) {
    const { store } = this;
    dialog('Item', (close) => {
      const text = h('textarea', { rows: 2, maxlength: 6000, value: i.text, autofocus: true, 'aria-label': 'Text' });
      const day = h('input', { type: 'date', value: i.due });
      const section = h('select', { onchange: async () => {
        if (section.value !== 'new') return;
        const id = await this.addSection();
        section.replaceChildren(...options());
        section.value = id;
      } });
      const options = () => [h('option', { value: '' }, 'None'), ...store.of('sections', this.id).sort(byPosition).map((s) => h('option', { value: s.id }, s.name)),
        h('option', { value: 'new' }, 'New section…')];
      section.append(...options());
      section.value = this.sections.some((s) => s.id === i.section) ? i.section : '';
      const save = () => {
        const set = {};
        if (text.value.trim() && text.value !== i.text) set.text = text.value.trim();
        if (day.value !== i.due) set.due = day.value;
        if (!i.parent && section.value !== 'new' && section.value !== i.section) {
          set.section = section.value;
          set.position = this.end(section.value);
        }
        if (Object.keys(set).length) store.change('item', i.id, set);
      };
      return h('form', { onsubmit: (e) => { e.preventDefault(); save(); close(); } }, text,
        (i.text.match(/https?:\/\/[^\s<>]+/g) ?? []).map((l) => h('a', { href: l, target: '_blank', rel: 'noopener noreferrer' }, l)),
        h('label', { class: 'line' }, h('span', { class: 'fill' }, 'Due'), day),
        !i.parent && h('label', { class: 'line' }, h('span', { class: 'fill' }, 'Section'), section),
        h('footer', {}, button('Delete', () => {
          store.change('item', i.id, { deleted: true });
          toast(`Deleted: ${i.text}`, 'Undo', () => store.change('item', i.id, { note: this.id, text: i.text, parent: i.parent, deleted: false }));
          close();
        }), button('Remind me', () => { save(); close(); this.pane.remind(i.id); }), h('button', { class: 'primary' }, 'Save')));
    });
  }

  // --- Moving ---

  // place puts an item before what's at an index of flat, once the item and
  // what's under it are taken out.
  place(i, index, sub) {
    const rest = this.flat.filter((r) => r.head || (r.item.id !== i.id && r.item.parent !== i.id));
    const own = this.flat.some((r) => r.item?.parent === i.id && r.sub);
    const before = rest[index - 1];
    const set = { parent: '', section: '' };
    if (sub && !own && before?.item) {
      const parent = before.sub ? before.item.parent : before.item.id;
      const next = rest[index];
      set.parent = parent;
      set.position = between(before.sub ? before.item.position : '', next?.sub ? next.item.position : '');
    } else {
      while (rest[index]?.sub) index++; // not between an item and what's under it
      const above = rest.slice(0, index);
      const last = above.findLastIndex((r) => r.head);
      set.section = above[last]?.head.id ?? '';
      const prev = above.slice(last + 1).findLast((r) => !r.sub);
      const next = rest.slice(index).find((r) => !r.sub);
      set.position = between(prev?.item.position ?? '', next?.item?.position ?? '');
    }
    if (set.parent === i.parent && set.section === i.section && index === this.where(i)) return;
    this.store.change('item', i.id, set);
  }

  where(i) {
    return this.flat.filter((r) => r.head || (r.item.parent !== i.id || !r.sub)).findIndex((r) => r.item?.id === i.id);
  }

  dragKey(e, i) {
    const step = { ArrowUp: -1, ArrowDown: 1 }[e.key];
    const sub = !!this.flat.find((r) => r.item?.id === i.id)?.sub;
    const at = this.where(i);
    if (step) {
      const rest = this.flat.filter((r) => r.head || (r.item.id !== i.id && r.item.parent !== i.id));
      let to = at + step;
      if (!sub) while (step < 0 ? rest[to]?.sub : rest[to]?.sub && to < rest.length) to += step;
      if (to < 0 || to > rest.length) return e.preventDefault();
      this.place(i, to, sub);
    } else if (e.key === 'ArrowRight' && !sub) this.place(i, at, true);
    else if (e.key === 'ArrowLeft' && sub) this.place(i, at, false);
    else return;
    e.preventDefault();
  }

  drag(e, i) {
    if (e.button !== 0) return;
    e.preventDefault();
    const row = e.currentTarget.closest('.row');
    const sub = row.classList.contains('sub');
    const moving = [row, ...this.rows.querySelectorAll('.row')].filter((r) => r === row || (r.classList.contains('sub') && this.store.view.items.get(r.dataset.id)?.parent === i.id));
    const others = [...this.rows.children].filter((r) => r.dataset.id && !moving.includes(r));
    const line = h('div', { class: 'drop' });
    const scroller = this.element.closest('.scroll');
    this.dragging = true;
    const [x, y] = [e.clientX, e.clientY];
    let index = -1;
    let under = sub;
    let last = e;
    const move = (m) => {
      last = m;
      if (index < 0 && Math.hypot(m.clientX - x, m.clientY - y) < 5) return;
      for (const r of moving) r.classList.add('moving');
      index = others.findIndex((r) => { const b = r.getBoundingClientRect(); return m.clientY < b.top + b.height / 2; });
      if (index < 0) index = others.length;
      under = m.clientX - x > 28 || (sub && m.clientX - x > -28);
      line.classList.toggle('sub', under && index > 0 && others[index - 1].classList.contains('row') && moving.length === 1);
      if (others[index]) others[index].before(line);
      else if (others.length) others.at(-1).after(line);
    };
    const scroll = setInterval(() => {
      const b = scroller.getBoundingClientRect();
      const by = last.clientY < b.top + 50 ? -12 : last.clientY > b.bottom - 50 ? 12 : 0;
      if (by && index >= 0) {
        scroller.scrollTop += by;
        move(last);
      }
    }, 30);
    const over = new AbortController();
    const end = (drop) => {
      over.abort();
      clearInterval(scroll);
      this.dragging = false;
      if (drop && index >= 0) this.place(i, index, under);
      this.update();
    };
    const on = (type, f) => window.addEventListener(type, f, { signal: over.signal, capture: true });
    on('pointermove', move);
    on('pointerup', () => end(true));
    on('pointercancel', () => end(false));
    on('keydown', (k) => {
      if (k.key !== 'Escape') return;
      k.stopPropagation();
      end(false);
    });
  }
}
