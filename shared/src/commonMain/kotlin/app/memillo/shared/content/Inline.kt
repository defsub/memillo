// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.content

internal sealed interface Span {
    data class Text(val text: String) : Span
    data class Code(val text: String) : Span
    data class Missing(val text: String) : Span
    data class Styled(val style: Style, val spans: List<Span>) : Span
    data class Link(val to: String, val spans: List<Span>) : Span
}

private const val DEEPEST = 12
private val ADDRESSES = listOf("https://", "http://", "mailto:", "tel:")

internal fun inline(text: String, depth: Int = 0): List<Span> =
    if (depth > DEEPEST) listOf(Span.Text(text)) else Inline(text, depth).parse()

/** Tries each kind of mark at each place, in the order of the web's inlineRE. */
private class Inline(private val s: String, private val depth: Int) {
    private val out = mutableListOf<Span>()
    private val text = StringBuilder()

    /** Marks that aren't closed anywhere further on, so as not to look again at each. */
    private val open = HashSet<String>()

    /** Where strong text begins that emphasis around it can't get past, for the same reason. */
    private val stuck = HashSet<Int>()

    private fun put(span: Span) {
        if (text.isNotEmpty()) out += Span.Text(text.toString())
        text.clear()
        out += span
    }

    fun parse(): List<Span> {
        var i = 0
        while (i < s.length) {
            val end = when (s[i]) {
                '\\' -> escaped(i)
                '`' -> code(i)
                '!', '[' -> link(i)
                '<' -> angled(i)
                'h' -> address(i)
                '*' -> marked(i, "**", Style.Strong) ?: emphasis(i)
                '_' -> marked(i, "__", Style.Strong) ?: marked(i, "_", Style.Emphasis)
                '~' -> marked(i, "~~", Style.Strikethrough)
                else -> null
            }
            if (end == null) text.append(s[i++]) else i = end
        }
        if (text.isNotEmpty()) out += Span.Text(text.toString())
        return out
    }

    private fun escaped(i: Int): Int? {
        val c = s.getOrNull(i + 1) ?: return null
        if (c !in '!'..'/' && c !in ':'..'@' && c !in '['..'`' && c !in '{'..'~') return null
        text.append(c)
        return i + 2
    }

    private fun run(i: Int): Int {
        var end = i
        while (end < s.length && s[end] == s[i]) end++
        return end - i
    }

    private fun code(i: Int): Int? {
        val length = run(i)
        if ("`$length" in open) return null
        var at = i + length
        while (true) {
            at = s.indexOf('`', at)
            if (at < 0) break
            val end = run(at)
            if (end == length) {
                put(Span.Code(s.substring(i + length, at)))
                return at + length
            }
            at += end
        }
        open += "`$length"
        return null
    }

    private fun link(i: Int): Int? {
        val picture = s[i] == '!'
        var at = i + if (picture) 1 else 0
        if (s.getOrNull(at) != '[') return null
        val from = ++at
        while (at < s.length && s[at] != ']') {
            at = when (s[at]) {
                '\\' -> if (at + 1 < s.length && s[at + 1] != '\n') at + 2 else return null
                '[' -> {
                    var end = at + 1
                    while (end < s.length && s[end] != '[' && s[end] != ']') end++
                    if (s.getOrNull(end) != ']') return null
                    end + 1
                }
                else -> at + 1
            }
        }
        if (!s.startsWith("](", at)) return null
        val title = s.substring(from, at)
        at = white(at + 2)
        if (s.getOrNull(at) == '<') at++
        val start = at
        while (at < s.length && !s[at].isWhitespace() && s[at] !in ")<>") {
            if (s[at] == '(') {
                at++
                while (at < s.length && !s[at].isWhitespace() && s[at] !in "()") at++
                if (s.getOrNull(at) != ')') return null
            }
            at++
        }
        val to = s.substring(start, at)
        if (s.getOrNull(at) == '>') at++
        val quote = white(at)
        if (quote > at && s.getOrNull(quote).let { it == '"' || it == '\'' }) {
            at = s.indexOf(s[quote], quote + 1) + 1
            if (at == 0) return null
        }
        at = white(at)
        if (s.getOrNull(at) != ')') return null
        // Only addresses that can do no harm become links.
        if (ADDRESSES.any { to.startsWith(it, ignoreCase = true) }) put(Span.Link(to, inline(title.ifEmpty { to }, depth + 1)))
        else if (picture) put(Span.Missing(title))
        else for (span in inline(title.ifEmpty { to }, depth + 1)) if (span is Span.Text) text.append(span.text) else put(span)
        return at + 1
    }

    private fun white(from: Int): Int {
        var at = from
        while (at < s.length && s[at].isWhitespace()) at++
        return at
    }

    private fun angled(i: Int): Int? {
        val to = s.substring(i + 1, wordEnd(i + 1))
        val rest = listOf("https://", "http://", "mailto:").firstOrNull { to.startsWith(it) } ?: return null
        if (to.length == rest.length || s.getOrNull(i + 1 + to.length) != '>') return null
        put(Span.Link(to, listOf(Span.Text(to))))
        return i + to.length + 2
    }

    private fun wordEnd(from: Int): Int {
        var at = from
        while (at < s.length && !s[at].isWhitespace() && s[at] != '<' && s[at] != '>') at++
        return at
    }

    private fun address(i: Int): Int? {
        val scheme = listOf("https://", "http://").firstOrNull { s.startsWith(it, i) } ?: return null
        var end = wordEnd(i)
        while (end > i + scheme.length && s[end - 1] in ".,;:!?'\")]*_~") end--
        if (end == i + scheme.length) return null
        val to = s.substring(i, end)
        put(Span.Link(to, listOf(Span.Text(to))))
        return end
    }

    /** Text from right after [mark] to right before the next: `**strong**`. */
    private fun marked(i: Int, mark: String, style: Style): Int? {
        if (mark in open || !s.startsWith(mark, i)) return null
        val word = mark[0] == '_' // which is also in the middle of names, where it means nothing
        if (word && s.getOrNull(i - 1)?.isLetterOrDigit() == true) return null
        val from = i + mark.length
        if (s.getOrNull(from)?.isWhitespace() != false) return null
        var at = from
        while (true) {
            at = s.indexOf(mark, at + 1)
            if (at < 0) break
            val next = s.getOrNull(at + mark.length)
            if (s[at - 1].isWhitespace() || word && next?.isLetterOrDigit() == true || mark == "**" && next == '*') continue
            put(Span.Styled(style, inline(s.substring(from, at), depth + 1)))
            return at + mark.length
        }
        open += mark
        return null
    }

    /** `*emphasis*`, which may have `**strong**` inside. */
    private fun emphasis(i: Int): Int? {
        val from = i + 1
        if (s.getOrNull(from).let { it == null || it == '*' || it.isWhitespace() }) return null
        val passed = mutableListOf<Int>()
        var at = s.indexOf('*', from)
        while (at >= 0) {
            if (!s[at - 1].isWhitespace() && s.getOrNull(at + 1) != '*') {
                put(Span.Styled(Style.Emphasis, inline(s.substring(from, at), depth + 1)))
                return at + 1
            }
            if (s.getOrNull(at + 1) != '*' || at in stuck) break
            passed += at
            val end = s.indexOf('*', at + 2)
            if (end <= at + 2 || s.getOrNull(end + 1) != '*') break
            at = s.indexOf('*', end + 2)
        }
        stuck += passed
        return null
    }
}
