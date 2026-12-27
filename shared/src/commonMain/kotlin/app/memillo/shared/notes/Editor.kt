// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.notes

import app.memillo.shared.model.Note
import app.memillo.shared.sync.State
import app.memillo.shared.sync.Sync

/**
 * A note's title or text while someone types it. The app gives it each new text with [typed], and calls
 * [incoming] when the state changes, to show what others wrote. Not for use from several threads.
 */
class Editor internal constructor(private val sync: Sync, private val id: String, private val field: Field) {
    enum class Field { Title, Text }

    /** The text that both the box and the core have had: edits are made to that. */
    private var shown = sync.state.value.rows.note(id)?.let(::text).orEmpty()

    /** What to put in the box at first. */
    val start: String = shown

    private fun text(n: Note) = if (field == Field.Title) n.title else n.body

    /** Saves what's in the box. False if it's too long to be saved. */
    fun typed(text: String): Boolean {
        if (text == shown) return true
        if (text.fit(if (field == Field.Title) Limits.NAME else Limits.TEXT) != text) return false
        if (field == Field.Title) sync.type(id, title = text) else sync.type(id, body = text, from = shown)
        shown = text
        return true
    }

    /** A text for the box, and where its selection goes. */
    data class Shown(val text: String, val start: Int, val end: Int)

    /**
     * What the box should show now, if others changed the text; null to leave it. Don't call it while an
     * input method composes a word. [box], [start] and [end] are the box's text and selection.
     */
    fun incoming(state: State, box: String, start: Int, end: Int): Shown? {
        val now = state.rows.note(id)?.let(::text) ?: return null
        if (now == shown || box != shown) return null
        val old = shown
        shown = now
        return Shown(now, moved(old, now, start.coerceIn(0, old.length)), moved(old, now, end.coerceIn(0, old.length)))
    }
}
