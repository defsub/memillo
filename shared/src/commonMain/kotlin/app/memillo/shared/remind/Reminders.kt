// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.remind

import app.memillo.shared.model.Fields
import app.memillo.shared.model.Reminder
import app.memillo.shared.notes.edit
import app.memillo.shared.sync.State
import app.memillo.shared.sync.Sync
import app.memillo.shared.sync.newId

/** A reminder as a notification shows it. */
data class Alarm(val id: String, val note: String, val time: Long, val title: String, val text: String)

/** Which reminders there are. Each app has its platform show them, also when the app isn't running. */
class Reminders internal constructor(private val sync: Sync, private val now: () -> Long) {
    /** The next reminders to schedule, the nearest first. Apple keeps no more than 64. */
    fun next(state: State, most: Int = 64): List<Alarm> = alarms(state).filter { it.time > now() }.take(most)

    /** Those whose time has come and that nobody has dealt with, the oldest first. */
    fun due(state: State): List<Alarm> = alarms(state).filter { it.time <= now() }

    private fun alarms(state: State): List<Alarm> = state.rows.reminderRows.rows.values.asSequence()
        .filter { !it.done && !it.deleted }
        .mapNotNull { r -> alarm(state, r) }
        .sortedWith(compareBy({ it.time }, { it.id })).toList()

    private fun alarm(state: State, r: Reminder): Alarm? {
        val note = state.rows.note(r.note)?.takeIf { it.trashed == 0L } ?: return null
        val item = if (r.item == "") null else state.rows.item(r.item)?.takeIf { !it.deleted && !it.checked } ?: return null
        return Alarm(r.id, r.note, r.time, item?.text ?: note.title, if (item != null) note.title else "")
    }

    /** The reminder of a note, or of an [item] in it. */
    fun of(state: State, note: String, item: String = ""): Reminder? = state.rows.reminders(note).firstOrNull { it.item == item }

    /** Sets the reminder of a note or an item, or moves the one there is. */
    fun set(note: String, item: String, time: Long) = sync.edit {
        val old = of(sync.state.value, note, item)
        if (old != null) put("reminder", old.id, Fields(time = time)) else put("reminder", newId(), Fields(note = note, item = item, time = time))
    }

    fun done(id: String) = sync.edit { put("reminder", id, Fields(done = true)) }
    fun snooze(id: String, minutes: Int = 60) = sync.edit { put("reminder", id, Fields(time = now() + minutes * 60_000L)) }
    fun remove(id: String) = sync.edit { put("reminder", id, Fields(deleted = true)) }
}
