// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.memillo.shared.content.Block
import app.memillo.shared.content.RichText
import app.memillo.shared.content.Style
import app.memillo.shared.content.parseMarkdown
import app.memillo.shared.content.plainText
import app.memillo.shared.content.tick
import app.memillo.shared.lists.between
import app.memillo.shared.notes.fold
import app.memillo.shared.notes.moved
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The cases in testdata/, which the server's or the web's tests use too. */
class SharedCasesTest {
    private fun cases(name: String) = Json.parseToJsonElement(testdata(name)).jsonArray
    private operator fun JsonElement.get(name: String) = jsonObject.getValue(name).jsonPrimitive.content

    @Test
    fun positions() {
        for (c in cases("sync/position.json")) assertEquals(c["position"], between(c["after"], c["before"]), "$c")
    }

    @Test
    fun cursors() {
        for (c in cases("cursor.json")) {
            val (old, now) = c.jsonArray.map { it.jsonPrimitive.content }
            val text = now.replace("|", "")
            val at = moved(old.replace("|", ""), text, old.indexOf('|'))
            assertEquals(now, text.substring(0, at) + "|" + text.substring(at), old)
        }
    }

    @Test
    fun markdown() {
        val wrong = cases("markdown/cases.json").mapNotNull { c ->
            val text = c["text"]
            val got = JsonArray(parseMarkdown(text).map(::canonical))
            val want = c.jsonObject.getValue("blocks")
            when {
                got != want -> "$text\n  got  $got\n  want $want"
                plainText(text) != c["plain"] -> "$text\n  got  ${plainText(text)}\n  want ${c["plain"]}"
                else -> null
            }
        }
        assertTrue(wrong.isEmpty(), "${wrong.size} differ:\n" + wrong.take(8).joinToString("\n"))
    }

    private fun list(vararg of: Any): JsonArray = JsonArray(of.map { if (it is JsonElement) it else if (it is Int) JsonPrimitive(it) else JsonPrimitive("$it") })

    private fun rich(t: RichText): JsonArray = list(t.text, *t.marks.map {
        val style = when (it.style) {
            Style.Strong -> "strong"
            Style.Emphasis -> "em"
            Style.Strikethrough -> "del"
            Style.Code -> "code"
            Style.Link -> "link"
            Style.MissingPicture -> "missing"
        }
        if (it.link == "") list(it.start, it.end, style) else list(it.start, it.end, style, it.link)
    }.toTypedArray())

    private fun canonical(b: Block): JsonArray = when (b) {
        is Block.Paragraph -> list("p", rich(b.text))
        is Block.Heading -> list("h${b.level}", rich(b.text))
        is Block.Code -> list("code", b.text, b.info)
        is Block.Rule -> list("rule")
        is Block.Quote -> list("quote", *b.blocks.map(::canonical).toTypedArray())
        is Block.Bullets -> list("ul", *b.items.map(::entry).toTypedArray())
        is Block.Numbers -> list("ol${b.start}", *b.items.map(::entry).toTypedArray())
        is Block.Table -> list(
            "table", list(*b.head.map(::rich).toTypedArray()),
            list(*b.align.map { if (it == Block.Align.Start) "" else if (it == Block.Align.End) "right" else "center" }.toTypedArray()),
            *b.rows.map { r -> list(*r.map(::rich).toTypedArray()) }.toTypedArray(),
        )
    }

    private fun entry(e: Block.Entry) = list(e.checkbox?.let { "${it.checked} ${it.line}" } ?: "", *e.blocks.map(::canonical).toTypedArray())

    @Test
    fun oddTextTakesNoTime() {
        val odd = listOf(
            "*", "[", "`a", "**a ", "> ", "- ", "_a ", "~~a", "|-", "# ", "*a**", "![", "<h", "(", "**a** ", "[a](", "- a\n", "> a\n", "*a **b** ",
        )
        for (s in odd) {
            val text = s.repeat(20_000)
            val time = measureTime {
                parseMarkdown(text)
                plainText(text)
            }
            // Milliseconds, unless the time grows with the square of the length; much more in Kotlin/Native's debug builds.
            assertTrue(time < 5.seconds, "$s: $time")
        }
    }

    @Test
    fun ticking() {
        assertEquals("a\n- [x] b [ ]", tick("a\n- [ ] b [ ]", 1, true))
        assertEquals("- [ ] b", tick("- [X] b", 0, false))
        assertEquals("a", tick("a", 5, true))
    }

    @Test
    fun folding() {
        assertEquals("creme brulee nandu aeiouyd", fold("Crème BRÛLÉE Ñandú aéíöüýđ").replace("đ", "d"))
        assertEquals("αθηνα ивановии tieng viet", fold("Αθήνα ИвановЙй Tiếng Việt"))
        assertEquals("cafe", fold("cafe\u0301"))
    }
}
