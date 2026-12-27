// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Markdown to blocks, and blocks to elements. Text only ever becomes text
// nodes, so nothing in a note can turn into HTML.

const itemRE = /^(\s*)([-*+]|\d{1,9}[.)])(?:\s+(.*)|\s*)$/;
const fenceRE = /^\s{0,3}(`{3,}|~{3,})\s*([^`]*)$/;
const headingRE = /^\s{0,3}(#{1,6})(?:\s+(.*?))?(?:\s+#+)?\s*$/;
const ruleRE = /^\s{0,3}([-*_])(?:\s*\1){2,}\s*$/;
const quoteRE = /^\s{0,3}> ?(.*)$/;
const cutRE = /^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$/;
const deepest = 12;

const indentOf = (s) => s.replace(/\t/g, '    ').match(/^ */)[0].length;
const dedent = (s, n) => {
  s = s.replace(/^\s+/, (w) => w.replace(/\t/g, '    '));
  return s.slice(Math.min(n, indentOf(s)));
};

// parse returns blocks: {type: paragraph, heading, code, rule, quote, list or table, ...}.
export function parse(text) {
  return blocks(text.split('\n').map((s, n) => ({ s, n })), 0);
}

function cells(line) {
  const out = [''];
  const s = line.trim().replace(/^\|/, '');
  for (let i = 0; i < s.length; i++) {
    if (s[i] === '\\' && s[i + 1] === '|') out[out.length - 1] += s[++i];
    else if (s[i] === '|') out.push('');
    else out[out.length - 1] += s[i];
  }
  if (out.length > 1 && out.at(-1).trim() === '') out.pop();
  return out.map((c) => c.trim());
}

function blocks(lines, depth) {
  const out = [];
  const tableAt = (i) => i + 1 < lines.length && lines[i].s.includes('|') && lines[i + 1].s.includes('-') &&
    cutRE.test(lines[i + 1].s) && cells(lines[i].s).length === cells(lines[i + 1].s).length;
  const starts = (i) => {
    const s = lines[i].s;
    return fenceRE.test(s) || headingRE.test(s) || ruleRE.test(s) || quoteRE.test(s) || itemRE.test(s) || tableAt(i);
  };
  let i = 0;
  while (i < lines.length) {
    const { s, n } = lines[i];
    let m;
    if (s.trim() === '') {
      i++;
    } else if ((m = fenceRE.exec(s))) {
      const code = [];
      const end = new RegExp(`^\\s{0,3}${m[1][0]}{${m[1].length},}\\s*$`);
      for (i++; i < lines.length && !end.test(lines[i].s); i++) code.push(lines[i].s);
      i++;
      const block = { type: 'code', text: code.join('\n') };
      if (m[2].trim()) block.info = m[2].trim();
      out.push(block);
    } else if ((m = headingRE.exec(s))) {
      out.push({ type: 'heading', level: m[1].length, text: m[2] ?? '' });
      i++;
    } else if (ruleRE.test(s)) {
      out.push({ type: 'rule' });
      i++;
    } else if (depth < deepest && quoteRE.test(s)) {
      const inner = [];
      for (; i < lines.length && (m = quoteRE.exec(lines[i].s)); i++) inner.push({ s: m[1], n: lines[i].n });
      out.push({ type: 'quote', blocks: blocks(inner, depth + 1) });
    } else if (depth < deepest && (m = itemRE.exec(s))) {
      const ordered = /\d/.test(m[2]);
      const list = { type: 'list', ordered, start: ordered ? parseInt(m[2]) : 1, items: [] };
      const indent = indentOf(s);
      while (i < lines.length && (m = itemRE.exec(lines[i].s)) && indentOf(lines[i].s) <= indent + 1 && /\d/.test(m[2]) === ordered &&
        !ruleRE.test(lines[i].s)) {
        const item = { blocks: [] };
        let first = m[3] ?? '';
        const task = /^\[([ xX])\](?:\s+|$)(.*)$/.exec(first);
        if (task) {
          item.checked = task[1] !== ' ';
          item.line = lines[i].n;
          first = task[2];
        }
        const width = indentOf(lines[i].s) + m[2].length + 1;
        const inner = [{ s: first, n: lines[i].n }];
        for (i++; i < lines.length; i++) {
          const t = lines[i].s;
          const next = lines[i + 1]?.s;
          if (t.trim() === '') {
            // An empty line goes on with the item if what follows is indented.
            if (next === undefined || next.trim() === '' || indentOf(next) <= indent + 1) break;
          } else if (indentOf(t) <= indent + 1 && (starts(i) || lines[i - 1].s.trim() === '')) {
            break;
          }
          inner.push({ s: dedent(t, width), n: lines[i].n });
        }
        item.blocks = blocks(inner, depth + 1);
        list.items.push(item);
        // One empty line may separate items.
        if (i + 1 < lines.length && lines[i].s.trim() === '' && (m = itemRE.exec(lines[i + 1].s)) &&
          indentOf(lines[i + 1].s) <= indent + 1 && /\d/.test(m[2]) === ordered) i++;
      }
      out.push(list);
    } else if (tableAt(i)) {
      const head = cells(s);
      const align = cells(lines[i + 1].s).map((c) => (/^:.*:$/.test(c) ? 'center' : /:$/.test(c) ? 'right' : ''));
      const rows = [];
      for (i += 2; i < lines.length && lines[i].s.trim() !== '' && lines[i].s.includes('|'); i++) rows.push(cells(lines[i].s));
      out.push({ type: 'table', head, align, rows });
    } else {
      const text = [s.trim()];
      for (i++; i < lines.length && lines[i].s.trim() !== '' && !(starts(i) && !(depth >= deepest)); i++) text.push(lines[i].s.trim());
      out.push({ type: 'paragraph', text: text.join('\n'), line: n });
    }
  }
  return out;
}

const inlineRE = new RegExp([
  /\\([!-/:-@[-`{-~])/, // 1 escaped
  /(`+)([^`]|[^`][^]*?[^`])\2(?!`)/, // 2, 3 code
  /(!?)\[((?:[^\][\\]|\\.|\[[^\][]*\])*)\]\(\s*<?((?:[^\s()<>]|\([^\s()]*\))*)>?(?:\s+(?:"[^"]*"|'[^']*'))?\s*\)/, // 4 image, 5 text, 6 address
  /<((?:https?:\/\/|mailto:)[^\s<>]+)>/, // 7
  /(https?:\/\/[^\s<>]*[^\s<>.,;:!?'")\]*_~])/, // 8
  /\*\*(?=\S)([^]*?\S)\*\*(?!\*)/, // 9 strong
  /(?<![\p{L}\p{N}])__(?=\S)([^]*?\S)__(?![\p{L}\p{N}])/, // 10
  /\*(?=[^\s*])((?:\*\*[^*]+\*\*|[^*])*?(?:\*\*[^*]+\*\*|[^\s*]))\*(?!\*)/, // 11 emphasis
  /(?<![\p{L}\p{N}])_(?=\S)([^]*?\S)_(?![\p{L}\p{N}])/, // 12
  /~~(?=\S)([^]*?\S)~~/, // 13 struck out
].map((r) => r.source).join('|'), 'gu');

// inline returns spans: a string, or {type, ...} with spans of its own.
export function inline(text, depth = 0) {
  if (depth > deepest) return [text];
  const out = [];
  const add = (s) => {
    if (s === '') return;
    if (typeof out.at(-1) === 'string') out[out.length - 1] += s;
    else out.push(s);
  };
  const re = new RegExp(inlineRE);
  let at = 0;
  for (let m; (m = re.exec(text)); at = re.lastIndex) {
    add(text.slice(at, m.index));
    const nested = m[9] ?? m[10] ?? m[11] ?? m[12] ?? m[13];
    if (m[1] !== undefined) add(m[1]);
    else if (m[3] !== undefined) out.push({ type: 'code', text: m[3] });
    else if (m[6] !== undefined) {
      const to = address(m[6]);
      const spans = inline(m[5] || m[6], depth + 1);
      if (to) out.push({ type: 'link', to, spans });
      else if (m[4]) out.push({ type: 'missing', text: m[5] });
      else out.push(...spans);
    } else if (m[7] ?? m[8]) out.push({ type: 'link', to: m[7] ?? m[8], spans: [m[7] ?? m[8]] });
    else if (nested !== undefined) {
      const type = m[9] ?? m[10] ? 'strong' : m[13] ? 'del' : 'em';
      out.push({ type, spans: inline(nested, depth + 1) });
    }
  }
  add(text.slice(at));
  return out;
}

// address allows only links that can do no harm.
function address(s) {
  return /^(https?:\/\/|mailto:|tel:)/i.test(s) ? s : '';
}

// plain is a note's text without the marks, for a preview.
export function plain(text) {
  const flat = (spans) => spans.map((s) => (typeof s === 'string' ? s : s.type === 'missing' ? s.text || '…' : s.text ?? flat(s.spans))).join('');
  return text.split('\n').filter((l) => !/^\s*(`{3,}|~{3,})\s*\w*\s*$/.test(l) && !ruleRE.test(l) && !cutRE.test(l))
    .map((l) => flat(inline(l.replace(headingRE, '$2').replace(quoteRE, '$1').replace(/^(\s*)[-*+]\s+(\[[ xX]\](?:\s+|$))?/, '$1• '))))
    .join('\n').trim();
}

// render makes elements. toggle(line, checked) is called for a checkbox.
export function render(text, toggle) {
  const el = (tag, ...children) => {
    const e = document.createElement(tag);
    e.append(...children);
    return e;
  };
  const spans = (list) => list.flatMap((s) => {
    if (typeof s === 'string') return s.split('\n').flatMap((t, i) => (i ? [el('br'), t] : [t]));
    if (s.type === 'code') return [el('code', s.text)];
    if (s.type === 'missing') return [Object.assign(el('span', `[picture${s.text ? ': ' + s.text : ''}]`), { className: 'missing' })];
    if (s.type === 'link') {
      return [Object.assign(el('a', ...spans(s.spans)), { href: s.to, target: '_blank', rel: 'noopener noreferrer' })];
    }
    return [el(s.type, ...spans(s.spans))];
  });
  const text2 = (t) => spans(inline(t));
  const block = (b, tight) => {
    switch (b.type) {
      case 'heading': return el('h' + Math.min(b.level + 1, 6), ...text2(b.text)); // the title is h1
      case 'code': {
        const pre = el('pre', el('code', b.text));
        if (b.info) pre.prepend(Object.assign(el('span', b.info), { className: 'info' }));
        return pre;
      }
      case 'rule': return el('hr');
      case 'quote': return el('blockquote', ...b.blocks.map((x) => block(x)));
      case 'paragraph': return el(tight ? 'span' : 'p', ...text2(b.text));
      case 'table': {
        const row = (tag, list) => el('tr', ...Array.from({ length: Math.max(b.head.length, list.length) }, (_, i) => {
          const c = el(tag, ...text2(list[i] ?? ''));
          if (b.align[i]) c.className = b.align[i];
          return c;
        }));
        const wrap = el('div', el('table', el('thead', row('th', b.head)), el('tbody', ...b.rows.map((r) => row('td', r)))));
        wrap.className = 'table';
        return wrap;
      }
      case 'list': {
        const list = el(b.ordered ? 'ol' : 'ul', ...b.items.map((i) => {
          const li = el('li');
          if (i.checked !== undefined) {
            const box = Object.assign(el('input'), { type: 'checkbox', checked: i.checked, disabled: !toggle });
            box.addEventListener('change', () => toggle(i.line, box.checked));
            li.className = 'task';
            li.append(box);
          }
          li.append(...i.blocks.map((x, n) => block(x, n === 0)));
          return li;
        }));
        if (b.start !== 1) list.start = b.start;
        return list;
      }
    }
  };
  const f = document.createDocumentFragment();
  f.append(...parse(text).map((b) => block(b)));
  return f;
}
