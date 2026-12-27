// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// moved returns where a cursor at p in the old text belongs in the new one: at
// the same place in the same line, wherever that line is now. If the line
// itself was changed, the closest line above it that wasn't shows the way.
export function moved(old, now, p) {
  if (old.slice(0, p) === now.slice(0, p) && old[p] === now[p]) return p;
  const before = old.slice(0, p).split('\n');
  const from = old.split('\n');
  const to = now.split('\n');
  const line = before.length - 1;
  const column = before[line].length;
  const start = (n) => to.slice(0, n).reduce((sum, l) => sum + l.length + 1, 0);
  for (let i = line; i >= 0; i--) {
    // The same line may be there more than once; an empty one says little.
    if (from[i].trim() === '' && i !== 0) continue;
    const nth = from.slice(0, i).filter((l) => l === from[i]).length;
    let found = -1;
    for (let n = 0, j = 0; j < to.length && n <= nth; j++) if (to[j] === from[i]) [found, n] = [j, n + 1];
    if (found < 0) continue;
    const target = Math.min(found + line - i, to.length - 1);
    return start(target) + Math.min(column, to[target].length);
  }
  const target = Math.min(line, to.length - 1);
  return start(target) + Math.min(column, to[target].length);
}
