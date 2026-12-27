// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.memillo.android.R
import app.memillo.shared.Core
import app.memillo.shared.LinkCode
import app.memillo.shared.SignedIn
import app.memillo.shared.api.MemilloException
import kotlinx.coroutines.launch

/** For signing in, the first time or again (SERVER-3). */
@Composable
fun SignInScreen(model: AppModel, core: Core) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf(core.account.server) }
    var user by rememberSaveable { mutableStateOf(core.account.user?.name.orEmpty()) }
    // Neither is saved anywhere.
    var password by remember { mutableStateOf("") }
    var passcode by remember { mutableStateOf("") }
    var needsPasscode by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf<LinkCode?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var lose by remember { mutableStateOf<SignedIn.WouldLose?>(null) }
    val device = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
    val wrong = stringResource(R.string.error_wrong_password)
    val old = stringResource(R.string.error_code_old)

    fun took(result: SignedIn) {
        when (result) {
            SignedIn.Done -> model.signingIn = false
            SignedIn.NeedsPasscode -> needsPasscode = true
            is SignedIn.WouldLose -> lose = result
        }
    }
    fun signIn() {
        if (busy || server.isBlank() || user.isBlank() || password == "") return
        busy = true
        error = ""
        scope.launch {
            try {
                took(core.account.signIn(server, user, password, passcode, device))
            } catch (e: MemilloException) {
                error = if (e is MemilloException.NotAllowed) wrong else context.words(e)
            } finally {
                busy = false
            }
        }
    }
    fun link() {
        busy = true
        error = ""
        scope.launch {
            try {
                code = core.account.newCode(server, device)
            } catch (e: MemilloException) {
                error = context.words(e)
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(code) {
        val waiting = code ?: return@LaunchedEffect
        try {
            took(core.account.signIn(waiting))
        } catch (e: MemilloException) {
            error = if (e is MemilloException.Refused && e.status == 404) old else context.words(e)
        }
        code = null
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.app_name), Modifier.padding(top = 32.dp), style = MaterialTheme.typography.displaySmall)
        Text(stringResource(R.string.slogan), Modifier.padding(bottom = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        val wide = Modifier.widthIn(max = 480.dp).fillMaxWidth()
        val waiting = code
        if (waiting != null) {
            Text(stringResource(R.string.link_text, waiting.server), wide)
            SelectionContainer { Text(waiting.code, style = MaterialTheme.typography.displayMedium, fontFamily = FontFamily.Monospace) }
            Button({ context.openLink(waiting.url) }, wide) { Text(stringResource(R.string.link_here)) }
            TextButton({
                waiting.cancel()
                code = null
            }) { Text(stringResource(R.string.use_password)) }
        } else {
            val plain = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next)
            OutlinedTextField(
                server, { server = it }, wide, label = { Text(stringResource(R.string.server)) }, placeholder = { Text("notes.example.org") }, singleLine = true,
                keyboardOptions = plain.copy(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(user, { user = it }, wide.semantics { contentType = ContentType.Username }, label = { Text(stringResource(R.string.user_name)) }, singleLine = true, keyboardOptions = plain)
            OutlinedTextField(
                password, { password = it }, wide.semantics { contentType = ContentType.Password }, label = { Text(stringResource(R.string.password)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions { signIn() },
            )
            if (needsPasscode) OutlinedTextField(
                passcode, { passcode = it }, wide, label = { Text(stringResource(R.string.passcode)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go), keyboardActions = KeyboardActions { signIn() },
            )
            Button(::signIn, wide, enabled = !busy && server.isNotBlank() && user.isNotBlank() && password != "") { Text(stringResource(R.string.sign_in)) }
            TextButton(::link, enabled = !busy && server.isNotBlank()) { Text(stringResource(R.string.link_instead)) }
            if (model.signingIn) TextButton({ model.signingIn = false }) { Text(stringResource(R.string.cancel)) }
        }
        if (error != "") Text(error, wide, MaterialTheme.colorScheme.error)
    }
    lose?.let { would ->
        AlertDialog(
            {},
            title = { Text(stringResource(R.string.lose_title)) },
            text = { Text(pluralStringResource(R.plurals.lose_text, would.unsent, would.unsent, would.user)) },
            confirmButton = {
                TextButton({
                    lose = null
                    scope.launch {
                        core.account.replace()
                        model.signingIn = false
                    }
                }) { Text(stringResource(R.string.lose_yes), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton({
                    core.account.keep()
                    lose = null
                }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
