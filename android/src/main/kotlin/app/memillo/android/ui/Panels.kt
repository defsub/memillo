// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.memillo.android.R
import app.memillo.shared.Core
import app.memillo.shared.api.MemilloException
import app.memillo.shared.content.parseMarkdown
import app.memillo.shared.model.Note
import app.memillo.shared.model.Version
import app.memillo.shared.notes.noteColors
import app.memillo.shared.sync.State
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** What's asked for a note: from the bottom of the screen, or for what needs room, on all of it. */
@Composable
fun PanelView(model: AppModel, core: Core, state: State, note: Note, panel: Panel) {
    val close = { model.panel = null }
    when (panel) {
        Panel.Color -> Sheet(R.string.color, close) { Colors(core, state, note.id) }
        Panel.Labels -> Sheet(R.string.labels, close) { Labels(core, state, note.id) }
        Panel.Share -> Sheet(R.string.share, close) { Sharing(model, core, note) }
        is Panel.Remind -> Sheet(R.string.remind_me, close) { Remind(model, core, state, note.id, panel.item, close) }
        is Panel.OfItem -> Sheet(R.string.item, close) { OfItem(model, core, state, panel.id, close) }
        Panel.NewSection -> NameDialog(stringResource(R.string.new_section), "", stringResource(R.string.section_name), close) { core.lists.addSection(note.id, it) }
        is Panel.OfSection -> NameDialog(
            stringResource(R.string.rename_section), state.rows.sections(note.id).firstOrNull { it.id == panel.id }?.name.orEmpty(), stringResource(R.string.name), close,
        ) { core.lists.renameSection(panel.id, it) }
        Panel.Text -> Full(R.string.text, close) {
            val focus = remember { FocusRequester() }
            TextEditing(model, core, note.id, focus)
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
        Panel.Versions -> Full(R.string.versions, close) { Versions(model, core, note.id, close) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(title: Int, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), Arrangement.spacedBy(10.dp)) {
            Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun Full(title: Int, close: () -> Unit, content: @Composable () -> Unit) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // It's a window of its own, which takes the phone's light or dark, not the app's.
        val view = LocalView.current
        val dark = LocalDark.current
        LaunchedEffect(dark) {
            (view.parent as? DialogWindowProvider)?.window?.let {
                WindowCompat.getInsetsController(it, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            }
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                    Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
                }
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Colors(core: Core, state: State, id: String) {
    val now = state.rows.member(id).color
    val names = colorNames()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (color in noteColors) Surface(
            { core.notes.color(id, color) },
            Modifier.size(48.dp).semantics {
                contentDescription = names[color] ?: color
                selected = color == now
            },
            shape = CircleShape, color = Tint.paper(color), border = BorderStroke(2.dp, Tint.edge(color)),
        ) { if (color == now) Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Check, null) } }
    }
}

@Composable
private fun colorNames(): Map<String, String> = mapOf(
    "" to R.string.color_none, "red" to R.string.color_red, "orange" to R.string.color_orange, "yellow" to R.string.color_yellow,
    "green" to R.string.color_green, "teal" to R.string.color_teal, "blue" to R.string.color_blue, "purple" to R.string.color_purple,
    "pink" to R.string.color_pink, "brown" to R.string.color_brown, "gray" to R.string.color_gray,
).mapValues { stringResource(it.value) }

@Composable
private fun Labels(core: Core, state: State, id: String) {
    var name by remember { mutableStateOf("") }
    val on = state.rows.member(id).labels
    fun add() {
        if (name.isBlank()) return
        core.notes.label(id, core.notes.newLabel(name), true)
        name = ""
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            name, { name = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.new_label)) }, singleLine = true,
            supportingText = { Text(stringResource(R.string.label_hint)) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() },
        )
        Button(::add, enabled = name.isNotBlank()) { Text(stringResource(R.string.add)) }
    }
    for (label in state.rows.labels) Row(
        Modifier.fillMaxWidth().toggleable(label.id in on, role = Role.Checkbox) { core.notes.label(id, label.id, it) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label.name, Modifier.weight(1f))
        Checkbox(label.id in on, null)
    }
}

@Composable
private fun Sharing(model: AppModel, core: Core, note: Note) {
    val own = core.notes.isOwner(note.id)
    val you = stringResource(R.string.thats_you)
    var user by remember { mutableStateOf("") }
    fun share() {
        val name = user.trim()
        if (name == "") return
        if (name == core.sync.state.value.user) return model.say(you)
        core.notes.share(note.id, name)
        user = ""
    }
    for (member in note.members) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(member, Modifier.weight(1f))
        if (own) TextButton({ core.notes.unshare(note.id, member) }) { Text(stringResource(R.string.remove)) }
    }
    if (own) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            user, { user = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.their_name)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { share() },
        )
        Button(::share, enabled = user.isNotBlank()) { Text(stringResource(R.string.share)) }
    }
    Text(
        if (own) stringResource(R.string.share_own) else stringResource(R.string.share_other, note.owner),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Versions(model: AppModel, core: Core, id: String, close: () -> Unit) {
    val context = LocalContext.current
    val found by produceState<Result<List<Version>>?>(null) {
        value = try {
            Result.success(core.notes.versions(id))
        } catch (e: MemilloException) {
            Result.failure(e)
        }
    }
    val versions = found?.getOrNull()
    if (versions.isNullOrEmpty()) return Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
        val error = found?.exceptionOrNull() as? MemilloException
        if (found == null) CircularProgressIndicator()
        else Text(if (error != null) context.words(error) else stringResource(R.string.no_versions))
    }
    var chosen by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(false) }
    val back = stringResource(R.string.brought_back)
    @Composable
    fun name(v: Version) = stringResource(R.string.version_until, context.words(v.time), v.user)
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TextButton({ open = true }) {
                    Text(name(versions[chosen]), Modifier.weight(1f, fill = false))
                    Icon(Icons.Filled.ArrowDropDown, null)
                }
                DropdownMenu(open, { open = false }) {
                    versions.forEachIndexed { i, v ->
                        DropdownMenuItem({ Text(name(v)) }, {
                            chosen = i
                            open = false
                        })
                    }
                }
            }
            Button({
                model.edit(false)
                core.notes.bringBack(id, versions[chosen])
                model.say(back)
                close()
            }) { Text(stringResource(R.string.bring_back)) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
            val version = versions[chosen]
            Text(version.title.ifEmpty { stringResource(R.string.untitled) }, style = MaterialTheme.typography.headlineSmall)
            Blocks(remember(version) { parseMarkdown(version.body) })
        }
    }
}

@Composable
private fun Action(name: String, icon: ImageVector, choose: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = choose).padding(vertical = 14.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(name)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OfItem(model: AppModel, core: Core, state: State, id: String, close: () -> Unit) {
    val item = state.rows.item(id)?.takeIf { !it.deleted } ?: return LaunchedEffect(Unit) { close() }
    val context = LocalContext.current
    val sections = state.rows.sections(item.note)
    val lines = core.lists.contents(state, item.note).open
    val sub = lines.any { it is app.memillo.shared.lists.Line.Entry && it.id == id && it.sub }
    val tooLong = stringResource(R.string.too_long_item)
    var text by remember(id) { mutableStateOf(item.text) }
    var picking by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    fun save(): Boolean {
        if (text.isBlank() || core.lists.setText(id, text)) return true
        model.say(tooLong)
        return false
    }
    OutlinedTextField(
        text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.text)) }, maxLines = 6,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        trailingIcon = { if (text != item.text) IconButton({ if (save()) close() }) { Icon(Icons.Filled.Check, stringResource(R.string.save)) } },
    )
    for (link in text.split(' ', '\n').filter { it.startsWith("https://") || it.startsWith("http://") }) {
        TextButton({ context.openLink(link) }) { Text(link, maxLines = 1) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Action(if (item.due == "") stringResource(R.string.due_none) else stringResource(R.string.due_on, context.dayWords(item.due)), Icons.Filled.Event) { picking = true }
        }
        if (item.due != "") IconButton({ core.lists.setDue(id, "") }) { Icon(Icons.Filled.Close, stringResource(R.string.no_due)) }
    }
    if (item.parent == "" && sections.isNotEmpty()) Box {
        TextButton({ open = true }) {
            Text(stringResource(R.string.in_section, sections.firstOrNull { it.id == item.section }?.name ?: stringResource(R.string.no_section)))
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            for ((to, name) in listOf("" to stringResource(R.string.no_section)) + sections.map { it.id to it.name }) DropdownMenuItem({ Text(name) }, {
                open = false
                core.lists.setSection(id, to)
            })
        }
    }
    if (!item.checked) Action(
        stringResource(if (sub) R.string.outdent else R.string.indent),
        if (sub) Icons.AutoMirrored.Filled.FormatIndentDecrease else Icons.AutoMirrored.Filled.FormatIndentIncrease,
    ) { core.lists.indent(id, !sub) }
    Action(stringResource(R.string.remind_me), Icons.Filled.Notifications) { if (save()) model.panel = Panel.Remind(id) }
    Action(stringResource(R.string.delete), Icons.Filled.Delete) {
        close()
        model.delete(item)
    }
    Row(Modifier.fillMaxWidth(), Arrangement.End) { Button({ if (save()) close() }) { Text(stringResource(R.string.done)) } }
    if (picking) PickDay(dayOf(item.due) ?: LocalDate.now(), { picking = false }) { core.lists.setDue(id, it.toString()) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDay(first: LocalDate, close: () -> Unit, choose: (LocalDate) -> Unit) {
    // The picker counts in days of UTC, whatever the time zone.
    val picker = rememberDatePickerState(first.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(close, {
        TextButton({
            picker.selectedDateMillis?.let { choose(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            close()
        }) { Text(stringResource(R.string.ok)) }
    }, dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } }) { DatePicker(picker) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Remind(model: AppModel, core: Core, state: State, note: String, item: String, close: () -> Unit) {
    val context = LocalContext.current
    val old = core.reminders.of(state, note, item)
    var day by remember { mutableStateOf<LocalDate?>(null) }
    var picking by remember { mutableStateOf(false) }
    val from = old?.let { Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).toLocalDateTime() } ?: LocalDate.now().plusDays(1).atTime(9, 0)
    fun set(at: LocalDateTime) {
        model.remind(item, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        close()
    }
    if (old != null) Text(context.words(old.time), color = MaterialTheme.colorScheme.onSurfaceVariant)
    val today = LocalDate.now()
    @Composable
    fun at(name: Int, time: LocalDateTime) = ListItem(
        { Text(stringResource(name)) }, Modifier.clickable { set(time) },
        trailingContent = { Text(context.words(time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())) },
        colors = androidx.compose.material3.ListItemDefaults.colors(androidx.compose.ui.graphics.Color.Transparent),
    )
    if (LocalTime.now().hour < 18) at(R.string.this_evening, today.atTime(18, 0))
    at(R.string.tomorrow_morning, today.plusDays(1).atTime(9, 0))
    at(R.string.next_week, today.plusDays(7).atTime(9, 0))
    Action(stringResource(R.string.pick_time), Icons.Filled.Event) { picking = true }
    if (old != null) Action(stringResource(R.string.no_reminder), Icons.Filled.Delete) {
        core.reminders.remove(old.id)
        close()
    }
    if (picking) PickDay(from.toLocalDate(), { picking = false }) { day = it }
    day?.let { chosen ->
        val picker = rememberTimePickerState(from.hour, from.minute)
        TimePickerDialog(
            onDismissRequest = { day = null },
            confirmButton = { TextButton({ set(chosen.atTime(picker.hour, picker.minute)) }) { Text(stringResource(R.string.ok)) } },
            title = { Text(stringResource(R.string.pick_time)) },
            dismissButton = { TextButton({ day = null }) { Text(stringResource(R.string.cancel)) } },
        ) { TimePicker(picker) }
    }
}
