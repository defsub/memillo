// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// The strings that items and sections are ordered by. The same as the server's
// package position; testdata/sync/position.json tests both.

const digits = '0123456789abcdefghijklmnopqrstuvwxyz';

// between returns a position after a and before b; '' is the start or the end.
export function between(a, b) {
  if (b !== '' && a >= b) b = '';
  if (b === '') {
    if (a === '') return 'i000i';
    const p = [...(a + '0000').slice(0, 4)];
    for (let i = 3; i >= 0; i--) {
      const d = digits.indexOf(p[i]);
      if (d < 35) {
        p[i] = digits[d + 1];
        return p.join('') + 'i';
      }
      p[i] = '0';
    }
  }
  let out = '';
  for (let i = 0; ; i++) {
    const lo = i < a.length ? digits.indexOf(a[i]) : 0;
    const hi = b !== '' && i < b.length ? digits.indexOf(b[i]) : 36;
    if (lo === hi) {
      out += digits[lo];
      continue;
    }
    const mid = Math.floor((lo + hi) / 2);
    if (mid > lo) return out + digits[mid];
    out += digits[lo];
    b = '';
  }
}

export function byPosition(a, b) {
  if (a.position !== b.position) return a.position < b.position ? -1 : 1;
  return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
}

// arrange puts unchecked items in the order they're shown: {item, sub} for each,
// and {head} before those of a section. One whose parent is checked or gone
// stands on its own. Both lists are sorted already.
export function arrange(items, sections) {
  const byID = new Map(items.map((i) => [i.id, i]));
  const known = new Set(sections.map((s) => s.id));
  const under = new Map();
  const top = new Map();
  const put = (map, key, i) => map.set(key, [...(map.get(key) ?? []), i]);
  for (const i of items) {
    if (i.checked) continue;
    const parent = byID.get(i.parent);
    if (parent && !parent.checked && !parent.parent) put(under, parent.id, i);
    else put(top, known.has(i.section) ? i.section : '', i);
  }
  const of = (section) => (top.get(section) ?? []).flatMap((item) => [
    { item, sub: false }, ...(under.get(item.id) ?? []).map((c) => ({ item: c, sub: true }))]);
  return [...of(''), ...sections.flatMap((head) => [{ head }, ...of(head.id)])];
}
