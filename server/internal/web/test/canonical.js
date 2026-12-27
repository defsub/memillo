// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import { inline, parse, plain } from '../static/markdown.js';

// canonical says what Markdown came to in a form that the core's test makes too.
export function canonical(text) {
  return { text, plain: plain(text), blocks: parse(text).map(block) };
}

function rich(text) {
  let out = '';
  const marks = [];
  const add = (spans) => {
    for (const s of spans) {
      const start = out.length;
      if (typeof s === 'string') {
        out += s;
        continue;
      }
      if (s.type === 'missing') out += s.text || '…';
      else if (s.type === 'code') out += s.text;
      else add(s.spans);
      marks.push([start, out.length, s.type, ...(s.to ? [s.to] : [])]);
    }
  };
  add(inline(text));
  return [out, ...marks];
}

function block(b) {
  switch (b.type) {
    case 'paragraph': return ['p', rich(b.text)];
    case 'heading': return ['h' + b.level, rich(b.text)];
    case 'code': return ['code', b.text, b.info ?? ''];
    case 'rule': return ['rule'];
    case 'quote': return ['quote', ...b.blocks.map(block)];
    case 'table': return ['table', b.head.map(rich), b.align, ...b.rows.map((r) => Array.from({ length: Math.max(b.head.length, r.length) }, (_, i) => rich(r[i] ?? '')))];
    case 'list': return [b.ordered ? 'ol' + b.start : 'ul', ...b.items.map((i) => [i.checked === undefined ? '' : `${i.checked} ${i.line}`, ...i.blocks.map(block)])];
  }
}
