// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.model

import app.memillo.shared.lists.byPosition
import app.memillo.shared.notes.fold
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The server's rows; see docs/design/sync.md. Times are milliseconds since 1970.

@Serializable
enum class Kind {
    @SerialName("text") Text,
    @SerialName("list") List,
}

@Serializable
data class Note(
    val id: String,
    /** A user's name; so are [members], everyone else who has it. */
    val owner: String,
    val members: List<String> = emptyList(),
    val kind: Kind = Kind.Text,
    val title: String = "",
    val body: String = "",
    val created: Long = 0,
    val changed: Long = 0,
    /** When it went to the trash, or 0. */
    val trashed: Long = 0,
    /** The note whose text this one saved, when it couldn't be merged. */
    @SerialName("copy_of") val copyOf: String = "",
) {
    internal val folded: String by lazy { fold(title + "\n" + body) }
}

@Serializable
data class Item(
    override val id: String,
    val note: String,
    val parent: String = "",
    val section: String = "",
    val text: String = "",
    val checked: Boolean = false,
    override val position: String = LAST,
    /** A day, such as 2027-01-31, or empty. */
    val due: String = "",
    val created: Long = 0,
    val deleted: Boolean = false,
) : Placed {
    internal val folded: String by lazy { fold(text.trim()) }
}

@OptIn(ExperimentalObjCName::class)
@ObjCName("ListSection")
@Serializable
data class Section(
    override val id: String,
    val note: String,
    val name: String = "",
    override val position: String = LAST,
    val deleted: Boolean = false,
) : Placed

/** What is this user's own about a note. */
@Serializable
data class Member(
    val note: String,
    val pinned: Boolean = false,
    /** A name such as teal; empty, or one the app doesn't know, is no color. */
    val color: String = "",
    val archived: Boolean = false,
    val labels: List<String> = emptyList(),
)

@OptIn(ExperimentalObjCName::class)
@ObjCName("NoteLabel")
@Serializable
data class Label(val id: String, val name: String = "", val into: String = "", val deleted: Boolean = false)

@Serializable
data class Reminder(
    val id: String,
    val note: String,
    /** Empty if it's for the whole note. */
    val item: String = "",
    val time: Long = 0,
    val done: Boolean = false,
    val deleted: Boolean = false,
)

/** Something ordered by a position; equal ones by id. */
interface Placed {
    val id: String
    val position: String
}

internal const val LAST = "zzzzi"

/** Rows of one kind by id, and those that aren't deleted by note. */
internal class Table<T>(val rows: Map<String, T> = emptyMap(), private val note: (T) -> String, private val live: (T) -> Boolean) {
    private val byNote by lazy { rows.values.filter(live).groupBy(note) }

    operator fun get(id: String): T? = rows[id]
    fun of(note: String): List<T> = byNote[note].orEmpty()
    fun with(change: (MutableMap<String, T>) -> Unit): Table<T> = Table(HashMap(rows).also(change), note, live)
}

/** Everything this user has. It never changes: an edit makes another. */
class Rows internal constructor(
    internal val noteRows: Map<String, Note> = emptyMap(),
    internal val memberRows: Map<String, Member> = emptyMap(),
    internal val labelRows: Map<String, Label> = emptyMap(),
    internal val itemRows: Table<Item> = Table(note = Item::note) { !it.deleted },
    internal val sectionRows: Table<Section> = Table(note = Section::note) { !it.deleted },
    internal val reminderRows: Table<Reminder> = Table(note = Reminder::note) { !it.deleted },
) {
    /** Labels by name. */
    val labels: List<Label> by lazy {
        labelRows.values.filter { !it.deleted }.sortedWith(compareBy({ fold(it.name) }, { it.name }, { it.id }))
    }

    val notes: Collection<Note> get() = noteRows.values
    fun note(id: String): Note? = noteRows[id]
    fun member(note: String): Member = memberRows[note] ?: Member(note)
    fun item(id: String): Item? = itemRows[id]
    fun label(id: String): Label? = labelRows[id]?.takeIf { !it.deleted }
    fun items(note: String): List<Item> = itemRows.of(note).sortedWith(byPosition)
    fun sections(note: String): List<Section> = sectionRows.of(note).sortedWith(byPosition)
    fun reminders(note: String): List<Reminder> = reminderRows.of(note).filter { !it.done }.sortedBy { it.time }

    internal fun copy(
        notes: Map<String, Note> = noteRows,
        members: Map<String, Member> = memberRows,
        labels: Map<String, Label> = labelRows,
        items: Table<Item> = itemRows,
        sections: Table<Section> = sectionRows,
        reminders: Table<Reminder> = reminderRows,
    ) = Rows(notes, members, labels, items, sections, reminders)

    /** Without a note and all that's in it. */
    internal fun drop(note: String): Rows {
        fun <T> Table<T>.without(of: (T) -> String) =
            if (rows.values.any { of(it) == note }) with { all -> all.values.removeAll { of(it) == note } } else this
        return copy(
            notes = noteRows - note,
            members = memberRows - note,
            items = itemRows.without(Item::note),
            sections = sectionRows.without(Section::note),
            reminders = reminderRows.without(Reminder::note),
        )
    }
}
