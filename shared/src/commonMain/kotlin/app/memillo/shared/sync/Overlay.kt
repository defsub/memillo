// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.sync

import app.memillo.shared.model.Change
import app.memillo.shared.model.Changes
import app.memillo.shared.model.Item
import app.memillo.shared.model.Label
import app.memillo.shared.model.Member
import app.memillo.shared.model.Note
import app.memillo.shared.model.Reminder
import app.memillo.shared.model.Rows
import app.memillo.shared.model.Section

/** The rows with an unsent [change] on top: what the server will do with it, as far as can be known. */
internal fun Rows.with(change: Change, user: String): Rows {
    val (_, type, row, time, _, set) = change
    return when (type) {
        "note" -> {
            val had = noteRows[row]
            if (set.deleted == true) return drop(row)
            if (had == null && set.kind == null) return this
            val note = had ?: Note(row, owner = user, created = time, changed = time)
            val edited = set.kind != null || set.title != null || set.body != null
            copy(
                notes = noteRows + (row to note.copy(
                    kind = set.kind ?: note.kind,
                    title = set.title ?: note.title,
                    body = set.body ?: note.body,
                    changed = if (edited) maxOf(note.changed, time) else note.changed,
                    trashed = set.trashed?.let { if (it) time else 0 } ?: note.trashed,
                )),
                members = if (had == null) memberRows + (row to Member(row)) else memberRows,
            )
        }

        "item" -> {
            val item = itemRows[row] ?: Item(row, set.note ?: return this, created = time)
            if (item.note !in noteRows) return this
            touch(item.note, time).copy(items = itemRows.with { all ->
                all[row] = item.copy(
                    parent = set.parent ?: item.parent,
                    section = set.section ?: item.section,
                    text = set.text ?: item.text,
                    checked = set.checked ?: item.checked,
                    position = set.position ?: item.position,
                    due = set.due ?: item.due,
                    deleted = set.deleted ?: item.deleted,
                )
                if (set.deleted == true) {
                    for (i in itemRows.of(item.note)) if (i.parent == row) all[i.id] = i.copy(parent = "")
                }
            })
        }

        "section" -> {
            val section = sectionRows[row] ?: Section(row, set.note ?: return this)
            if (section.note !in noteRows) return this
            val changed = touch(section.note, time).copy(sections = sectionRows.with { all ->
                all[row] = section.copy(
                    name = set.name ?: section.name,
                    position = set.position ?: section.position,
                    deleted = set.deleted ?: section.deleted,
                )
            })
            if (set.deleted != true) return changed
            changed.copy(items = itemRows.with { all ->
                for (i in itemRows.rows.values) if (i.section == row) all[i.id] = i.copy(section = "")
            })
        }

        "member" -> {
            val member = memberRows[row] ?: return this
            val (on, off) = set.labels.orEmpty().entries.partition { it.value }
            copy(members = memberRows + (row to member.copy(
                pinned = set.pinned ?: member.pinned,
                color = set.color ?: member.color,
                archived = set.archived ?: member.archived,
                labels = (member.labels + on.map { it.key }).distinct() - off.map { it.key }.toSet(),
            )))
        }

        "share" -> {
            val note = noteRows[row] ?: return this
            val who = set.user ?: return this
            if (set.member != true && who == user && note.owner != user) return drop(row)
            val others = note.members - who
            copy(notes = noteRows + (row to note.copy(members = if (set.member == true) (others + who).sorted() else others)))
        }

        "label" -> {
            val label = labelRows[row] ?: Label(row, set.name ?: return this)
            val changed = copy(labels = labelRows + (row to label.copy(
                name = set.name ?: label.name,
                deleted = set.deleted ?: label.deleted,
            )))
            if (set.deleted != true) return changed
            changed.copy(members = memberRows.mapValues { (_, m) -> if (row in m.labels) m.copy(labels = m.labels - row) else m })
        }

        "reminder" -> {
            val reminder = reminderRows[row] ?: Reminder(row, set.note ?: return this)
            if (reminder.note !in noteRows) return this
            copy(reminders = reminderRows.with { all ->
                all[row] = reminder.copy(
                    item = set.item ?: reminder.item,
                    time = set.time ?: reminder.time,
                    done = set.done ?: reminder.done,
                    deleted = set.deleted ?: reminder.deleted,
                )
            })
        }

        else -> this
    }
}

private fun Rows.touch(note: String, time: Long): Rows {
    val n = noteRows[note] ?: return this
    return if (n.changed >= time) this else copy(notes = noteRows + (note to n.copy(changed = time)))
}

/** The server's rows with what it says has changed. */
internal fun Rows.with(changes: Changes): Rows {
    val from = if (changes.reset) Rows() else this
    return from.copy(
        notes = from.noteRows + changes.notes.associateBy { it.id },
        members = from.memberRows + changes.members.associateBy { it.note },
        labels = from.labelRows + changes.labels.associateBy { it.id },
        items = if (changes.items.isEmpty()) from.itemRows else from.itemRows.with { all -> changes.items.associateByTo(all) { it.id } },
        sections = if (changes.sections.isEmpty()) from.sectionRows else from.sectionRows.with { all -> changes.sections.associateByTo(all) { it.id } },
        reminders = if (changes.reminders.isEmpty()) from.reminderRows else from.reminderRows.with { all -> changes.reminders.associateByTo(all) { it.id } },
    ).let { changes.gone.fold(it) { rows, note -> rows.drop(note) } }
}
