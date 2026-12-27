// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.memillo.shared.lists.Added
import app.memillo.shared.model.Kind
import app.memillo.shared.notes.Editor
import app.memillo.shared.notes.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Named after docs/requirements/lists.md and the others. All of it works offline. */
class ListsTest {
    private fun Fake.id(text: String) = state.rows.notes.flatMap { state.rows.items(it.id) }.first { it.text == text }.id

    @Test
    fun addingAndSuggesting() = test {
        val n = list()
        assertEquals(4, core.lists.addLines(n, "- [ ] Milk\n* Bread\n\n• Eggs\n2 lemons"))
        assertEquals("Milk Bread Eggs 2 lemons", open(n))
        val lists = core.lists
        val there = lists.add(n, " milk ")
        assertIs<Added.There>(there)
        val undo = lists.check(id("Milk"), true)
        assertEquals("Bread Eggs 2 lemons", open(n))
        undo.undo()
        assertEquals("Milk Bread Eggs 2 lemons", open(n))
        lists.check(id("Milk"), true)
        assertIs<Added.Unchecked>(lists.add(n, "MILK"))

        // LIST-8: an item's section is remembered.
        val dairy = lists.addSection(n, "Dairy")
        lists.setSection(id("Milk"), dairy)
        lists.addLines(n, "Crème fraîche", dairy)
        assertEquals("Bread Eggs 2 lemons [Dairy] Milk Crème fraîche", open(n))
        lists.delete(id("Milk"))
        lists.check(id("Crème fraîche"), true)
        assertEquals(listOf("Crème fraîche"), lists.suggestions(n, "fra cre").map { it.text })
        assertEquals(listOf("Milk"), lists.suggestions(n, "mi").map { it.text })
        assertEquals(emptyList(), lists.suggestions(n, "bre"))
        assertIs<Added.New>(lists.add(n, "milk"))
        assertEquals("Bread Eggs 2 lemons [Dairy] milk", open(n))

        lists.uncheckAll(n).undo()
        assertEquals(1, lists.contents(state, n).checked.size)
        lists.deleteChecked(n)
        assertEquals(0, lists.contents(state, n).checked.size)
    }

    @Test
    fun moving() = test {
        val n = list()
        val lists = core.lists
        lists.addLines(n, "a\nb\nc\nd")
        val s = lists.addSection(n, "S")
        fun move(text: String, index: Int, sub: Boolean, want: String) {
            lists.move(id(text), index, sub)
            assertEquals(want, open(n), "$text to $index")
        }
        move("a", 4, false, "b c d [S] a")
        move("c", 1, true, "b >c d [S] a")
        move("d", 2, true, "b >c >d [S] a")
        move("d", 1, true, "b >d >c [S] a")
        move("a", 1, false, "b >d >c a [S]")
        move("b", 2, false, "a [S] b >d >c")
        move("b", 0, true, "b >d >c a [S]")
        move("d", 3, false, "b >c a d [S]")
        move("c", 0, true, "c b a d [S]")
        val before = state.unsent
        move("a", 2, false, "c b a d [S]")
        assertEquals(before, state.unsent, "dropped where it was")
        move("b", 1, true, "c >b a d [S]")
        lists.check(id("c"), true)
        assertEquals("a d [S]", open(n), "what's under it goes with it")
        lists.check(id("b"), false)
        assertEquals("b a d [S]", open(n))
        lists.check(id("c"), false)
        lists.delete(id("c")).undo()
        assertEquals("c >b a d [S]", open(n))
        val t = lists.addSection(n, "T")
        lists.moveSection(t, 0)
        assertEquals("c >b a d [T] [S]", open(n))
        lists.setSection(id("a"), s)
        lists.deleteSection(s)
        assertEquals("c >b a d [T]", open(n))
    }

    @Test
    fun movingByKeyboard() = test {
        val n = list()
        val lists = core.lists
        lists.addLines(n, "a\nb\nc\nd")
        lists.addSection(n, "S")
        fun after(want: String, change: () -> Unit) {
            change()
            assertEquals(want, open(n))
        }
        after("a >b c d [S]") { lists.indent(id("b"), true) }
        after("c a >b d [S]") { lists.nudge(id("c"), false) }
        after("a >b c d [S]") { lists.nudge(id("c"), true) }
        after("c a >b d [S]") { lists.nudge(id("a"), true) }
        after("c a >b [S] d") { lists.nudge(id("d"), true) }
        after("c a >b [S] d") { lists.nudge(id("d"), true) }
        after("c a b [S] d") { lists.indent(id("b"), false) }
        after("c a b [S] d") { lists.indent(id("c"), true) }
    }

    @Test
    fun noteToListAndBack() = test {
        val n = core.notes.create(Kind.Text)
        val text = "Milk\n- [x] Eggs\n    - six\n\n# Bakery\n1. Bread\n" + "x".repeat(30_000)
        core.notes.setText(n, text)
        core.notes.toList(n)
        val items = state.rows.items(n)
        assertEquals(listOf("Milk", "Eggs", "six", "Bread"), items.take(4).map { it.text })
        assertEquals("x".repeat(30_000), items.drop(4).joinToString("") { it.text })
        assertTrue(items[1].checked && items[2].parent == items[1].id && items[3].section != "")
        core.notes.toText(n)
        val note = state.rows.note(n)!!
        assertEquals(Kind.Text, note.kind)
        assertTrue(note.body.startsWith("- [ ] Milk\n- [x] Eggs\n    - [ ] six\n\n## Bakery\n\n- [ ] Bread\n"), note.body.take(100))
        assertEquals(emptyList(), state.rows.items(n))
    }

    @Test
    fun home() = test {
        val notes = core.notes
        fun shelf(place: Place, query: String = "") = notes.shelf(state, place, query).let { s -> s.pinned.map { "*" + it.note.title } + s.others.map { it.note.title } }
        fun note(title: String) = notes.create(Kind.List).also { notes.editor(it, Editor.Field.Title).typed(title) }
        val a = note("Café")
        val b = note("Tools")
        val c = note("Old")
        core.lists.add(b, "Jalapeño")
        notes.pin(a, true)
        notes.archive(c, true)
        assertEquals(listOf("*Café", "Tools"), shelf(Place.Home))
        assertEquals(listOf("Old"), shelf(Place.Archive))
        val house = notes.newLabel("House")
        val garden = notes.newLabel("House/Garden")
        assertEquals(house, notes.newLabel(" house "))
        notes.label(b, garden, true)
        notes.label(c, house, true)
        assertEquals(setOf("Tools", "Old"), shelf(Place.Labeled(house)).toSet())
        assertEquals(listOf("Tools"), shelf(Place.Labeled(garden)))
        assertEquals(listOf("Tools"), shelf(Place.Home, "JALAPENO too"))
        assertEquals(listOf("Tools"), shelf(Place.Home, "garden"))
        assertEquals(listOf("Café"), shelf(Place.Home, "cafe"))
        notes.trash(a).undo()
        notes.trash(a)
        assertEquals(listOf("Café"), shelf(Place.Trash))
        assertEquals(emptyList(), shelf(Place.Home, "cafe"))
        notes.emptyTrash()
        assertEquals(emptyList(), shelf(Place.Trash))
        assertTrue(notes.dropIfEmpty(notes.create(Kind.Text)) && !notes.dropIfEmpty(b))
    }

    @Test
    fun reminders() = test {
        val n = list()
        core.lists.add(n, "Bins")
        core.notes.editor(n, Editor.Field.Title).typed("Chores")
        val reminders = core.reminders
        val item = id("Bins")
        reminders.set(n, item, time + 100_000)
        reminders.set(n, "", time + 50_000)
        reminders.set(n, "", time + 60_000)
        assertEquals(listOf("Chores/", "Bins/Chores"), reminders.next(state).map { "${it.title}/${it.text}" })
        assertEquals(emptyList(), reminders.due(state))
        time += 70_000
        val due = reminders.due(state).single()
        reminders.snooze(due.id)
        assertEquals(emptyList(), reminders.due(state))
        time += 70 * 60_000
        assertEquals(2, reminders.due(state).size)
        reminders.done(due.id)
        core.lists.check(item, true)
        assertEquals(emptyList(), reminders.due(state), "a checked item needs no reminder")
    }
}
