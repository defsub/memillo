// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.notes

/**
 * Where a cursor at [p] in the [old] text belongs in the new one, [now]: at the same place in the same line,
 * wherever that line is now. If the line itself was changed, the closest line above it that wasn't
 * shows the way. As the web's cursor.js; testdata/cursor.json tests both.
 */
internal fun moved(old: String, now: String, p: Int): Int {
    if (now.length >= p && old.regionMatches(0, now, 0, p) && old.getOrNull(p) == now.getOrNull(p)) return p
    val from = old.split('\n')
    val to = now.split('\n')
    val line = old.substring(0, p).count { it == '\n' }
    val column = p - (old.lastIndexOf('\n', p - 1) + 1)
    fun at(target: Int) = to.take(target).sumOf { it.length + 1 } + minOf(column, to[target].length)
    for (i in line downTo 0) {
        // An empty line may be there often, and says little.
        if (from[i].isBlank() && i != 0) continue
        val nth = from.subList(0, i).count { it == from[i] }
        val same = to.indices.filter { to[it] == from[i] }
        val found = same.getOrNull(nth) ?: same.lastOrNull() ?: continue
        return at(minOf(found + line - i, to.lastIndex))
    }
    return at(minOf(line, to.lastIndex))
}
