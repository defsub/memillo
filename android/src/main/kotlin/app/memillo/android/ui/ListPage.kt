// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.memillo.android.R
import app.memillo.shared.Core
import app.memillo.shared.lists.Added
import app.memillo.shared.lists.Line
import app.memillo.shared.model.Item
import app.memillo.shared.model.Note
import app.memillo.shared.model.Section
import app.memillo.shared.sync.State
import java.time.LocalDate
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private const val ADDER = "add"

/** A list: adding on top, then what's open with its sections, then what's checked. */
@Composable
fun ListPage(model: AppModel, core: Core, state: State, note: Note) {
    val contents = remember(state, note.id) { core.lists.contents(state, note.id) }
    val settings by core.settings.settings.collectAsStateWithLifecycle()
    val off = note.trashed != 0L
    val large = model.shopping
    var section by rememberSaveable(note.id) { mutableStateOf("") }
    var focus by remember { mutableIntStateOf(0) }
    // The lines while one is dragged; what's under it is away until it's dropped.
    var dragged by remember { mutableStateOf<List<Line>?>(null) }
    val lines = dragged ?: contents.open
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val reorder = rememberReorderableLazyListState(scroll) { from, to ->
        val now = dragged ?: return@rememberReorderableLazyListState
        val a = now.indexOfFirst { it.id == from.key }
        val b = now.indexOfFirst { it.id == to.key }
        if (a >= 0 && b >= 0) dragged = now.toMutableList().also { it.add(b, it.removeAt(a)) }
    }
    fun start(line: Line.Entry) {
        dragged = contents.open.filter { !(it is Line.Entry && it.sub && it.item.parent == line.id) }
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    fun drop(line: Line.Entry) {
        val now = dragged ?: return
        val at = now.indexOfFirst { it.id == line.id }
        val next = now.getOrNull(at + 1) as? Line.Entry
        // Between two that are under another, it's under that too; and one that was, stays so if it can.
        if (at >= 0) core.lists.move(line.id, at, next?.sub == true || line.sub && now.getOrNull(at - 1) is Line.Entry)
        dragged = null
    }

    // The column keeps its topmost row in sight, wherever that goes. One that's checked or unchecked goes alone.
    val checked = remember(contents) { contents.checked.mapTo(HashSet()) { it.id } }
    val before = remember(note.id) { arrayOf<Set<String>>(checked) }
    SideEffect {
        val top = scroll.layoutInfo.visibleItemsInfo.firstOrNull()?.key
        if ((top in checked) != (top in before[0])) scroll.requestScrollToItem(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
        before[0] = checked
    }

    LazyColumn(Modifier.fillMaxSize().imePadding(), scroll, PaddingValues(bottom = 80.dp)) {
        if (!large) {
            item("title") { TitleField(model, core, note.id, !off, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { focus++ } }
            if (note.body != "") item("text") { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { NoteText(note, if (off) null else core) } }
            if (!off) item(ADDER) { Adder(model, core, state, note, section, focus) { section = it } }
        }
        items(lines, { it.id }) { line ->
            ReorderableItem(reorder, line.id, enabled = line is Line.Entry) { moving ->
                when (line) {
                    is Line.Head -> SectionRow(model, core, state, line.section, off || large) {
                        section = line.section.id
                        focus++
                        scope.launch { scroll.animateScrollToItem(0) }
                    }
                    is Line.Entry -> {
                        val latest by rememberUpdatedState(line)
                        // Outside of a drag the paper shows through.
                        Surface(color = if (moving) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent, shadowElevation = if (moving) 6.dp else 0.dp) {
                            ItemRow(
                                model, core, state, line.item, line.sub, off, large,
                                Modifier.longPressDraggableHandle(enabled = !off, onDragStarted = { start(latest) }, onDragStopped = { drop(latest) }),
                            )
                        }
                    }
                }
            }
        }
        if (contents.checked.isNotEmpty()) {
            if (lines.none { it is Line.Entry }) item("done") {
                Text(stringResource(R.string.all_done), Modifier.fillMaxWidth().padding(20.dp).animateItem(), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            item("checked") { CheckedHead(model, core, note, contents.checked.size, settings.hideChecked, off) }
            if (!settings.hideChecked) items(contents.checked, { it.id }) {
                Box(Modifier.animateItem()) { ItemRow(model, core, state, it, it.parent != "", off, large, Modifier) }
            }
        }
        if (!large) item("foot") { Box(Modifier.padding(horizontal = 16.dp)) { Foot(note, state) } }
    }
}

@Composable
private fun Adder(model: AppModel, core: Core, state: State, note: Note, section: String, focus: Int, choose: (String) -> Unit) {
    val box = rememberTextFieldState()
    val wanted = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val resources = LocalResources.current
    val sections = state.rows.sections(note.id)
    val to = if (sections.any { it.id == section }) section else ""
    val latest by rememberUpdatedState(to)

    fun add(text: String) {
        if (text.isBlank()) return
        // Several lines, or one that's too long for an item and is split, not cut.
        if ('\n' in text.trim() || text.encodeToByteArray().size > app.memillo.shared.notes.Limits.ITEM) {
            val count = core.lists.addLines(note.id, text, latest)
            model.say(resources.getQuantityString(R.plurals.items_added, count, count))
            return
        }
        val there = core.lists.add(note.id, text, latest) as? Added.There ?: return
        val at = latest
        model.say(Message(resources.getString(R.string.is_there, there.item.text), resources.getString(R.string.add_again)) { core.lists.addAgain(note.id, text, at) })
    }
    // Pasted lines become items, one each.
    val lines = remember {
        InputTransformation {
            val text = toString()
            if ('\n' in text) {
                replace(0, length, "")
                add(text)
            }
        }
    }
    LaunchedEffect(focus) { if (focus > 0) wanted.requestFocus() }
    val typed = box.text.toString()
    val past = remember(state, typed, focused) { if (focused) core.lists.suggestions(note.id, typed) else emptyList() }
    Column {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            PlainField(
                box, stringResource(R.string.add_item), Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(wanted).onFocusChanged { focused = it.isFocused },
                options = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next), transformation = lines, lines = TextFieldLineLimits.SingleLine,
                // Enter adds, and stays for the next one.
                onAction = {
                    val text = box.text.toString()
                    box.clearText()
                    add(text)
                },
            )
            if (sections.isNotEmpty()) {
                var open by remember { mutableStateOf(false) }
                TextButton({ open = true }) {
                    Text(sections.firstOrNull { it.id == to }?.name ?: stringResource(R.string.no_section), maxLines = 1)
                    Icon(Icons.Filled.ArrowDropDown, null)
                    DropdownMenu(open, { open = false }) {
                        @Composable
                        fun one(id: String, name: String) = DropdownMenuItem({ Text(name) }, {
                            open = false
                            choose(id)
                        })
                        one("", stringResource(R.string.no_section))
                        for (s in sections) one(s.id, s.name)
                    }
                }
            }
        }
        for (item in past) Row(
            Modifier.fillMaxWidth().clickable {
                box.clearText()
                add(item.text)
            }.padding(start = 52.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Text(item.text, Modifier.weight(1f))
            val from = if (item.deleted) sections.firstOrNull { it.id == item.section }?.name.orEmpty() else stringResource(R.string.checked)
            Text(from, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
    }
}

@Composable
private fun ItemRow(model: AppModel, core: Core, state: State, item: Item, sub: Boolean, off: Boolean, large: Boolean, drag: Modifier) {
    val colors = MaterialTheme.colorScheme
    val alarm = core.reminders.of(state, item.note, item.id)
    val up = stringResource(R.string.move_up)
    val down = stringResource(R.string.move_down)
    Row(
        // A long press anywhere picks it up; only a tap at the box checks it, so that a stray one doesn't.
        drag.fillMaxWidth().height(IntrinsicSize.Min).padding(start = if (sub) 28.dp else 0.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(56.dp).fillMaxHeight().toggleable(item.checked, !off, Role.Checkbox) { model.check(item) }
                .semantics {
                    contentDescription = item.text
                    if (!off && !item.checked) customActions = listOf(
                        CustomAccessibilityAction(up) { core.lists.nudge(item.id, false).let { true } },
                        CustomAccessibilityAction(down) { core.lists.nudge(item.id, true).let { true } },
                    )
                }
                .padding(start = 16.dp),
            Alignment.CenterStart,
        ) {
            Icon(if (item.checked) Icons.Filled.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, null, tint = if (item.checked) colors.primary else colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f).padding(top = if (large) 16.dp else 12.dp, bottom = if (large) 16.dp else 12.dp)) {
            Text(
                item.text, color = if (item.checked) colors.onSurfaceVariant else colors.onSurface,
                style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                textDecoration = if (item.checked) TextDecoration.LineThrough else null,
            )
            if (item.due != "") Chip(
                Icons.Filled.Event, stringResource(R.string.due_on, LocalContext.current.dayWords(item.due)),
                if (!item.checked && dayOf(item.due)?.isBefore(LocalDate.now()) == true) colors.error else colors.onSurfaceVariant,
            )
            if (alarm != null) AlarmChip(alarm.time)
        }
        if (!off && !large) IconButton({ model.panel = Panel.OfItem(item.id) }) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.edit_item, item.text), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionRow(model: AppModel, core: Core, state: State, section: Section, plain: Boolean, add: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(section.name, Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() }, MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        if (plain) return@Row
        IconButton(add) { Icon(Icons.Filled.Add, stringResource(R.string.add_to, section.name)) }
        val all = state.rows.sections(section.note).map { it.id }
        val at = all.indexOf(section.id)
        Menu(stringResource(R.string.change_section, section.name)) { shut ->
            Choice(R.string.rename, Icons.Filled.Edit, shut) { model.panel = Panel.OfSection(section.id) }
            if (at > 0) Choice(R.string.move_up, Icons.Filled.ArrowUpward, shut) { core.lists.moveSection(section.id, at - 1) }
            if (at < all.size - 1) Choice(R.string.move_down, Icons.Filled.ArrowDownward, shut) { core.lists.moveSection(section.id, at + 1) }
            Choice(R.string.delete_section, Icons.Filled.Delete, shut) { core.lists.deleteSection(section.id) }
        }
    }
}

@Composable
private fun CheckedHead(model: AppModel, core: Core, note: Note, count: Int, hidden: Boolean, off: Boolean) {
    val resources = LocalResources.current
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ core.settings.update { it.copy(hideChecked = !it.hideChecked) } }) {
            Icon(if (hidden) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess, null)
            Text(stringResource(R.string.checked_count, count), Modifier.padding(start = 8.dp))
        }
        Spacer(Modifier.weight(1f))
        if (!off) Menu(stringResource(R.string.change_checked)) { shut ->
            Choice(R.string.uncheck_all, Icons.AutoMirrored.Filled.Undo, shut) {
                model.say(resources.getQuantityString(R.plurals.items_unchecked, count, count), core.lists.uncheckAll(note.id))
            }
            Choice(R.string.delete_checked, Icons.Filled.Delete, shut) {
                model.say(resources.getQuantityString(R.plurals.items_deleted, count, count), core.lists.deleteChecked(note.id))
            }
        }
    }
}
