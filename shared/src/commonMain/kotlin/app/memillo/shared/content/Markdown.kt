// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.content

// Markdown to blocks that each app draws with its own means. The same rules as the web's markdown.js:
// testdata/markdown/ tests both. Written without regular expressions, as those of the JVM run out of stack
// on long texts.

enum class Style { Strong, Emphasis, Strikethrough, Code, Link, MissingPicture }

/** Characters [start] until [end] of a [RichText]. [link] is where a [Style.Link] goes. */
data class Mark(val start: Int, val end: Int, val style: Style, val link: String = "")

data class RichText(val text: String, val marks: List<Mark>)

sealed interface Block {
    data class Paragraph(val text: RichText) : Block
    data class Heading(val level: Int, val text: RichText) : Block
    /** [info] is what stood after the opening fence, such as a language. */
    data class Code(val text: String, val info: String) : Block
    data object Rule : Block
    data class Quote(val blocks: List<Block>) : Block
    data class Bullets(val items: List<Entry>) : Block
    data class Numbers(val start: Int, val items: List<Entry>) : Block
    data class Table(val head: List<RichText>, val align: List<Align>, val rows: List<List<RichText>>) : Block

    enum class Align { Start, Center, End }

    /** An item. With a [checkbox], see [tick]. */
    data class Entry(val blocks: List<Block>, val checkbox: Checkbox? = null)

    /** [line] counts from 0 in the note's text. */
    data class Checkbox(val checked: Boolean, val line: Int)
}

fun parseMarkdown(text: String): List<Block> = Parser.blocks(text.split('\n').mapIndexed { n, s -> SourceLine(s, n) }, 0)

/** The text with the checkbox in a line on or off. */
fun tick(text: String, line: Int, checked: Boolean): String {
    val lines = text.split('\n').toMutableList()
    val s = lines.getOrNull(line) ?: return text
    val at = s.indices.firstOrNull { s.startsWith("[ ]", it) || s.startsWith("[x]", it) || s.startsWith("[X]", it) } ?: return text
    lines[line] = s.replaceRange(at, at + 3, if (checked) "[x]" else "[ ]")
    return lines.joinToString("\n")
}

/** A note's text without the marks, for a preview. */
fun plainText(text: String): String = text.split('\n').mapNotNull { l ->
    val fence = Parser.fence(l)
    if (fence != null && fence.info.all { it.isLetterOrDigit() || it == '_' } || Parser.isRule(l) || Parser.isCut(l)) return@mapNotNull null
    var s = Parser.heading(l)?.second ?: l
    s = Parser.quoted(s) ?: s
    Parser.item(s)?.takeIf { !it.ordered && it.text != "" }?.let { s = s.takeWhile(Char::isWhitespace) + "• " + (Parser.task(it.text)?.second ?: it.text) }
    rich(s).text
}.joinToString("\n").trim()

internal fun rich(text: String): RichText {
    val out = StringBuilder()
    val marks = mutableListOf<Mark>()
    fun add(spans: List<Span>) {
        for (s in spans) {
            val start = out.length
            when (s) {
                is Span.Text -> out.append(s.text)
                is Span.Code -> out.append(s.text).also { marks += Mark(start, out.length, Style.Code) }
                is Span.Missing -> out.append(s.text.ifEmpty { "…" }).also { marks += Mark(start, out.length, Style.MissingPicture) }
                is Span.Styled -> add(s.spans).also { marks += Mark(start, out.length, s.style) }
                is Span.Link -> add(s.spans).also { marks += Mark(start, out.length, Style.Link, s.to) }
            }
        }
    }
    add(inline(text))
    return RichText(out.toString(), marks)
}

internal class SourceLine(val s: String, val n: Int)

private const val DEEPEST = 12

internal object Parser {
    class Fence(val mark: Char, val length: Int, val info: String)
    class ListItem(val indent: Int, val mark: String, val text: String) {
        val ordered get() = mark[0].isDigit()
    }

    /** The line after at most three spaces, or null if there are more. */
    private fun body(s: String): String? = s.trimStart().takeIf { s.length - it.length <= 3 }

    fun fence(s: String): Fence? {
        val t = body(s) ?: return null
        val mark = t.firstOrNull()?.takeIf { it == '`' || it == '~' } ?: return null
        val length = t.takeWhile { it == mark }.length
        val info = t.substring(length).trim()
        return if (length < 3 || '`' in info) null else Fence(mark, length, info)
    }

    private fun closes(s: String, f: Fence): Boolean {
        val t = body(s)?.trimEnd() ?: return false
        return t.length >= f.length && t.all { it == f.mark }
    }

    fun heading(s: String): Pair<Int, String>? {
        val t = body(s) ?: return null
        val level = t.takeWhile { it == '#' }.length
        if (level !in 1..6 || level < t.length && !t[level].isWhitespace()) return null
        val text = t.substring(level).trim()
        val end = text.trimEnd('#')
        return level to if (end == "" || end.last().isWhitespace()) end.trimEnd() else text
    }

    fun isRule(s: String): Boolean {
        val t = body(s)?.filter { !it.isWhitespace() } ?: return false
        return t.length >= 3 && t[0] in "-*_" && t.all { it == t[0] }
    }

    fun quoted(s: String): String? = body(s)?.takeIf { it.startsWith('>') }?.drop(1)?.removePrefix(" ")

    private fun indentOf(s: String): Int = s.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 4L else 1L }.toInt()

    private fun dedent(s: String, n: Int): String {
        val white = s.takeWhile(Char::isWhitespace).replace("\t", "    ")
        return (white + s.trimStart()).drop(minOf(n, indentOf(white)))
    }

    fun item(s: String): ListItem? {
        val t = s.trimStart()
        val length = when {
            t == "" -> return null
            t[0] in "-*+" -> 1
            else -> t.takeWhile { it in '0'..'9' }.length.let { if (it in 1..9 && it < t.length && t[it] in ".)") it + 1 else return null }
        }
        if (length < t.length && !t[length].isWhitespace()) return null
        return ListItem(indentOf(s), t.substring(0, length), t.substring(length).trimStart())
    }

    /** If an item begins with a checkbox: whether it's checked, and the rest. */
    fun task(s: String): Pair<Boolean, String>? {
        if (s.length < 3 || s[0] != '[' || s[2] != ']' || s[1] !in " xX" || s.length > 3 && !s[3].isWhitespace()) return null
        return (s[1] != ' ') to s.drop(3).trimStart()
    }

    private fun cells(line: String): List<String> {
        val out = mutableListOf(StringBuilder())
        val s = line.trim().removePrefix("|")
        var i = 0
        while (i < s.length) {
            if (s.startsWith("\\|", i)) out.last().append(s[++i])
            else if (s[i] == '|') out += StringBuilder()
            else out.last().append(s[i])
            i++
        }
        if (out.size > 1 && out.last().isBlank()) out.removeAt(out.lastIndex)
        return out.map { it.trim().toString() }
    }

    /** The line under a table's head. */
    fun isCut(s: String): Boolean {
        val parts = s.trim().removePrefix("|").removeSuffix("|").split('|')
        return parts.all { p -> p.trim().removePrefix(":").removeSuffix(":").let { it != "" && it.all { c -> c == '-' } } }
    }

    fun blocks(lines: List<SourceLine>, depth: Int): List<Block> {
        val out = mutableListOf<Block>()
        fun tableAt(i: Int) = i + 1 < lines.size && '|' in lines[i].s && isCut(lines[i + 1].s) && cells(lines[i].s).size == cells(lines[i + 1].s).size
        fun starts(i: Int): Boolean {
            val s = lines[i].s
            return fence(s) != null || heading(s) != null || isRule(s) || quoted(s) != null || item(s) != null || tableAt(i)
        }
        var i = 0
        while (i < lines.size) {
            val s = lines[i].s
            val fence = fence(s)
            val heading = heading(s)
            val item = if (depth < DEEPEST) item(s) else null
            if (s.isBlank()) {
                i++
            } else if (fence != null) {
                val code = mutableListOf<String>()
                i++
                while (i < lines.size && !closes(lines[i].s, fence)) code += lines[i++].s
                i++
                out += Block.Code(code.joinToString("\n"), fence.info)
            } else if (heading != null) {
                out += Block.Heading(heading.first, rich(heading.second))
                i++
            } else if (isRule(s)) {
                out += Block.Rule
                i++
            } else if (depth < DEEPEST && quoted(s) != null) {
                val inner = mutableListOf<SourceLine>()
                while (i < lines.size) inner += SourceLine(quoted(lines[i].s) ?: break, lines[i++].n)
                out += Block.Quote(blocks(inner, depth + 1))
            } else if (item != null) {
                val items = mutableListOf<Block.Entry>()
                fun next(at: Int) = lines.getOrNull(at)?.s?.let(::item)?.takeIf { it.ordered == item.ordered && it.indent <= item.indent + 1 }
                while (i < lines.size) {
                    val at = next(i)?.takeIf { !isRule(lines[i].s) } ?: break
                    val task = task(at.text)
                    val line = lines[i].n
                    val inner = mutableListOf(SourceLine(task?.second ?: at.text, line))
                    i++
                    while (i < lines.size) {
                        val t = lines[i].s
                        val following = lines.getOrNull(i + 1)?.s
                        if (t.isBlank()) {
                            // An empty line goes on with the item if what follows is indented.
                            if (following.isNullOrBlank() || indentOf(following) <= item.indent + 1) break
                        } else if (indentOf(t) <= item.indent + 1 && (starts(i) || lines[i - 1].s.isBlank())) {
                            break
                        }
                        inner += SourceLine(dedent(t, at.indent + at.mark.length + 1), lines[i++].n)
                    }
                    items += Block.Entry(blocks(inner, depth + 1), task?.let { Block.Checkbox(it.first, line) })
                    // One empty line may separate items.
                    if (i + 1 < lines.size && lines[i].s.isBlank() && next(i + 1) != null) i++
                }
                out += if (item.ordered) Block.Numbers(item.mark.dropLast(1).toInt(), items) else Block.Bullets(items)
            } else if (tableAt(i)) {
                val head = cells(s)
                val align = cells(lines[i + 1].s).map {
                    if (!it.endsWith(':')) Block.Align.Start else if (it.startsWith(':')) Block.Align.Center else Block.Align.End
                }
                i += 2
                val rows = mutableListOf<List<RichText>>()
                while (i < lines.size && !lines[i].s.isBlank() && '|' in lines[i].s) {
                    val row = cells(lines[i++].s)
                    // As wide as the head, but nothing of a longer row is dropped.
                    rows += List(maxOf(head.size, row.size)) { rich(row.getOrElse(it) { "" }) }
                }
                out += Block.Table(head.map(::rich), align, rows)
            } else {
                val text = mutableListOf(s.trim())
                i++
                while (i < lines.size && !lines[i].s.isBlank() && (depth >= DEEPEST || !starts(i))) text += lines[i++].s.trim()
                out += Block.Paragraph(rich(text.joinToString("\n")))
            }
        }
        return out
    }
}
