// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.memillo.android.Alarms
import app.memillo.android.BuildConfig
import app.memillo.android.R
import app.memillo.shared.Core
import app.memillo.shared.Session
import app.memillo.shared.api.Device
import app.memillo.shared.api.MemilloException
import app.memillo.shared.settings.Theme
import app.memillo.shared.sync.State
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(model: AppModel, core: Core, state: State) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by core.settings.settings.collectAsStateWithLifecycle()
    val status by core.sync.status.collectAsStateWithLifecycle()
    val session by core.account.session.collectAsStateWithLifecycle()
    var devices by remember { mutableStateOf<List<Device>>(emptyList()) }
    var problem by remember { mutableStateOf("") }
    var load by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    var ending by remember { mutableStateOf<Device?>(null) }
    var notify by remember { mutableStateOf(true) }
    var exact by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        notify = Alarms.mayNotify(context)
        exact = Alarms.mayBeExact(context)
        onPauseOrDispose {}
    }
    LaunchedEffect(session, load) {
        if (session != Session.Open) return@LaunchedEffect
        try {
            devices = core.account.devices()
            problem = ""
        } catch (e: MemilloException) {
            problem = context.words(e)
        }
    }

    Scaffold(topBar = {
        TopAppBar({ Text(stringResource(R.string.settings)) }, navigationIcon = {
            IconButton({ model.settings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            @Composable
            fun head(name: Int) = Heading(stringResource(name), Modifier.padding(start = 16.dp, top = 16.dp))
            head(R.string.theme)
            for ((theme, name) in listOf(Theme.System to R.string.theme_system, Theme.Light to R.string.theme_light, Theme.Dark to R.string.theme_dark)) ListItem(
                { Text(stringResource(name)) },
                Modifier.selectable(settings.theme == theme, role = Role.RadioButton) { core.settings.update { it.copy(theme = theme) } },
                leadingContent = { RadioButton(settings.theme == theme, null) },
            )
            if (!notify || !exact) {
                head(R.string.reminders)
                ListItem({ Text(stringResource(if (!notify) R.string.reminders_off else R.string.reminders_late)) }, Modifier.clickable {
                    val intent = if (!notify || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    else Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
                    context.startActivity(intent)
                }, supportingContent = { Text(stringResource(R.string.open_settings)) })
            }
            head(R.string.account)
            ListItem({ Text(core.account.user?.name.orEmpty()) }, supportingContent = { Text(core.account.server) })
            ListItem({ Text(stringResource(R.string.unsent, state.unsent)) }, supportingContent = status.problem?.takeIf { status.offline }?.let { { Text(context.words(it)) } })
            ListItem({ Text(stringResource(R.string.import_export)) }, Modifier.clickable { context.openLink(core.account.server) })
            ListItem({ Text(stringResource(R.string.sign_out), color = MaterialTheme.colorScheme.error) }, Modifier.clickable { asking = true })
            head(R.string.devices)
            if (problem != "") Text(problem, Modifier.padding(16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            for (device in devices) ListItem(
                { Text(device.name.ifEmpty { stringResource(R.string.unnamed) }) },
                supportingContent = {
                    val seen = context.words(if (device.seen > 0) device.seen else device.created)
                    Text(if (device.current) stringResource(R.string.this_device) else stringResource(if (device.kind == "token") R.string.token_used else R.string.used, seen))
                },
                trailingContent = if (device.current) null else ({ TextButton({ ending = device }) { Text(stringResource(R.string.sign_out)) } }),
            )
            head(R.string.about)
            ListItem({ Text("${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}") }, supportingContent = { Text(stringResource(R.string.license)) })
        }
    }
    if (asking) AlertDialog(
        { asking = false },
        title = { Text(stringResource(R.string.sign_out_ask)) },
        text = { Text(if (state.unsent == 0) stringResource(R.string.sign_out_text) else pluralStringResource(R.plurals.sign_out_lose, state.unsent, state.unsent)) },
        confirmButton = {
            TextButton({
                asking = false
                model.signOut()
            }) { Text(stringResource(if (state.unsent == 0) R.string.sign_out else R.string.sign_out_lose_yes), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
    )
    ending?.let { device ->
        AlertDialog(
            { ending = null },
            title = { Text(stringResource(R.string.end_device, device.name)) },
            text = { Text(stringResource(R.string.end_device_text)) },
            confirmButton = {
                TextButton({
                    ending = null
                    scope.launch {
                        try {
                            core.account.signOut(device)
                        } catch (e: MemilloException) {
                            model.say(e)
                        }
                        load++
                    }
                }) { Text(stringResource(R.string.sign_out), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ ending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
