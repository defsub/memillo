// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.lists

import app.memillo.shared.model.Item
import app.memillo.shared.model.Placed
import app.memillo.shared.model.Section

private const val DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz"

internal val byPosition: Comparator<Placed> = compareBy({ it.position }, { it.id })

/**
 * A position after [a] and before [b]; empty is the start or the end. The same as the server's
 * package position and the web's position.js: testdata/sync/position.json tests all three.
 */
internal fun between(a: String, b: String): String {
    var before = if (b != "" && a >= b) "" else b
    if (before == "") {
        if (a == "") return "i000i"
        val p = (a + "0000").take(4).toCharArray()
        for (i in 3 downTo 0) {
            val d = DIGITS.indexOf(p[i])
            if (d < 35) {
                p[i] = DIGITS[d + 1]
                return p.concatToString() + "i"
            }
            p[i] = '0'
        }
    }
    val out = StringBuilder()
    var i = 0
    while (true) {
        val low = if (i < a.length) DIGITS.indexOf(a[i]) else 0
        val high = if (i < before.length) DIGITS.indexOf(before[i]) else 36
        if (low != high) {
            val middle = (low + high) / 2
            if (middle > low) return out.append(DIGITS[middle]).toString()
            before = ""
        }
        out.append(DIGITS[low])
        i++
    }
}

/** A line of a list on the screen. */
sealed interface Line {
    val id: String

    data class Head(val section: Section) : Line {
        override val id get() = section.id
    }

    /** [sub] if it's shown under the one above. */
    data class Entry(val item: Item, val sub: Boolean) : Line {
        override val id get() = item.id
    }
}

/**
 * Unchecked items in the order they're shown, with their sections; both lists are sorted already.
 * An item whose parent is checked or gone stands on its own.
 */
internal fun arrange(items: List<Item>, sections: List<Section>): List<Line> {
    val byId = items.associateBy { it.id }
    val known = sections.mapTo(HashSet()) { it.id }
    val (under, top) = items.filter { !it.checked }.partition { i -> byId[i.parent]?.let { !it.checked && it.parent == "" } == true }
    val subs = under.groupBy { it.parent }
    val bySection = top.groupBy { if (it.section in known) it.section else "" }
    return buildList {
        fun add(section: String) = bySection[section]?.forEach { i ->
            add(Line.Entry(i, false))
            subs[i.id]?.forEach { add(Line.Entry(it, true)) }
        }
        add("")
        for (s in sections) {
            add(Line.Head(s))
            add(s.id)
        }
    }
}

internal data class Place(val parent: String, val section: String, val position: String)

/**
 * Where [item] goes if it's dropped before line [index] of [lines], counted without the item and
 * what is under it; as a sub-item if [sub] and there's one to be under. Null if it stays.
 */
internal fun place(lines: List<Line>, item: Item, index: Int, sub: Boolean): Place? {
    fun Line.isUnder() = this is Line.Entry && this.sub && this.item.parent == item.id
    val rest = lines.filter { it.id != item.id && !it.isUnder() }
    var at = index.coerceIn(0, rest.size)
    val above = rest.getOrNull(at - 1) as? Line.Entry
    val place = if (sub && above != null && lines.none { it.isUnder() }) {
        val next = (rest.getOrNull(at) as? Line.Entry)?.takeIf { it.sub }
        Place(
            parent = if (above.sub) above.item.parent else above.id,
            section = "",
            position = between(if (above.sub) above.item.position else "", next?.item?.position ?: ""),
        )
    } else {
        // Not between an item and what's under it.
        while ((rest.getOrNull(at) as? Line.Entry)?.sub == true) at++
        val head = rest.subList(0, at).indexOfLast { it is Line.Head }
        val before = rest.subList(head + 1, at).lastOrNull { !(it as Line.Entry).sub } as Line.Entry?
        val after = rest.subList(at, rest.size).firstOrNull { it is Line.Head || !(it as Line.Entry).sub } as? Line.Entry
        Place("", if (head < 0) "" else rest[head].id, between(before?.item?.position ?: "", after?.item?.position ?: ""))
    }
    val shown = lines.firstOrNull { it.id == item.id } as? Line.Entry
    val same = shown?.sub == (place.parent != "") && place.parent == (if (shown.sub) item.parent else "") && at == lines.filter { !it.isUnder() }.indexOf(shown)
    return place.takeIf { !same }
}
