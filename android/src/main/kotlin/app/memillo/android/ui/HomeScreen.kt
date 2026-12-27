// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.memillo.android.R
import app.memillo.shared.Core
import app.memillo.shared.Session
import app.memillo.shared.api.MemilloException
import app.memillo.shared.content.plainText
import app.memillo.shared.model.Kind
import app.memillo.shared.model.Label
import app.memillo.shared.notes.Card
import app.memillo.shared.notes.Place
import app.memillo.shared.sync.Notice
import app.memillo.shared.sync.State
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: AppModel, core: Core, state: State) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    BackHandler(drawer.isOpen || model.searching || model.place != Place.Home) {
        when {
            drawer.isOpen -> scope.launch { drawer.close() }
            model.searching -> model.endSearch()
            else -> model.go(Place.Home)
        }
    }
    ModalNavigationDrawer({
        Places(model, core, state) { scope.launch { drawer.close() } }
    }, drawerState = drawer) {
        Scaffold(
            topBar = { HomeBar(model, core, state) { scope.launch { drawer.open() } } },
            floatingActionButton = {
                if (model.place != Place.Trash) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallFloatingActionButton({ model.create(Kind.Text) }) { Icon(Icons.AutoMirrored.Filled.NoteAdd, stringResource(R.string.new_note)) }
                    ExtendedFloatingActionButton({ Text(stringResource(R.string.new_list)) }, { Icon(Icons.Filled.Checklist, null) }, { model.create(Kind.List) })
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) { padding -> Shelf(model, core, state, padding) }
    }
}

@Composable
private fun placeName(place: Place, state: State): String = when (place) {
    Place.Home -> stringResource(R.string.notes)
    Place.Archive -> stringResource(R.string.archive)
    Place.Trash -> stringResource(R.string.trash)
    Place.Reminders -> stringResource(R.string.reminders)
    is Place.Labeled -> state.rows.label(place.label)?.name ?: stringResource(R.string.deleted_label)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeBar(model: AppModel, core: Core, state: State, openDrawer: () -> Unit) {
    val settings by core.settings.settings.collectAsStateWithLifecycle()
    TopAppBar(
        title = {
            if (model.searching) {
                val focus = remember { FocusRequester() }
                OutlinedTextField(
                    model.query, { model.query = it }, Modifier.fillMaxWidth().padding(end = 8.dp).focusRequester(focus),
                    placeholder = { Text(stringResource(R.string.search_all)) }, singleLine = true, shape = RoundedCornerShape(50),
                    textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            } else {
                Text(placeName(model.place, state), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        navigationIcon = {
            if (model.searching) IconButton(model::endSearch) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            else IconButton(openDrawer) { Icon(Icons.Filled.Menu, stringResource(R.string.places)) }
        },
        actions = {
            if (!model.searching) {
                IconButton({ model.searching = true }) { Icon(Icons.Filled.Search, stringResource(R.string.search)) }
                val mine = if (model.place == Place.Trash) state.rows.notes.filter { it.trashed != 0L && it.owner == state.user }.map { it.id } else emptyList()
                if (mine.isNotEmpty()) TextButton({ model.askToDelete = mine }) { Text(stringResource(R.string.empty_trash)) }
                else IconButton({ core.settings.update { it.copy(grid = !it.grid) } }) {
                    if (settings.grid) Icon(Icons.Filled.ViewAgenda, stringResource(R.string.show_list)) else Icon(Icons.Filled.GridView, stringResource(R.string.show_grid))
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(MaterialTheme.colorScheme.surfaceContainer),
    )
}

@Composable
private fun Places(model: AppModel, core: Core, state: State, close: () -> Unit) {
    var renaming by remember { mutableStateOf<Label?>(null) }
    var deleting by remember { mutableStateOf<Label?>(null) }
    ModalDrawerSheet {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
            Text(stringResource(R.string.app_name), Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            @Composable
            fun place(to: Place, icon: ImageVector, badge: @Composable (() -> Unit)? = null) = NavigationDrawerItem(
                { Text(placeName(to, state)) }, model.place == to,
                {
                    model.go(to)
                    close()
                },
                icon = { Icon(icon, null) }, badge = badge,
            )
            place(Place.Home, Icons.Filled.GridView)
            place(Place.Reminders, Icons.Filled.Notifications)
            place(Place.Archive, Icons.Filled.Archive)
            place(Place.Trash, Icons.Filled.Delete)
            if (state.rows.labels.isNotEmpty()) Heading(stringResource(R.string.labels), Modifier.padding(16.dp))
            for (label in state.rows.labels) place(Place.Labeled(label.id), Icons.AutoMirrored.Filled.Label) {
                Menu(stringResource(R.string.change_label, label.name)) { shut ->
                    Choice(R.string.rename, Icons.Filled.Edit, shut) { renaming = label }
                    Choice(R.string.delete, Icons.Filled.Delete, shut) { deleting = label }
                }
            }
            Spacer(Modifier.height(12.dp))
            SyncLine(core, state)
            NavigationDrawerItem({ Text(stringResource(R.string.settings)) }, false, {
                model.settings = true
                close()
            }, icon = { Icon(Icons.Filled.Settings, null) })
        }
    }
    renaming?.let { label ->
        NameDialog(stringResource(R.string.rename_label), label.name, stringResource(R.string.name), { renaming = null }) { core.notes.renameLabel(label.id, it) }
    }
    deleting?.let { label ->
        AlertDialog(
            { deleting = null },
            title = { Text(stringResource(R.string.delete_label, label.name)) },
            text = { Text(stringResource(R.string.delete_label_text)) },
            confirmButton = {
                TextButton({
                    core.notes.deleteLabel(label.id)
                    if (model.place == Place.Labeled(label.id)) model.go(Place.Home)
                    deleting = null
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** How it's going with the server, if that's worth a mention. */
@Composable
fun SyncLine(core: Core, state: State) {
    val status by core.sync.status.collectAsStateWithLifecycle()
    val session by core.account.session.collectAsStateWithLifecycle()
    if (status.unsaved) IconText(Icons.Filled.Warning, stringResource(R.string.unsaved), MaterialTheme.colorScheme.error, Modifier.padding(8.dp))
    else if (status.offline && session == Session.Open) IconText(
        Icons.Filled.CloudOff,
        if (state.unsent == 0) stringResource(R.string.offline) else stringResource(R.string.offline_unsent, state.unsent),
        MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(8.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Shelf(model: AppModel, core: Core, state: State, padding: PaddingValues) {
    val settings by core.settings.settings.collectAsStateWithLifecycle()
    val status by core.sync.status.collectAsStateWithLifecycle()
    val shelf = remember(state, model.place, model.query) { core.notes.shelf(state, model.place, model.query) }
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Another place, or a search, begins at its top.
    val grid = androidx.compose.runtime.key(model.place, model.query != "") { rememberLazyStaggeredGridState() }
    PullToRefreshBox(refreshing, {
        refreshing = true
        scope.launch {
            try {
                core.sync.refresh()
            } catch (e: MemilloException) {
                model.say(e)
            } finally {
                refreshing = false
            }
        }
    }, Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        LazyVerticalStaggeredGrid(
            if (settings.grid) StaggeredGridCells.Adaptive(164.dp) else StaggeredGridCells.Fixed(1), Modifier.fillMaxSize(), grid,
            // The last card can be scrolled to over the buttons.
            PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = padding.calculateBottomPadding() + 148.dp),
            verticalItemSpacing = 8.dp, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            wide("bars") { Bars(model, core, state) }
            if (!state.loaded && state.unsent == 0) wide("loading") {
                Column(Modifier.fillMaxWidth().padding(top = 96.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    val problem = status.problem
                    Text(if (status.offline && problem != null) context.words(problem) else stringResource(R.string.getting), textAlign = TextAlign.Center)
                }
            } else if (shelf.pinned.isEmpty() && shelf.others.isEmpty()) wide("empty") {
                val words = when {
                    model.query != "" -> R.string.nothing_found
                    model.place == Place.Home -> R.string.empty_home
                    model.place == Place.Reminders -> R.string.empty_reminders
                    model.place == Place.Archive -> R.string.empty_archive
                    model.place == Place.Trash -> R.string.empty_trash_text
                    else -> R.string.empty_label
                }
                Text(stringResource(words), Modifier.fillMaxWidth().padding(top = 96.dp, start = 24.dp, end = 24.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            if (shelf.pinned.isNotEmpty()) {
                wide("pinned") { Heading(stringResource(R.string.pinned)) }
                items(shelf.pinned, { it.note.id }) { CardView(model, core, state, it, Modifier.animateItem()) }
                if (shelf.others.isNotEmpty()) wide("others") { Heading(stringResource(R.string.others)) }
            }
            items(shelf.others, { it.note.id }) { CardView(model, core, state, it, Modifier.animateItem()) }
        }
    }
}

private fun LazyStaggeredGridScope.wide(key: String, content: @Composable () -> Unit) = item(key, span = StaggeredGridItemSpan.FullLine) { content() }

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(vertical = 4.dp).semantics { heading() }, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)

/** The time, twice a minute, so that a reminder shows when it's due. */
@Composable
fun rememberNow(): Long = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(30_000)
        value = System.currentTimeMillis()
    }
}.value

/** What the user should know, over the notes: the sign-in, reminders, and changes that didn't go as meant. */
@Composable
private fun Bars(model: AppModel, core: Core, state: State) {
    val session by core.account.session.collectAsStateWithLifecycle()
    val notices by core.sync.notices.collectAsStateWithLifecycle()
    val now = rememberNow()
    val due = remember(state, now) { core.reminders.due(state) }
    val untitled = stringResource(R.string.untitled)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (session == Session.Ended) Bar(stringResource(R.string.was_signed_out)) {
            TextButton({ model.signingIn = true }) { Text(stringResource(R.string.sign_in)) }
        }
        SyncLine(core, state)
        for (alarm in due) Bar(listOf(alarm.title.ifEmpty { untitled }, alarm.text).filter { it != "" }.joinToString(", "), { model.show(alarm.note) }) {
            TextButton({ core.reminders.done(alarm.id) }) { Text(stringResource(R.string.done)) }
            TextButton({ core.reminders.snooze(alarm.id) }) { Text(stringResource(R.string.snooze_hour)) }
        }
        for (notice in notices) Bar(words(notice, state)) {
            if (notice.what == Notice.What.Copied) TextButton({
                model.show(notice.note)
                core.sync.dismiss(notice)
            }) { Text(stringResource(R.string.show)) }
            TextButton({ core.sync.dismiss(notice) }) { Text(stringResource(R.string.ok)) }
        }
    }
}

@Composable
private fun words(notice: Notice, state: State): String {
    val title = state.rows.note(notice.note)?.title.orEmpty().ifEmpty { stringResource(R.string.a_note) }
    return when (notice.what) {
        Notice.What.Copied -> stringResource(R.string.notice_copied, title)
        Notice.What.Gone -> stringResource(R.string.notice_gone)
        Notice.What.Denied -> stringResource(R.string.notice_denied, title)
        Notice.What.Refused -> stringResource(R.string.notice_refused, title, notice.message)
    }
}

@Composable
private fun Bar(text: String, open: (() -> Unit)? = null, buttons: @Composable () -> Unit) {
    Surface(onClick = { open?.invoke() }, enabled = open != null, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 12.dp)) {
            Text(text)
            Row(Modifier.align(Alignment.End)) { buttons() }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardView(model: AppModel, core: Core, state: State, card: Card, modifier: Modifier) {
    val note = card.note
    val trashed = note.trashed != 0L
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Surface(modifier.fillMaxWidth(), shape, Tint.paper(card.member.color), border = BorderStroke(1.dp, Tint.edge(card.member.color))) {
        Column(Modifier.combinedClickable(enabled = !trashed, onLongClick = { menu = true }, onLongClickLabel = stringResource(R.string.more)) { model.show(note.id) }) {
            Words(card, model.query != "")
            if (trashed && note.owner == state.user) Row {
                TextButton({ core.notes.restore(note.id) }) { Text(stringResource(R.string.restore)) }
                Spacer(Modifier.weight(1f))
                TextButton({ model.askToDelete = listOf(note.id) }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            }
            DropdownMenu(menu, { menu = false }) { NoteChoices(model, core, state, note.id) { menu = false } }
        }
    }
}

@Composable
private fun Words(card: Card, searching: Boolean) {
    val note = card.note
    val text = remember(note.body) { plainText(note.body.take(600)) }
    val open = card.open
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(5.dp)) {
        val bare = text == "" && open.isEmpty() && card.checked == 0
        if (note.title != "" || bare || card.member.pinned) Row {
            Text(
                note.title.ifEmpty { if (bare) stringResource(R.string.untitled) else "" }, Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            if (card.member.pinned) Icon(Icons.Filled.PushPin, stringResource(R.string.pinned), Modifier.size(16.dp), quiet)
        }
        if (text != "") Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 9, overflow = TextOverflow.Ellipsis)
        for (row in open.take(8)) Row(Modifier.padding(start = if (row.sub) 14.dp else 0.dp)) {
            Icon(Icons.Outlined.CheckBoxOutlineBlank, null, Modifier.padding(top = 2.dp).size(16.dp), quiet)
            Spacer(Modifier.width(6.dp))
            Text(row.item.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val more = listOfNotNull(
            if (open.size > 8) stringResource(R.string.more_items, open.size - 8) else null,
            if (card.checked > 0) stringResource(R.string.checked_items, card.checked) else null,
        )
        if (more.isNotEmpty()) Text(more.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = quiet)
        card.reminder?.let { AlarmChip(it.time) }
        if (card.others.isNotEmpty()) Chip(Icons.Filled.People, card.others.joinToString(", "))
        if (card.labels.isNotEmpty()) Chip(Icons.AutoMirrored.Filled.Label, card.labels.joinToString(", ") { it.name })
        if (searching && card.member.archived) Chip(Icons.Filled.Archive, stringResource(R.string.archive))
    }
}

@Composable
fun Chip(icon: ImageVector, text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(14.dp), color)
    Spacer(Modifier.width(4.dp))
    Text(text, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun AlarmChip(time: Long) = Chip(
    Icons.Filled.Notifications, LocalContext.current.words(time),
    if (time < System.currentTimeMillis()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun IconText(icon: ImageVector, text: String, color: Color, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(18.dp), color)
    Spacer(Modifier.width(8.dp))
    Text(text, color = color, style = MaterialTheme.typography.bodyMedium)
}

/** A button with three dots, and what's behind it. */
@Composable
fun Menu(name: String, choices: @Composable (shut: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, name) }
        DropdownMenu(open, { open = false }) { choices { open = false } }
    }
}

@Composable
fun Choice(name: Int, icon: ImageVector, shut: () -> Unit, choose: () -> Unit) = DropdownMenuItem({ Text(stringResource(name)) }, {
    shut()
    choose()
}, leadingIcon = { Icon(icon, null) })

/** What can be done to a note, for the menus on its card and in it. */
@Composable
fun NoteChoices(model: AppModel, core: Core, state: State, id: String, shut: () -> Unit) {
    val member = state.rows.member(id)
    Choice(if (member.pinned) R.string.unpin else R.string.pin, if (member.pinned) Icons.Outlined.PushPin else Icons.Filled.PushPin, shut) { model.pin(id) }
    Choice(R.string.color, Icons.Filled.Palette, shut) {
        model.show(id)
        model.panel = Panel.Color
    }
    Choice(if (member.archived) R.string.unarchive else R.string.to_archive, if (member.archived) Icons.Filled.Unarchive else Icons.Filled.Archive, shut) { model.archive(id) }
    if (core.notes.isOwner(id)) Choice(R.string.to_trash, Icons.Filled.Delete, shut) { model.trash(id) }
    else Choice(R.string.leave, Icons.AutoMirrored.Filled.Logout, shut) { model.trash(id) }
}

/** Asks for a name, with the one there is to begin with. */
@Composable
fun NameDialog(title: String, first: String, prompt: String, close: () -> Unit, save: (String) -> Unit) {
    var name by remember { mutableStateOf(first) }
    val focus = remember { FocusRequester() }
    fun done() {
        if (name.isBlank()) return
        save(name)
        close()
    }
    AlertDialog(
        close,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it }, Modifier.focusRequester(focus), label = { Text(prompt) }, singleLine = true,
                keyboardOptions = KeyboardOptions(androidx.compose.ui.text.input.KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions { done() },
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(::done, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}
