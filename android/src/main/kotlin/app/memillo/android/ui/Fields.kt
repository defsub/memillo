// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.memillo.android.R
import app.memillo.shared.Core
import app.memillo.shared.notes.Editor
import app.memillo.shared.notes.Format
import app.memillo.shared.notes.Replacement
import kotlinx.coroutines.flow.first

/** A box for a note's title or text, that saves as it's typed in, and takes in what others write without moving the cursor. */
@Composable
fun rememberBox(core: Core, note: String, field: Editor.Field, tooLong: () -> Unit): TextFieldState {
    val editor = remember(note, field) { core.notes.editor(note, field) }
    val box = remember(editor) { TextFieldState(editor.start) }
    val say by rememberUpdatedState(tooLong)
    LaunchedEffect(editor) { snapshotFlow { box.text.toString() }.collect { if (!editor.typed(it)) say() } }
    LaunchedEffect(editor) {
        core.sync.state.collect {
            // Not while the keyboard is still at a word.
            snapshotFlow { box.composition }.first { it == null }
            val new = editor.incoming(core.sync.state.value, box.text.toString(), box.selection.start, box.selection.end) ?: return@collect
            box.edit {
                replace(0, length, new.text)
                selection = TextRange(new.start, new.end)
            }
        }
    }
    DisposableEffect(editor) { onDispose { editor.typed(box.text.toString()) } }
    return box
}

@Composable
fun PlainField(
    state: TextFieldState,
    prompt: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    enabled: Boolean = true,
    options: KeyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
    transformation: InputTransformation? = null,
    lines: TextFieldLineLimits = TextFieldLineLimits.Default,
    onAction: (() -> Unit)? = null,
) {
    BasicTextField(
        state, modifier, enabled = enabled,
        textStyle = style.copy(color = LocalContentColor.current),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = options,
        onKeyboardAction = onAction?.let { act -> { act() } },
        inputTransformation = transformation,
        lineLimits = lines,
        decorator = TextFieldDecorator { inner ->
            androidx.compose.foundation.layout.Box {
                if (state.text.isEmpty()) Text(prompt, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
                inner()
            }
        },
    )
}

@Composable
fun TitleField(model: AppModel, core: Core, note: String, enabled: Boolean, modifier: Modifier = Modifier, next: () -> Unit) {
    val tooLong = stringResource(R.string.too_long_title)
    val box = rememberBox(core, note, Editor.Field.Title) { model.say(tooLong) }
    val focus = remember { FocusRequester() }
    PlainField(
        box, stringResource(R.string.title), modifier.fillMaxWidth().focusRequester(focus), MaterialTheme.typography.headlineSmall, enabled,
        KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        // A title is one line, also when it's pasted.
        { for (i in length - 1 downTo 0) if (charAt(i) == '\n') replace(i, i + 1, " ") },
        onAction = next,
    )
    LaunchedEffect(note) { if (model.isNew(note) && box.text.isEmpty()) focus.requestFocus() }
}

private fun TextFieldBuffer.apply(r: Replacement) {
    replace(r.start, r.end, r.text)
    selection = TextRange(r.from, r.to)
}

/** Enter in a list begins the next item. */
private val enter = InputTransformation {
    if (changes.changeCount != 1) return@InputTransformation
    val new = changes.getRange(0)
    if (!changes.getOriginalRange(0).collapsed || new.length != 1 || charAt(new.min) != '\n') return@InputTransformation
    val change = Format.enter(originalText.toString(), new.min) ?: return@InputTransformation
    revertAllChanges()
    apply(change)
}

/** A note's Markdown, with its formatting bar over the keyboard (NOTE-3). */
@Composable
fun TextEditing(model: AppModel, core: Core, note: String, focus: FocusRequester, header: @Composable () -> Unit = {}) {
    val tooLong = stringResource(R.string.too_long_text)
    val box = rememberBox(core, note, Editor.Field.Text) { model.say(tooLong) }
    Column(Modifier.fillMaxSize().imePadding()) {
        header()
        PlainField(
            box, stringResource(R.string.text), Modifier.weight(1f).fillMaxWidth().focusRequester(focus).padding(PaddingValues(horizontal = 16.dp, vertical = 8.dp)),
            transformation = enter, lines = TextFieldLineLimits.MultiLine(),
        )
        Surface(tonalElevation = 3.dp) { Bar(box) }
    }
}

@Composable
private fun Bar(box: TextFieldState) {
    @Composable
    fun tool(icon: ImageVector, name: Int, how: (String, Int, Int) -> Replacement) =
        IconButton({ box.edit { apply(how(toString(), selection.min, selection.max)) } }) { Icon(icon, stringResource(name)) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        tool(Icons.Filled.FormatBold, R.string.bold) { s, a, b -> Format.wrap(s, a, b, "**") }
        tool(Icons.Filled.FormatItalic, R.string.italic) { s, a, b -> Format.wrap(s, a, b, "*") }
        tool(Icons.Filled.Title, R.string.heading) { s, a, b -> Format.prefix(s, a, b, "## ") }
        tool(Icons.AutoMirrored.Filled.FormatListBulleted, R.string.bullets) { s, a, b -> Format.prefix(s, a, b, "- ") }
        tool(Icons.Filled.CheckBox, R.string.checkbox) { s, a, b -> Format.prefix(s, a, b, "- [ ] ") }
        tool(Icons.Filled.FormatQuote, R.string.quote) { s, a, b -> Format.prefix(s, a, b, "> ") }
        tool(Icons.Filled.Code, R.string.code) { s, a, b -> Format.wrap(s, a, b, "`") }
        tool(Icons.Filled.Link, R.string.link) { s, a, b -> Format.wrap(s, a, b, "[", "](https://)") }
    }
}
