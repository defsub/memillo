// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.notes

/** Replaces characters [start] until [end] by [text], and then selects [from] until [to] of the new text. */
data class Replacement(val start: Int, val end: Int, val text: String, val from: Int, val to: Int)

/** What the buttons over a note's text do; [start] and [end] are the selection. */
object Format {
    /** Puts marks around the selection, as `**` for bold; or takes them off if they're there. */
    fun wrap(text: String, start: Int, end: Int, before: String, after: String = before): Replacement {
        val inside = text.substring(start, end)
        // One star is also part of two.
        fun alone(at: Int) = before != "*" || text.getOrNull(at) != '*'
        if (text.startsWith(before, start - before.length) && text.startsWith(after, end) && alone(start - 2) && alone(end + 1)) {
            return Replacement(start - before.length, end + after.length, inside, start - before.length, end - before.length)
        }
        return Replacement(start, end, before + inside + after, start + before.length, end + before.length)
    }

    /** Puts a mark before each line of the selection, or takes it off if all have it. */
    fun prefix(text: String, start: Int, end: Int, mark: String): Replacement {
        val from = text.lastIndexOf('\n', start - 1) + 1
        val to = text.indexOf('\n', end).let { if (it < 0) text.length else it }
        val lines = text.substring(from, to).split('\n')
        val off = lines.all { it.startsWith(mark) }
        val now = lines.joinToString("\n") { if (off) it.drop(mark.length) else mark + it }
        val cursor = from + now.length
        return Replacement(from, to, now, if (start == end) cursor else from, cursor)
    }

    /** Enter in a list begins the next item, and on an empty one ends the list. Null if it's only Enter. */
    fun enter(text: String, at: Int): Replacement? {
        val from = text.lastIndexOf('\n', at - 1) + 1
        val line = text.substring(from, at)
        val indent = line.takeWhile { it == ' ' || it == '\t' }
        val rest = line.drop(indent.length)
        val digits = rest.takeWhile { it in '0'..'9' }
        val mark = when {
            digits != "" && digits.length < 10 && rest.getOrNull(digits.length).let { it == '.' || it == ')' } -> rest.take(digits.length + 1)
            digits == "" && rest.firstOrNull().let { it == '-' || it == '*' || it == '+' } -> rest.take(1)
            else -> return null
        }
        if (rest.getOrNull(mark.length) != ' ') return null
        var length = indent.length + mark.length + 1
        val box = listOf("[ ] ", "[x] ", "[X] ").any { line.startsWith(it, length) }
        if (box) length += 4
        // With an empty line, or what's typed next still belongs to the last item.
        if (line.length == length) return Replacement(from, at, "\n", from + 1, from + 1)
        val next = if (digits == "") mark else "${digits.toLong() + 1}${mark.last()}"
        val new = "\n$indent$next ${if (box) "[ ] " else ""}"
        return Replacement(at, at, new, at + new.length, at + new.length)
    }
}
