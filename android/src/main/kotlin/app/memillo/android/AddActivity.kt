// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import app.memillo.android.ui.MemilloTheme
import app.memillo.shared.Core
import app.memillo.shared.Session
import app.memillo.shared.lists.Added
import app.memillo.shared.model.Kind
import app.memillo.shared.notes.Editor

/** A small form over whatever is on the screen: for what another app shares (APP-2), and to add to a list (APP-4). */
class AddActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("add", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sharing = intent.action == Intent.ACTION_SEND
        val text = if (sharing) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().trim() else ""
        val title = if (sharing) intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().trim() else ""
        setContent {
            val core by produceState<Core?>(null) { value = runCatching { memillo.core() }.getOrNull() }
            core?.let { core ->
                val session by core.account.session.collectAsState()
                if (session == Session.None) {
                    LaunchedEffect(Unit) {
                        Toast.makeText(this@AddActivity, R.string.sign_in_first, Toast.LENGTH_LONG).show()
                        startActivity(Intent(this@AddActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    }
                } else {
                    MemilloTheme(core) { Over { if (sharing) Share(core, title, text) else Add(core) } }
                }
            }
        }
    }

    /** A tap beside the form closes it. */
    @Composable
    private fun Over(form: @Composable () -> Unit) {
        Box(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { finish() }.safeDrawingPadding().padding(12.dp),
            Alignment.BottomCenter,
        ) {
            Surface(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {},
                RoundedCornerShape(24.dp), tonalElevation = 3.dp,
            ) { form() }
        }
    }

    @Composable
    private fun Add(core: Core) {
        val lists = remember { core.lists() }
        val asked = intent.getStringExtra(LIST) ?: preferences.getString(LIST, null)
        var list by rememberSaveable { mutableStateOf(lists.firstOrNull { it.note.id == asked }?.note?.id ?: lists.firstOrNull()?.note?.id) }
        var text by rememberSaveable { mutableStateOf("") }
        var said by rememberSaveable { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        fun add(): Boolean {
            if (text.isBlank()) return false
            // The first list there is, if there's none yet.
            val to = list ?: core.notes.create(Kind.List).also {
                core.notes.editor(it, Editor.Field.Title).typed(getString(R.string.groceries))
                list = it
            }
            val item = text.trim()
            if ('\n' in item || item.length > 5_000) {
                core.lists.addLines(to, item)
                said = getString(R.string.added)
            } else {
                said = getString(if (core.lists.add(to, item) is Added.There) R.string.is_there else R.string.added_item, item)
            }
            preferences.edit { putString(LIST, to) }
            text = ""
            return true
        }
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            if (lists.isNotEmpty()) Choose(lists.associate { it.note.id to it.note.title }, list.orEmpty()) { list = it }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(stringResource(R.string.add_item)) },
                supportingText = { Text(said) },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                // Enter adds, and stays for the next (LIST-1); on an empty field it's the end.
                keyboardActions = KeyboardActions { if (!add()) finish() },
                maxLines = 5, singleLine = '\n' !in text,
            )
            Row(Modifier.align(Alignment.End)) {
                TextButton({ finish() }) { Text(stringResource(R.string.close)) }
                Button({ add() }, enabled = text.isNotBlank()) { Text(stringResource(R.string.add)) }
            }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }

    @Composable
    private fun Share(core: Core, sharedTitle: String, sharedText: String) {
        val lists = remember { core.lists() }
        var list by rememberSaveable { mutableStateOf("") }
        var title by rememberSaveable { mutableStateOf(sharedTitle) }
        var text by rememberSaveable { mutableStateOf(sharedText) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Choose(mapOf("" to stringResource(R.string.new_note)) + lists.associate { it.note.id to it.note.title }, list) {
                // An item has no title: it goes in front of the text, on the same line if there's one.
                if (it != "" && title.isNotBlank()) {
                    text = if (text.isBlank()) title.trim() else title.trim() + (if ('\n' in text) "\n" else " ") + text
                    title = ""
                }
                list = it
            }
            if (list == "") OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.title)) }, singleLine = true)
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.text)) }, minLines = 3, maxLines = 10,
                supportingText = if (list == "") null else ({ Text(stringResource(R.string.each_line)) }),
            )
            Row(Modifier.align(Alignment.End)) {
                TextButton({ finish() }) { Text(stringResource(R.string.cancel)) }
                Button({ save(core, list, title, text) }, enabled = (title + text).isNotBlank()) { Text(stringResource(R.string.save)) }
            }
        }
    }

    private fun save(core: Core, list: String, title: String, text: String) {
        if (list != "") {
            core.lists.addLines(list, text)
        } else {
            val id = core.notes.create(Kind.Text)
            var body = text
            // A title that's too long isn't lost: it goes in the text.
            if (title.isNotBlank() && !core.notes.editor(id, Editor.Field.Title).typed(title.trim())) body = title.trim() + "\n\n" + body
            if (!core.notes.setText(id, body)) {
                core.notes.delete(id)
                Toast.makeText(this, R.string.too_long_text, Toast.LENGTH_LONG).show()
                return
            }
        }
        Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    @Composable
    private fun Choose(names: Map<String, String>, chosen: String, choose: (String) -> Unit) {
        var open by remember { mutableStateOf(false) }
        val untitled = stringResource(R.string.untitled)
        Box {
            TextButton({ open = true }) {
                Text(names[chosen]?.ifEmpty { untitled }.orEmpty(), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Filled.ArrowDropDown, stringResource(R.string.choose_list))
            }
            DropdownMenu(open, { open = false }) {
                for ((id, name) in names) DropdownMenuItem({ Text(name.ifEmpty { untitled }) }, {
                    open = false
                    choose(id)
                })
            }
        }
    }

    companion object {
        private const val LIST = "list"

        fun toList(context: Context, list: String?): Intent = Intent(context, AddActivity::class.java)
            .setAction("app.memillo.ADD.${list.orEmpty()}").putExtra(LIST, list).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
