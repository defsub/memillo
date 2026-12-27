// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.memillo.android.R
import app.memillo.android.memillo
import app.memillo.shared.Core
import app.memillo.shared.api.MemilloException
import app.memillo.shared.model.Item
import app.memillo.shared.model.Kind
import app.memillo.shared.notes.Place
import app.memillo.shared.notes.Undo
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** What a note, or a line of it, is asked for. */
sealed interface Panel {
    data object Color : Panel
    data object Labels : Panel
    data object Share : Panel
    data object Versions : Panel
    data object Text : Panel
    data object NewSection : Panel
    data class OfItem(val id: String) : Panel
    data class OfSection(val id: String) : Panel

    /** [item] is empty for the whole note. */
    data class Remind(val item: String) : Panel
}

/** Something to tell at the bottom of the screen, with what its button does. */
class Message(val text: String, val button: String? = null, val action: () -> Unit = {})

/** What's open, and what the screens do with the core. */
class AppModel(app: Application, private val kept: SavedStateHandle) : AndroidViewModel(app) {
    private val context: Context get() = getApplication()

    var core: Core? by mutableStateOf(null)
        private set
    var place: Place by mutableStateOf(placeOf(kept["place"]))
        private set
    var note: String? by mutableStateOf(kept["note"])
        private set
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var settings by mutableStateOf(false)
    var signingIn by mutableStateOf(false)
    var panel: Panel? by mutableStateOf(null)

    /** Only a text is edited; a list always can be. */
    var editing by mutableStateOf(kept["editing"] ?: false)
        private set
    var shopping by mutableStateOf(kept["shopping"] ?: false)
        private set

    /** Notes to delete for good, if the user says yes. */
    var askToDelete: List<String> by mutableStateOf(emptyList())

    /** Counts the reminders set here, to ask for the permission to ring. */
    var remindersSet by mutableStateOf(0)
        private set

    /** A note that was just made: if it stays empty, it goes. */
    private var made: String? = null

    val messages = MutableSharedFlow<Message>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    init {
        viewModelScope.launch { core = runCatching { context.memillo.core() }.getOrNull() }
    }

    // --- Going around ---

    fun show(id: String?) {
        if (id == note) return
        leaveNote()
        note = id
        kept["note"] = id
    }

    /** From a notification or a widget, maybe before the notes are read. */
    fun openLater(id: String) {
        viewModelScope.launch {
            val core = runCatching { context.memillo.core() }.getOrNull() ?: return@launch
            settings = false
            if (core.sync.state.value.rows.note(id) != null) show(id)
        }
    }

    fun leaveNote() {
        made?.let { if (it == note) core?.notes?.dropIfEmpty(it) }
        made = null
        note = null
        panel = null
        kept["note"] = null
        edit(false)
        shop(false)
    }

    fun edit(on: Boolean) {
        editing = on
        kept["editing"] = on
    }

    fun shop(on: Boolean) {
        shopping = on
        kept["shopping"] = on
    }

    fun go(to: Place) {
        endSearch()
        place = to
        kept["place"] = when (to) {
            Place.Home -> "home"
            Place.Archive -> "archive"
            Place.Trash -> "trash"
            Place.Reminders -> "reminders"
            is Place.Labeled -> "label:${to.label}"
        }
    }

    fun endSearch() {
        searching = false
        query = ""
    }

    fun isNew(id: String) = made == id

    fun create(kind: Kind) {
        val core = core ?: return
        val label = (place as? Place.Labeled)?.label.orEmpty()
        if (label == "") go(Place.Home) else endSearch()
        val id = core.notes.create(kind, label)
        show(id)
        made = id
        edit(kind == Kind.Text)
    }

    // --- What's done to notes ---

    fun pin(id: String) {
        val core = core ?: return
        core.notes.pin(id, !core.sync.state.value.rows.member(id).pinned)
    }

    fun archive(id: String) {
        val core = core ?: return
        val was = core.sync.state.value.rows.member(id).archived
        val undo = core.notes.archive(id, !was)
        if (!was && note == id) show(null)
        say(context.getString(if (was) R.string.unarchived else R.string.archived), undo)
    }

    /** Someone else's note is left instead. */
    fun trash(id: String) {
        val core = core ?: return
        if (note == id) {
            made = null
            show(null)
        }
        if (core.notes.isOwner(id)) {
            say(context.getString(R.string.trashed), core.notes.trash(id))
        } else {
            core.notes.leave(id)
            say(context.getString(R.string.left))
        }
    }

    fun check(item: Item) {
        val undo = core?.lists?.check(item.id, !item.checked) ?: return
        if (!item.checked) say(context.getString(R.string.checked_item, item.text), undo)
    }

    fun delete(item: Item) {
        val undo = core?.lists?.delete(item.id) ?: return
        say(context.getString(R.string.deleted_item, item.text), undo)
    }

    fun remind(item: String, time: Long) {
        val note = note ?: return
        core?.reminders?.set(note, item, time)
        say(context.getString(R.string.will_remind, context.words(time)))
        remindersSet++
    }

    fun signOut() {
        viewModelScope.launch {
            show(null)
            settings = false
            go(Place.Home)
            core?.account?.signOut()
            context.memillo.tellOthers()
        }
    }

    // --- Messages ---

    fun say(text: String) {
        messages.tryEmit(Message(text))
    }

    fun say(text: String, undo: Undo) {
        messages.tryEmit(Message(text, context.getString(R.string.undo), undo::undo))
    }

    fun say(message: Message) {
        messages.tryEmit(message)
    }

    fun say(e: MemilloException) = say(context.words(e))

    private companion object {
        fun placeOf(name: String?): Place = when {
            name == "archive" -> Place.Archive
            name == "trash" -> Place.Trash
            name == "reminders" -> Place.Reminders
            name != null && name.startsWith("label:") -> Place.Labeled(name.removePrefix("label:"))
            else -> Place.Home
        }
    }
}
