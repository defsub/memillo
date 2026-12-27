// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.memillo.shared.db.MemilloDb
import app.memillo.shared.settings.KeystoreSecret
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope

/** Opens the [Core] on Android. Everything of the app runs in one process, so all of it can use this one. */
suspend fun openAndroidCore(context: Context, scope: CoroutineScope): Core = Core.open(
    driver = AndroidSqliteDriver(MemilloDb.Schema, context, "memillo.db"),
    engine = OkHttp.create(),
    secrets = KeystoreSecret(context),
    scope = scope,
)
