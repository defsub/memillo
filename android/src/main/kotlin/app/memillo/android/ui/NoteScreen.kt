// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Segment
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.outlined.NotificationAdd
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.memillo.android.R
import app.memillo.shared.Core
import app.memillo.shared.content.parseMarkdown
import app.memillo.shared.content.tick
import app.memillo.shared.model.Kind
import app.memillo.shared.model.Note
import app.memillo.shared.sync.State

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteScreen(model: AppModel, core: Core, state: State, id: String) {
    // Nothing while it's animated away after it was deleted.
    val note = state.rows.note(id) ?: return
    val paper = Tint.paper(state.rows.member(id).color)
    val view = LocalView.current
    DisposableEffect(model.shopping) {
        view.keepScreenOn = model.shopping
        onDispose { view.keepScreenOn = false }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                { if (model.shopping) Text(note.title.ifEmpty { stringResource(R.string.untitled) }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton({ if (model.shopping) model.shop(false) else model.show(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = { if (model.shopping) TextButton({ model.shop(false) }) { Text(stringResource(R.string.done_shopping)) } else Tools(model, core, state, note) },
                colors = TopAppBarDefaults.topAppBarColors(paper, paper),
            )
        },
        containerColor = paper,
    ) { padding ->
        Box(Modifier.padding(padding)) {
            if (note.kind == Kind.List) {
                ListPage(model, core, state, note)
            } else if (model.editing && note.trashed == 0L) {
                val focus = remember { FocusRequester() }
                TextEditing(model, core, id, focus) {
                    TitleField(model, core, id, true, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { focus.requestFocus() }
                }
                LaunchedEffect(id) { if (!model.isNew(id)) focus.requestFocus() }
            } else {
                Reading(model, core, state, note)
            }
        }
    }
    model.panel?.let { PanelView(model, core, state, note, it) }
}

@Composable
private fun Reading(model: AppModel, core: Core, state: State, note: Note) {
    val live = note.trashed == 0L
    Column(
        // Also below a short text, a tap begins editing.
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, live, stringResource(R.string.edit)) { model.edit(true) }
            .verticalScroll(rememberScrollState()).padding(16.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        TitleField(model, core, note.id, live) { model.edit(true) }
        SelectionContainer { NoteText(note, if (live) core else null) }
        Foot(note, state)
    }
}

/** The note's Markdown; its checkboxes can be tapped if there's a [core]. */
@Composable
fun NoteText(note: Note, core: Core?) {
    val blocks = remember(note.body) { parseMarkdown(note.body) }
    Blocks(blocks, tick = core?.let { { box -> it.notes.setText(note.id, tick(note.body, box.line, !box.checked)) } })
}

@Composable
fun Foot(note: Note, state: State) {
    val others = (listOf(note.owner) + note.members) - state.user
    val parts = listOfNotNull(
        if (note.changed > 0) stringResource(R.string.changed, LocalContext.current.words(note.changed)) else null,
        if (others.isNotEmpty()) stringResource(R.string.shared_with, others.joinToString(", ")) else null,
    )
    Text(parts.joinToString(", "), Modifier.fillMaxWidth().padding(vertical = 12.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Tools(model: AppModel, core: Core, state: State, note: Note) {
    val id = note.id
    if (note.trashed != 0L) return
    if (note.kind == Kind.List) IconButton({ model.shop(true) }) { Icon(Icons.Filled.ShoppingCart, stringResource(R.string.shopping)) }
    else if (model.editing) TextButton({ model.edit(false) }) { Text(stringResource(R.string.done)) }
    else IconButton({ model.edit(true) }) { Icon(Icons.Filled.Edit, stringResource(R.string.edit)) }
    val reminded = core.reminders.of(state, id) != null
    IconButton({ model.panel = Panel.Remind("") }) { Icon(if (reminded) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationAdd, stringResource(R.string.remind_me)) }
    IconButton({ model.panel = Panel.Share }) { Icon(if (note.members.isEmpty()) Icons.Outlined.PersonAdd else Icons.Filled.People, stringResource(R.string.share)) }
    Menu(stringResource(R.string.more)) { shut ->
        NoteChoices(model, core, state, id, shut)
        HorizontalDivider()
        Choice(R.string.labels, Icons.AutoMirrored.Filled.Label, shut) { model.panel = Panel.Labels }
        if (note.kind == Kind.List) {
            Choice(R.string.add_section, Icons.Filled.Segment, shut) { model.panel = Panel.NewSection }
            Choice(if (note.body == "") R.string.add_text else R.string.edit_text, Icons.AutoMirrored.Filled.Notes, shut) { model.panel = Panel.Text }
            Choice(R.string.to_note, Icons.AutoMirrored.Filled.Notes, shut) { core.notes.toText(id) }
        } else {
            Choice(R.string.to_list, Icons.Filled.Checklist, shut) {
                model.edit(false)
                core.notes.toList(id)
            }
        }
        Choice(R.string.versions, Icons.Filled.History, shut) { model.panel = Panel.Versions }
    }
}
