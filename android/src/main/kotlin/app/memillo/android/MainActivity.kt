// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.memillo.android.ui.App
import app.memillo.android.ui.AppModel
import app.memillo.android.ui.MemilloTheme
import app.memillo.shared.Core

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) open(intent)
        setContent {
            val opened by produceState<Result<Core>?>(null) { value = runCatching { memillo.core() } }
            opened?.onSuccess { core -> MemilloTheme(core) { App(model, core) } }?.onFailure {
                MemilloTheme(null) {
                    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(stringResource(R.string.broken, it.message.orEmpty())) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    /** A notification or a widget was tapped. */
    private fun open(intent: Intent?) {
        intent?.getStringExtra(NOTE)?.let(model::openLater)
    }

    companion object {
        private const val NOTE = "note"

        fun toNote(context: Context, note: String): Intent = Intent(context, MainActivity::class.java)
            // So that one note's intent isn't taken for another's.
            .setAction("app.memillo.NOTE.$note").putExtra(NOTE, note).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
