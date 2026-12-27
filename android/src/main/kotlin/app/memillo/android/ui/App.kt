// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.memillo.android.Alarms
import app.memillo.android.R
import app.memillo.shared.Core
import app.memillo.shared.Session
import kotlinx.coroutines.flow.collectLatest

private enum class Screen { SignIn, Home, Note, Settings }

@Composable
fun App(model: AppModel, core: Core) {
    if (model.core == null) return
    val session by core.account.session.collectAsStateWithLifecycle()
    val state by core.sync.state.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        // A new message takes the last one's place.
        model.messages.collectLatest { message ->
            val length = if (message.button == null) SnackbarDuration.Short else SnackbarDuration.Long
            if (snackbars.showSnackbar(message.text, message.button, duration = length) == SnackbarResult.ActionPerformed) message.action()
        }
    }
    val note = model.note?.let(state.rows::note)
    val lost = stringResource(R.string.note_lost)
    LaunchedEffect(model.note, note == null) {
        if (model.note != null && note == null) {
            model.show(null)
            if (core.account.session.value != Session.None) model.say(lost)
        }
    }
    val screen = when {
        session == Session.None || model.signingIn -> Screen.SignIn
        model.settings -> Screen.Settings
        note != null -> Screen.Note
        else -> Screen.Home
    }
    BackHandler(screen == Screen.Note || screen == Screen.Settings || screen == Screen.SignIn && model.signingIn) {
        when {
            screen == Screen.SignIn -> model.signingIn = false
            screen == Screen.Settings -> model.settings = false
            model.shopping -> model.shop(false)
            // A text that was just made has nothing to read yet.
            model.editing && !model.isNew(model.note.orEmpty()) -> model.edit(false)
            else -> model.show(null)
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Box {
            val saved = rememberSaveableStateHolder()
            AnimatedContent(screen to if (screen == Screen.Note) model.note else null, transitionSpec = { fadeIn() togetherWith fadeOut() }) { (screen, id) ->
                // Home keeps its place for when the user is back.
                when (screen) {
                    Screen.SignIn -> SignInScreen(model, core)
                    Screen.Home -> saved.SaveableStateProvider("home") { HomeScreen(model, core, state) }
                    Screen.Note -> NoteScreen(model, core, state, id!!)
                    Screen.Settings -> SettingsScreen(model, core, state)
                }
            }
            SnackbarHost(
                snackbars,
                // Over the buttons at the bottom of the home screen, and over the keyboard.
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = if (screen == Screen.Home) 140.dp else 48.dp),
            )
        }
    }
    AskToDelete(model, core)
    if (session == Session.Open) AskToRing(model, core)
}

@Composable
private fun AskToDelete(model: AppModel, core: Core) {
    val ids = model.askToDelete
    if (ids.isEmpty()) return
    AlertDialog(
        onDismissRequest = { model.askToDelete = emptyList() },
        title = { Text(pluralStringResource(R.plurals.delete_for_good, ids.size, ids.size)) },
        text = { Text(stringResource(R.string.no_undo)) },
        confirmButton = {
            TextButton({
                ids.forEach(core.notes::delete)
                model.askToDelete = emptyList()
            }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ model.askToDelete = emptyList() }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Asks for what the reminders need, once there is one: first to show notifications, then to be on time. */
@Composable
private fun AskToRing(model: AppModel, core: Core) {
    val context = LocalContext.current
    val state by core.sync.state.collectAsStateWithLifecycle()
    val any = remember(state) { core.reminders.next(state, 1).isNotEmpty() }
    val asked = remember { context.getSharedPreferences("alarms", android.content.Context.MODE_PRIVATE) }
    var explain by remember { mutableStateOf(false) }
    fun exact() {
        if (Alarms.mayNotify(context) && !Alarms.mayBeExact(context) && !asked.getBoolean("asked_exact", false)) {
            asked.edit { putBoolean("asked_exact", true) }
            explain = true
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) Alarms.update(context, core)
        exact()
    }
    LaunchedEffect(any, model.remindersSet) {
        if (!any) return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !Alarms.mayNotify(context)) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else exact()
    }
    if (explain && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        AlertDialog(
            onDismissRequest = { explain = false },
            title = { Text(stringResource(R.string.exact_title)) },
            text = { Text(stringResource(R.string.exact_text)) },
            confirmButton = {
                TextButton({
                    explain = false
                    context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri()))
                }) { Text(stringResource(R.string.open_settings)) }
            },
            dismissButton = { TextButton({ explain = false }) { Text(stringResource(R.string.not_now)) } },
        )
    }
}
