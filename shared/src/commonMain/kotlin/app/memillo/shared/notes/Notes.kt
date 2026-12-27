// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.notes

import app.memillo.shared.api.MemilloApi
import app.memillo.shared.api.MemilloException
import app.memillo.shared.lists.Line
import app.memillo.shared.lists.arrange
import app.memillo.shared.lists.between
import app.memillo.shared.model.Change
import app.memillo.shared.model.Fields
import app.memillo.shared.model.Kind
import app.memillo.shared.model.Label
import app.memillo.shared.model.Member
import app.memillo.shared.model.Note
import app.memillo.shared.model.Reminder
import app.memillo.shared.model.Rows
import app.memillo.shared.model.Version
import app.memillo.shared.sync.State
import app.memillo.shared.sync.Sync
import app.memillo.shared.sync.newId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.StateFlow

/** The colors an app offers; "" is none. */
val noteColors = listOf("", "red", "orange", "yellow", "green", "teal", "blue", "purple", "pink", "brown", "gray")

/** What the server takes, in bytes. */
object Limits {
    const val NAME = 1_000
    const val ITEM = 20_000
    const val TEXT = 2 shl 20
}

/** The start of the text that fits in so many bytes. */
internal fun String.fit(bytes: Int): String {
    if (length * 3 <= bytes || encodeToByteArray().size <= bytes) return this
    var size = 0
    for ((i, c) in withIndex()) {
        size += if (c < '\u0080') 1 else if (c < '\u0800' || c.isSurrogate()) 2 else 3
        if (size > bytes) return substring(0, if (c.isLowSurrogate()) i - 1 else i)
    }
    return this
}

/** Takes back what was just done. */
class Undo internal constructor(private val back: () -> Unit) {
    fun undo() = back()
}

/** Collects changes that belong together, so that they're saved and sent together. */
internal class Edits(private val sync: Sync) {
    val list = mutableListOf<Change>()

    fun put(type: String, row: String, set: Fields, base: String? = null) {
        list += sync.change(type, row, set, base)
    }
}

internal fun Sync.edit(what: Edits.() -> Unit) = edit(Edits(this).apply(what).list)

/** Where the home screen is. */
sealed interface Place {
    data object Home : Place
    data object Archive : Place
    data object Trash : Place

    /** Those with a reminder, the next first. */
    data object Reminders : Place

    /** Those with a label, or one under it: House also shows House/Garden. */
    data class Labeled(val label: String) : Place
}

data class Shelf(val pinned: List<Card>, val others: List<Card>)

/** A note on the home screen. */
class Card internal constructor(val note: Note, private val state: State) {
    private val rows get() = state.rows
    val member: Member get() = rows.member(note.id)
    val labels: List<Label> by lazy { member.labels.mapNotNull(rows::label) }
    val open: List<Line.Entry> by lazy { arrange(rows.items(note.id), rows.sections(note.id)).filterIsInstance<Line.Entry>() }
    val checked: Int by lazy { rows.items(note.id).count { it.checked } }

    /** Who else has it: the owner first, if that's someone else. */
    val others: List<String> get() = (listOf(note.owner) + note.members) - state.user
    val reminder: Reminder? get() = rows.reminders(note.id).firstOrNull()
}

/** Reading and changing notes. Changes show in [state] at once, and are sent when they can be. */
class Notes internal constructor(private val sync: Sync, private val api: MemilloApi) {
    val state: StateFlow<State> get() = sync.state
    private val rows: Rows get() = sync.state.value.rows

    /** The cards of a place; or with a [query], every note that has all its words, but for the trash. */
    fun shelf(state: State, place: Place, query: String = ""): Shelf {
        val rows = state.rows
        val words = words(query)
        fun cards(list: List<Note>) = list.map { Card(it, state) }
        val list = when {
            words.isNotEmpty() -> rows.notes.filter { n ->
                n.trashed == 0L && run {
                    val rest by lazy { rows.member(n.id).labels.mapNotNull { rows.label(it)?.name?.let(::fold) } }
                    words.all { w -> w in n.folded || rows.itemRows.of(n.id).any { w in it.folded } || rest.any { w in it } }
                }
            }
            place == Place.Trash -> rows.notes.filter { it.trashed != 0L }
            place == Place.Reminders -> {
                val next = rows.notes.filter { it.trashed == 0L }.mapNotNull { n -> rows.reminders(n.id).firstOrNull()?.let { n to it.time } }
                return Shelf(emptyList(), cards(next.sortedBy { it.second }.map { it.first }))
            }
            place is Place.Labeled -> {
                val name = rows.label(place.label)?.name
                val labels = rows.labels.filter { it.id == place.label || name != null && it.name.startsWith("$name/") }.mapTo(HashSet()) { it.id }
                rows.notes.filter { n -> n.trashed == 0L && rows.member(n.id).labels.any { it in labels } }
            }
            else -> rows.notes.filter { it.trashed == 0L && rows.member(it.id).archived == (place == Place.Archive) }
        }.sortedWith(compareByDescending<Note> { it.changed }.thenBy { it.id })
        if (words.isNotEmpty() || place == Place.Trash) return Shelf(emptyList(), cards(list))
        val (pinned, others) = list.partition { rows.member(it.id).pinned }
        return Shelf(cards(pinned), cards(others))
    }

    /** Makes a note, and returns its id. */
    fun create(kind: Kind, label: String = ""): String {
        val id = newId()
        sync.edit {
            put("note", id, Fields(kind = kind))
            if (label != "") put("member", id, Fields(labels = mapOf(label to true)))
        }
        return id
    }

    /** Deletes a note that was just made if nothing was put in it; true if so. */
    fun dropIfEmpty(id: String): Boolean {
        val n = rows.note(id) ?: return false
        if (n.title != "" || n.body != "" || n.members.isNotEmpty() || rows.items(id).isNotEmpty() || rows.sections(id).isNotEmpty()) return false
        sync.edit { put("note", id, Fields(deleted = true)) }
        return true
    }

    private fun member(id: String, set: Fields) = sync.edit { put("member", id, set) }
    private fun note(id: String, set: Fields) = sync.edit { put("note", id, set) }

    fun pin(id: String, on: Boolean) = member(id, Fields(pinned = on))
    fun color(id: String, color: String) = member(id, Fields(color = color))

    fun archive(id: String, on: Boolean): Undo {
        member(id, Fields(archived = on))
        return Undo { member(id, Fields(archived = !on)) }
    }

    fun isOwner(id: String): Boolean = rows.note(id)?.owner == sync.state.value.user

    /** Only the owner can. */
    fun trash(id: String): Undo {
        note(id, Fields(trashed = true))
        return Undo { restore(id) }
    }

    fun restore(id: String) = note(id, Fields(trashed = false))

    /** For good. Only the owner can. */
    fun delete(id: String) = note(id, Fields(deleted = true))

    fun emptyTrash() = sync.edit {
        for (n in rows.notes) if (n.trashed != 0L && isOwner(n.id)) put("note", n.id, Fields(deleted = true))
    }

    // --- Labels ---

    /** Puts a label on, or takes it off. */
    fun label(id: String, label: String, on: Boolean) = member(id, Fields(labels = mapOf(label to on)))

    /** Makes a label if there's none of that name, and returns its id. */
    fun newLabel(name: String): String {
        val wanted = name.trim().fit(Limits.NAME)
        rows.labels.firstOrNull { it.name.equals(wanted, ignoreCase = true) }?.let { return it.id }
        val id = newId()
        sync.edit { put("label", id, Fields(name = wanted)) }
        return id
    }

    fun renameLabel(label: String, name: String) = sync.edit { put("label", label, Fields(name = name.trim().fit(Limits.NAME))) }
    fun deleteLabel(label: String) = sync.edit { put("label", label, Fields(deleted = true)) }

    // --- Sharing ---

    /** Only the owner can. A name the server doesn't know comes back as a [app.memillo.shared.sync.Notice]. */
    fun share(id: String, user: String) = sync.edit { put("share", id, Fields(user = user.trim(), member = true)) }
    fun unshare(id: String, user: String) = sync.edit { put("share", id, Fields(user = user, member = false)) }

    /** Gives up someone else's note. */
    fun leave(id: String) = unshare(id, sync.state.value.user)

    // --- Text ---

    /** For a screen where a note's text is typed. */
    fun editor(id: String, field: Editor.Field): Editor = Editor(sync, id, field)

    /** Changes the text at once, as when a checkbox in it is tapped. False if it's too long. */
    fun setText(id: String, text: String): Boolean {
        val now = rows.note(id)?.body ?: return false
        if (text.fit(Limits.TEXT) != text) return false
        if (text != now) sync.type(id, body = text, from = now)
        return true
    }

    /** Earlier texts, the newest first. They are on the server only. */
    @Throws(MemilloException::class, CancellationException::class)
    suspend fun versions(id: String): List<Version> = api.versions(id)

    fun bringBack(id: String, version: Version) {
        val now = rows.note(id)?.body ?: return
        sync.edit { put("note", id, Fields(title = version.title, body = version.body), base = now) }
    }

    /** Turns a note into a list: each line becomes an item, each heading a section. */
    fun toList(id: String) {
        val body = rows.note(id)?.body ?: return
        sync.edit {
            put("note", id, Fields(kind = Kind.List, body = ""), base = body)
            var position = rows.items(id).lastOrNull()?.position ?: ""
            var sectionAt = rows.sections(id).lastOrNull()?.position ?: ""
            var section = ""
            var parent = ""
            for (line in body.split('\n')) {
                if (line.isBlank()) continue
                val heading = app.memillo.shared.content.Parser.heading(line)?.second
                if (heading != null && heading != "" && heading.fit(Limits.NAME) == heading) {
                    section = newId()
                    parent = ""
                    sectionAt = between(sectionAt, "")
                    put("section", section, Fields(note = id, name = heading, position = sectionAt))
                    continue
                }
                val at = app.memillo.shared.content.Parser.item(line)
                val task = app.memillo.shared.content.Parser.task(at?.text ?: line.trim())
                val under = if (line[0].isWhitespace()) parent else ""
                val text = (task?.second ?: at?.text).orEmpty().ifEmpty { line.trim() }
                var first = ""
                for (part in text.inParts(Limits.ITEM)) {
                    val item = newId()
                    if (first == "") first = item
                    position = between(position, "")
                    put("item", item, Fields(note = id, text = part, checked = task?.first == true, parent = under,
                        section = if (under == "") section else "", position = position))
                }
                if (under == "") parent = first
            }
        }
    }

    /** Turns a list into a note with checkboxes. */
    fun toText(id: String) {
        val body = rows.note(id)?.body ?: return
        val items = rows.items(id)
        val sections = rows.sections(id)
        val out = if (body == "") mutableListOf() else mutableListOf(body, "")
        fun add(section: String) {
            for (i in items) if (i.parent == "" && i.section == section) for (x in listOf(i) + items.filter { it.parent == i.id }) {
                val indent = if (x.parent == "") "" else "    "
                out += "$indent- [${if (x.checked) 'x' else ' '}] ${x.text.replace('\n', ' ')}${if (x.due == "") "" else " (due ${x.due})"}"
            }
        }
        add("")
        for (s in sections) {
            if (out.isNotEmpty()) out += ""
            out += listOf("## ${s.name}", "")
            add(s.id)
        }
        sync.edit {
            put("note", id, Fields(kind = Kind.Text, body = out.joinToString("\n")), base = body)
            for (i in items) put("item", i.id, Fields(deleted = true))
            for (s in sections) put("section", s.id, Fields(deleted = true))
        }
    }
}

/** The text in pieces of so many bytes at most; nothing is left out. */
internal fun String.inParts(bytes: Int): List<String> = buildList {
    var rest = this@inParts
    while (true) {
        val part = rest.fit(bytes)
        add(part)
        if (part.length == rest.length) break
        rest = rest.substring(part.length)
    }
}
