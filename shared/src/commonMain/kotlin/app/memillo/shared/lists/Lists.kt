// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.lists

import app.memillo.shared.model.Fields
import app.memillo.shared.model.Item
import app.memillo.shared.model.Rows
import app.memillo.shared.notes.Edits
import app.memillo.shared.notes.Limits
import app.memillo.shared.notes.Undo
import app.memillo.shared.notes.edit
import app.memillo.shared.notes.fit
import app.memillo.shared.notes.fold
import app.memillo.shared.notes.inParts
import app.memillo.shared.notes.words
import app.memillo.shared.sync.State
import app.memillo.shared.sync.Sync
import app.memillo.shared.sync.newId

/** A list as it's shown. */
data class Contents(val open: List<Line>, val checked: List<Item>)

/** What adding an item came to. */
sealed interface Added {
    data class New(val id: String) : Added

    /** It was on the list, checked. */
    data class Unchecked(val id: String) : Added

    /** It's on the list already, so nothing was done; [Lists.addAgain] adds it all the same. */
    data class There(val item: Item) : Added

    data object Nothing : Added
}

/** The items of notes that are lists. */
class Lists internal constructor(private val sync: Sync) {
    private val rows: Rows get() = sync.state.value.rows

    fun contents(state: State, note: String): Contents {
        val items = state.rows.items(note)
        return Contents(arrange(items, state.rows.sections(note)), items.filter { it.checked })
    }

    // --- Adding ---

    /**
     * Adds an item to a [section], or if that's empty and the item was on the list before, where it was then.
     * One that's checked is unchecked instead, and one deleted earlier comes back.
     */
    fun add(note: String, text: String, section: String = ""): Added {
        var added: Added = Added.Nothing
        sync.edit { added = add(this, rows, note, text, section, false) }
        return added
    }

    /** Adds an item even if there's one like it. */
    fun addAgain(note: String, text: String, section: String = "") = sync.edit { insert(note, text.trim(), section, newId(), end(rows, note, section)) }

    /** Adds one item for each line, as when a list is pasted; without its bullets and boxes. Returns how many. */
    fun addLines(note: String, text: String, section: String = ""): Int {
        val lines = text.split('\n').map { l ->
            val s = l.trim().removePrefix("•").trimStart()
            val item = app.memillo.shared.content.Parser.item(s)?.takeIf { !it.ordered }?.text ?: s
            app.memillo.shared.content.Parser.task(item)?.second ?: item
        }.filter { it.isNotBlank() }
        // One after the other, as each goes after the last.
        for (part in lines.flatMap { it.inParts(Limits.ITEM) }) sync.edit { add(this, rows, note, part, section, true) }
        return lines.size
    }

    private fun add(edits: Edits, rows: Rows, note: String, text: String, section: String, again: Boolean): Added {
        val wanted = text.trim().fit(Limits.ITEM)
        if (wanted == "" || rows.note(note) == null) return Added.Nothing
        val folded = fold(wanted)
        // One that's on the list if possible, or else the latest that was deleted.
        val old = rows.itemRows.rows.values.filter { it.note == note && it.folded == folded }
            .maxWithOrNull(compareBy({ if (it.deleted) 0 else if (it.checked) 1 else 2 }, { it.created }))
        if (old != null && !old.deleted && old.checked) {
            edits.put("item", old.id, Fields(checked = false))
            return Added.Unchecked(old.id)
        }
        if (old != null && !old.deleted && !again) return Added.There(old)
        val to = if (section == "" && old != null && rows.sections(note).any { it.id == old.section }) old.section else section
        val id = if (old?.deleted == true) old.id else newId()
        edits.insert(note, wanted, to, id, end(rows, note, to))
        return Added.New(id)
    }

    private fun Edits.insert(note: String, text: String, section: String, id: String, position: String) {
        if (text != "") {
            put("item", id, Fields(note = note, text = text, section = section, parent = "", checked = false, deleted = false, due = "", position = position))
        }
    }

    private fun end(rows: Rows, note: String, section: String): String =
        between(rows.items(note).lastOrNull { it.parent == "" && it.section == section }?.position ?: "", "")

    /** Items from the list's past that begin with what's typed: checked ones first, then deleted ones. */
    fun suggestions(note: String, typed: String, most: Int = 6): List<Item> {
        val words = words(typed)
        if (words.isEmpty()) return emptyList()
        return rows.itemRows.rows.values.filter { i ->
            i.note == note && i.folded.split(' ', '\t', '\n').let { parts -> words.all { w -> parts.any { it.startsWith(w) } } }
        }.sortedWith(compareBy<Item> { it.deleted }.thenBy { it.checked }.thenByDescending { it.created })
            .distinctBy { it.folded }.filter { it.deleted || it.checked }.take(most)
    }

    // --- Items ---

    /** Checks or unchecks an item; what's under it is checked with it. */
    fun check(item: String, on: Boolean): Undo {
        val i = rows.item(item) ?: return Undo {}
        val all = listOf(i) + if (on) rows.items(i.note).filter { it.parent == i.id && !it.checked } else emptyList()
        return each(all, Fields(checked = on), Fields(checked = !on))
    }

    fun uncheckAll(note: String): Undo = each(rows.items(note).filter { it.checked }, Fields(checked = false), Fields(checked = true))

    fun deleteChecked(note: String): Undo = delete(rows.items(note).filter { it.checked })
    fun delete(item: String): Undo = delete(listOfNotNull(rows.item(item)))

    private fun delete(items: List<Item>): Undo {
        // What was under them stands on its own after, so it's put back too.
        val under = items.flatMap { i -> rows.items(i.note).filter { it.parent == i.id && it !in items } }
        sync.edit { for (i in items) put("item", i.id, Fields(deleted = true)) }
        return Undo {
            sync.edit {
                for (i in items.sortedBy { it.parent != "" }) put("item", i.id, Fields(note = i.note, text = i.text, parent = i.parent, deleted = false))
                for (i in under) put("item", i.id, Fields(parent = i.parent))
            }
        }
    }

    private fun each(items: List<Item>, set: Fields, back: Fields): Undo {
        sync.edit { for (i in items) put("item", i.id, set) }
        return Undo { sync.edit { for (i in items) put("item", i.id, back) } }
    }

    /** Changes an item's text, unless it's empty or too long: then false. */
    fun setText(item: String, text: String): Boolean {
        val wanted = text.trim()
        if (wanted == "" || wanted.fit(Limits.ITEM) != wanted) return false
        if (rows.item(item)?.text != wanted) sync.edit { put("item", item, Fields(text = wanted)) }
        return true
    }

    /** A day such as 2027-01-31, or empty for none. */
    fun setDue(item: String, day: String) = sync.edit { put("item", item, Fields(due = day)) }

    /** Moves an item to the end of a section, or of what's in none. */
    fun setSection(item: String, section: String) {
        val i = rows.item(item) ?: return
        sync.edit { put("item", item, Fields(section = section, parent = "", position = end(rows, i.note, section))) }
    }

    /**
     * Drops an item before line [index] of [Contents.open], counted without the item itself and what's
     * under it; under the item above if [sub]. For dragging, and for keys that move or indent.
     */
    fun move(item: String, index: Int, sub: Boolean) {
        val i = rows.item(item) ?: return
        val to = place(contents(sync.state.value, i.note).open, i, index, sub) ?: return
        sync.edit { put("item", item, Fields(parent = to.parent, section = to.section, position = to.position)) }
    }

    /** One place up or down, for the keyboard. */
    fun nudge(item: String, down: Boolean) {
        val (rest, at, sub) = around(item) ?: return
        val step = if (down) 1 else -1
        var to = at + step
        // Past an item goes past what's under it too.
        if (!sub) while ((rest.getOrNull(to) as? Line.Entry)?.sub == true) to += step
        if (to in 0..rest.size) move(item, to, sub)
    }

    /** Puts an item under the one above, or takes it out. */
    fun indent(item: String, on: Boolean) {
        val (_, at, sub) = around(item) ?: return
        if (sub != on) move(item, at, on)
    }

    /** The lines without an item and what's under it, the item's index in them, and whether it's under another. */
    private fun around(item: String): Triple<List<Line>, Int, Boolean>? {
        val i = rows.item(item) ?: return null
        val lines = contents(sync.state.value, i.note).open.filter { !(it is Line.Entry && it.sub && it.item.parent == item) }
        val at = lines.indexOfFirst { it.id == item }
        return if (at < 0) null else Triple(lines - lines[at], at, (lines[at] as Line.Entry).sub)
    }

    // --- Sections ---

    fun addSection(note: String, name: String): String {
        val id = newId()
        sync.edit { put("section", id, Fields(note = note, name = name.trim().fit(Limits.NAME), position = between(rows.sections(note).lastOrNull()?.position ?: "", ""))) }
        return id
    }

    fun renameSection(section: String, name: String) = sync.edit { put("section", section, Fields(name = name.trim().fit(Limits.NAME))) }

    /** Its items stay, in no section. */
    fun deleteSection(section: String) = sync.edit { put("section", section, Fields(deleted = true)) }

    /** Moves a section to [index] among the others. */
    fun moveSection(section: String, index: Int) {
        val note = rows.sectionRows[section]?.note ?: return
        val others = rows.sections(note).filter { it.id != section }
        val at = index.coerceIn(0, others.size)
        sync.edit { put("section", section, Fields(position = between(others.getOrNull(at - 1)?.position ?: "", others.getOrNull(at)?.position ?: ""))) }
    }
}
