// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.memillo.shared.notes.Format
import app.memillo.shared.notes.Replacement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** `[` and `]` around the selection, or | for the cursor. */
class FormatTest {
    private fun check(before: String, after: String, change: (String, Int, Int) -> Replacement?) {
        val start = before.indexOfFirst { it in "‹|" }
        val end = if (before[start] == '|') start else before.indexOf('›') - 1
        val text = before.filter { it !in "‹›|" }
        val r = change(text, start, end)!!
        val now = text.replaceRange(r.start, r.end, r.text)
        val marked = if (r.from == r.to) now.replaceRange(r.from, r.from, "|") else now.substring(0, r.from) + "‹" + now.substring(r.from, r.to) + "›" + now.substring(r.to)
        assertEquals(after, marked, before)
    }

    @Test
    fun wrapping() {
        fun bold(a: String, b: String) = check(a, b) { t, s, e -> Format.wrap(t, s, e, "**", "**") }
        fun italic(a: String, b: String) = check(a, b) { t, s, e -> Format.wrap(t, s, e, "*", "*") }
        bold("a ‹b› c", "a **‹b›** c")
        bold("a **‹b›** c", "a ‹b› c")
        bold("|", "**|**")
        bold("**|**", "|")
        italic("**‹b›**", "***‹b›***")
        italic("a*‹b›*", "a‹b›")
        check("‹x›", "[‹x›](https://)") { t, s, e -> Format.wrap(t, s, e, "[", "](https://)") }
    }

    @Test
    fun prefixing() {
        fun list(a: String, b: String) = check(a, b) { t, s, e -> Format.prefix(t, s, e, "- ") }
        list("a\nb|c\nd", "a\n- bc|\nd")
        list("‹a\nb›", "‹- a\n- b›")
        list("- a\n‹- b\n- c›", "- a\n‹b\nc›")
        list("|", "- |")
    }

    @Test
    fun enter() {
        fun enter(a: String, b: String) = check(a, b) { t, s, _ -> Format.enter(t, s) }
        enter("- a|", "- a\n- |")
        enter("x\n  9. a|b", "x\n  9. a\n  10. |b")
        enter("- [x] a|\nb", "- [x] a\n- [ ] |\nb")
        enter("- a\n- |", "- a\n\n|")
        enter("- [ ] |", "\n|")
        for (s in listOf("a", "", "-a", "-", "12", "**a**", "99999999999. a")) assertNull(Format.enter(s, s.length), s)
    }
}
