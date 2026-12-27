// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Run by web_test.go in the Mac's own JavaScript engine. A line that begins
// with "> " is a request, whose answer is the next line of input.

import { between, byPosition } from '../static/position.js';
import { moved } from '../static/cursor.js';
import { canonical } from './canonical.js';
import { inline, parse, plain } from '../static/markdown.js';
import { newID, Store } from '../static/store.js';

globalThis.console ??= { error: print };
let failed = 0;
const fail = (text) => {
  failed++;
  if (failed < 30) print('FAIL ' + text);
};
const same = (name, got, want) => {
  const [a, b] = [JSON.stringify(got), JSON.stringify(want)];
  if (a !== b) fail(`${name}: got ${a}, want ${b}`);
};
const ask = (what) => {
  print('> ' + JSON.stringify(what));
  return JSON.parse(readline());
};

class Memory {
  map = new Map();
  get length() { return this.map.size; }
  key(i) { return [...this.map.keys()][i]; }
  getItem(k) { return this.map.get(k) ?? null; }
  setItem(k, v) { this.map.set(k, String(v)); }
  removeItem(k) { this.map.delete(k); }
}

// --- Positions ---
for (const c of ask({ file: 'sync/position.json' })) same(`between ${c.after} and ${c.before}`, between(c.after, c.before), c.position);

// --- Markdown ---
const P = (text) => ({ type: 'paragraph', text });
const strip = (b) => JSON.parse(JSON.stringify(b, (k, v) => (k === 'line' ? undefined : v)));
const blocks = (name, text, want) => same(name, strip(parse(text)), want);
blocks('paragraphs', 'a\nb\n\nc', [P('a\nb'), P('c')]);
blocks('headings', '# A #\n###### B\n#c', [{ type: 'heading', level: 1, text: 'A' }, { type: 'heading', level: 6, text: 'B' }, P('#c')]);
blocks('code', '```js\n# a\n\n```\nb', [{ type: 'code', text: '# a\n', info: 'js' }, P('b')]);
blocks('code without an end', '```\na', [{ type: 'code', text: 'a' }]);
blocks('rule', '***\n- - -', [{ type: 'rule' }, { type: 'rule' }]);
blocks('quote', '> a\n> > b\nc', [{ type: 'quote', blocks: [P('a'), { type: 'quote', blocks: [P('b')] }] }, P('c')]);
const L = (...items) => ({ type: 'list', ordered: false, start: 1, items });
blocks('list', '- a\n- b\n  more\n\n* c\n\nd', [L({ blocks: [P('a')] }, { blocks: [P('b\nmore')] }, { blocks: [P('c')] }), P('d')]);
blocks('nested', '- a\n    - b\n\t- c\n- d', [L({ blocks: [P('a'), L({ blocks: [P('b')] }, { blocks: [P('c')] })] }, { blocks: [P('d')] })]);
blocks('ordered', '3. a\n4. b', [{ type: 'list', ordered: true, start: 3, items: [{ blocks: [P('a')] }, { blocks: [P('b')] }] }]);
blocks('tasks', '- [ ] a\n- [x] b\n- [z] c', [L({ blocks: [P('a')], checked: false }, { blocks: [P('b')], checked: true }, { blocks: [P('[z] c')] })]);
same('a task knows its line', parse('x\n\n- [ ] a\n    - [x] b')[1].items[0].blocks[1].items[0].line, 3);
blocks('table', '| a | b |\n|---|:-:|\n| 1 \\| 2 | `x` |\n\nz', [
  { type: 'table', head: ['a', 'b'], align: ['', 'center'], rows: [['1 | 2', '`x`']] }, P('z')]);
blocks('not a table', 'a | b\nc', [P('a | b\nc')]);
same('inline', inline('a **b *c*** `d*` ~~e~~ \\*f\\* g_h_i _j_'), ['a ', { type: 'strong', spans: ['b ', { type: 'em', spans: ['c'] }] },
  ' ', { type: 'code', text: 'd*' }, ' ', { type: 'del', spans: ['e'] }, ' *f* g_h_i ', { type: 'em', spans: ['j'] }]);
same('not emphasis', inline('2 * 3 * 4 and a*'), ['2 * 3 * 4 and a*']);
const link = (to, ...spans) => ({ type: 'link', to, spans });
same('links', inline('[a](https://x.org/b_(c)) see https://x.org/a_b_c. <mailto:a@b.c>'), [link('https://x.org/b_(c)', 'a'), ' see ',
  link('https://x.org/a_b_c', 'https://x.org/a_b_c'), '. ', link('mailto:a@b.c', 'mailto:a@b.c')]);
for (const bad of ['javascript:alert(1)', 'JaVaScRiPt:x', 'data:text/html,x', '//x.org', ' javascript:x', 'vbscript:x']) {
  if (JSON.stringify(inline(`[a](${bad}) ![b](${bad}) <${bad}>`)).includes('"link"')) fail('a link to ' + bad);
}
same('picture', inline('![cat](:/0123)'), [{ type: 'missing', text: 'cat' }]);
same('plain', plain('# A **b**\n\n- [x] c\n> [d](https://x.org)\n```'), 'A b\n\n• c\nd');
// No words may go missing, and odd text mustn't take forever.
{
  const bits = ['a', 'b ', '*', '**', '_', '`', '```', '\n', '\n\n', '- ', '1. ', '> ', '#', ' # ', '|', '|-|', '[', '](', ')', '\\', '~~', '    ', '- [ ] ', 'https://x.y '];
  const words = (v) => JSON.stringify(v).replace(/"(type|text|to)":"(paragraph|list|strong|em|del|code|link|quote|table|heading|rule|missing)"/g, '');
  let n = 1;
  const rnd = (k) => (n = (n * 48271) % 2147483647) % k;
  for (let i = 0; i < 3000; i++) {
    let s = '';
    for (let j = rnd(30); j >= 0; j--) s += bits[rnd(bits.length)] + (rnd(4) ? '' : `w${j}w`);
    const all = words(parse(s));
    for (const w of s.match(/w\d+w/g) ?? []) if (!all.includes(w)) fail(`${w} of ${JSON.stringify(s)} is lost`);
    parse(s).forEach((b) => b.text && inline(b.text));
  }
  for (const s of ['*'.repeat(3000), '['.repeat(3000), '`a'.repeat(2000), '**a '.repeat(2000), '> '.repeat(2000), '- '.repeat(2000), '_a '.repeat(2000)]) {
    const t = Date.now();
    parse(s).forEach((b) => b.text && inline(b.text));
    plain(s);
    if (Date.now() - t > 1500) fail(`${JSON.stringify(s.slice(0, 6))}… took ${Date.now() - t} ms`);
  }
}

// --- The cursor, marked | in both texts, when others change the text ---
for (const [old, now] of ask({ file: 'cursor.json' })) {
  const clean = (s) => s.replace('|', '');
  const at = moved(clean(old), clean(now), old.indexOf('|'));
  same(`cursor of ${JSON.stringify(old)}`, clean(now).slice(0, at) + '|' + clean(now).slice(at), now);
}

// --- The same Markdown as the core's ---
for (const c of ask({ file: 'markdown/cases.json' })) same(`Markdown ${JSON.stringify(c.text)}`, canonical(c.text), c);

// --- What's too much for one request goes in two ---
{
  const sizes = [];
  const s = new Store({ user: 'ana', storage: new Memory(), send: async (path, body) => {
    sizes.push(body.changes.length);
    return { epoch: 'x', rev: 1, notes: [], items: [], sections: [], members: [], labels: [], reminders: [], gone: [], results: body.changes.map((c) => ({ id: c.id, status: 'ok' })) };
  } });
  s.wake = () => {};
  for (let i = 0; i < 5; i++) s.change('note', newID(), { kind: 'text', body: 'x'.repeat(2e6) });
  while (s.unsent) await s.push();
  same('batches', sizes, [2, 2, 1]);
}

// --- Tabs handing over what they didn't send ---
{
  const storage = new Memory();
  let now = 1e12;
  const tab = (user = 'ana') => new Store({ user, send: null, storage, now: () => now });
  const a = tab();
  a.wake = () => {};
  a.change('note', newID(), { kind: 'text', body: 'x' });
  same('a tab in use keeps its own', tab().unsent, 0);
  a.release();
  same('not for another user', tab('ben').unsent, 0);
  const b = tab();
  b.wake = () => {};
  same('a closed one is taken over', [b.unsent, b.queue[0].sent, b.queue[0].change.id === a.queue[0].change.id], [1, true, true]);
  a.checkOwn();
  same('and knows it, if it was only frozen', a.queue[0].sent, true);
  now += 4 * 60 * 1000;
  same('so is one that crashed', tab().unsent, 1);
}

// --- An answer that isn't one mustn't count as saved ---
for (const answer of [{}, 'Blob', { epoch: 'x', rev: 1 }, { epoch: 'x', rev: 1, results: [] }]) {
  const s = new Store({ user: 'ana', storage: new Memory(), send: async () => answer });
  s.wake = () => {};
  s.change('note', newID(), { kind: 'text', body: 'x' });
  await s.push().then(() => fail('took ' + JSON.stringify(answer)), () => {});
  same('still to be sent', [s.unsent, s.storage.length], [1, 1]);
}

// --- Many tabs against the real server, as in random_test.go ---
{
  let seed = 7;
  const rnd = (n) => (seed = (seed * 48271) % 2147483647) % n;
  let lossy = true;
  const tokens = {};
  const make = (user, name) => {
    tokens[user] ??= ask({ login: user }).token;
    const s = new Store({
      user, storage: new Memory(),
      send: async (path, body) => {
        const luck = lossy ? rnd(100) : 99;
        if (luck < 12) throw Object.assign(new Error('lost'), { network: true });
        const r = ask({ token: tokens[user], path, body });
        if (r.status !== 200) throw Object.assign(new Error('refused'), { status: r.status });
        if (luck < 25) throw Object.assign(new Error('answer lost'), { network: true });
        return r.body;
      },
    });
    s.wake = () => {};
    s.name = name;
    s.onresult = (r, c) => {
      if (r.copy) copies++;
      if (r.status === 'invalid') fail(`${c.type}: ${r.error}`);
      if (c.set.body === undefined) return;
      const old = (c.base ?? '').split('\n');
      for (const l of c.set.body.split('\n')) if (l && !old.includes(l)) home.set(l, r.copy || c.row);
    };
    return s;
  };
  const home = new Map();
  const removed = new Set();
  let copies = 0;
  let count = 0;
  const line = (s) => `line ${++count} by ${s.name}`;
  const pick = (list) => list[rnd(list.length)];
  const all = [make('ana', 'ana 1'), make('ana', 'ana 2'), make('ben', 'ben 1'), make('ben', 'ben 2')];
  const type = (s, id) => {
    // As the editor does: "shown" is what the box has.
    const shown = s.note(id).body;
    const lines = shown === '' ? [] : shown.split('\n');
    const at = rnd(lines.length + 1);
    if (rnd(4) || at === lines.length) lines.splice(at, 0, line(s));
    else removed.add(lines.splice(at, 1, ...(rnd(2) ? [line(s)] : []))[0]);
    s.editText('note', id, 'body', lines.join('\n'), shown);
  };
  const edit = (s) => {
    const notes = [...s.view.notes.keys()].sort();
    const n = rnd(100);
    if (notes.length === 0 || n < 5) {
      const id = newID();
      s.change('note', id, { kind: 'text', title: 'T', body: line(s) });
      if (rnd(2)) type(s, id);
      return;
    }
    const id = pick(notes);
    const items = s.of('items', id);
    if (n < 55) type(s, id);
    else if (n < 60) s.editText('note', id, 'title', line(s));
    else if (n < 75) s.change('item', newID(), { note: id, text: line(s), position: between('', '') });
    else if (n < 85 && items.length) s.change('item', pick(items).id, { checked: !!rnd(2) });
    else if (n < 88 && items.length) s.change('item', pick(items).id, { deleted: true });
    else if (n < 91) s.change('member', id, { pinned: !!rnd(2) });
    else if (n < 93) s.change('label', newID(), { name: pick(['home', 'work']) });
    else if (n < 95 && s.labels().length) s.change('member', id, { labels: { [pick(s.labels()).id]: !!rnd(3) } });
    else if (s.note(id).owner === s.user) s.change('share', id, { user: s.user === 'ana' ? 'ben' : 'ana', member: rnd(4) > 0 });
  };
  const settle = async (s) => {
    try {
      if (s.queue.length) await s.push();
      else await s.pull(0);
    } catch (e) {
      if (!e.network) throw e;
    }
  };
  for (let i = 0; i < 4000; i++) {
    const n = rnd(all.length);
    if (rnd(200) === 0) {
      // Reloaded: only what was put in storage is left.
      const old = all[n];
      old.release();
      const s = new Store({ user: old.user, send: old.send, storage: old.storage });
      Object.assign(s, { wake: old.wake, name: old.name, onresult: old.onresult });
      if (s.unsent !== old.unsent) fail('a reload lost changes');
      all[n] = s;
    } else if (rnd(3)) edit(all[n]);
    else await settle(all[n]);
  }
  lossy = false;
  for (let i = 0; i < 4; i++) for (const s of all) do await settle(s); while (s.unsent);
  const shown = (s) => JSON.stringify(Object.values(s.view).map((m) => [...m].filter(([, r]) => !r.deleted).sort(byKey)));
  const byKey = (a, b) => (a[0] < b[0] ? -1 : 1);
  const bodies = new Map();
  for (const user of ['ana', 'ben']) {
    const fresh = make(user, 'fresh');
    await settle(fresh);
    for (const [id, n] of fresh.view.notes) bodies.set(id, `\n${n.body}\n`);
    for (const s of all) if (s.user === user && shown(s) !== shown(fresh)) fail(`${s.name} differs from a new tab`);
  }
  let kept = 0;
  for (const [l, id] of home) {
    if (removed.has(l)) continue;
    kept++;
    if (!bodies.get(id)?.includes(`\n${l}\n`)) fail(`${l} is lost`);
  }
  if (kept < 200 || copies === 0) fail(`too little happened: ${kept} lines, ${copies} copies`);
  print(`${kept} lines kept, ${copies} copies`);
}
print(failed ? 'FAILED' : 'PASSED');
