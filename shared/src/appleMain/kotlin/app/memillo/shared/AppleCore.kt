// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.memillo.shared.db.MemilloDb
import app.memillo.shared.settings.SecretStore
import app.memillo.shared.settings.Settings
import app.memillo.shared.sync.Notice
import app.memillo.shared.sync.State
import app.memillo.shared.sync.SyncStatus
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import platform.Foundation.NSFileManager
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData

/**
 * Opens the [Core] on a Mac, iPhone or iPad. The app brings its own [SecretStore], on the Keychain, and
 * the [folder] for the database: not one in an App Group, as iOS ends an app that has a file locked there while
 * it's suspended (decision 003).
 */
@OptIn(ExperimentalForeignApi::class)
@Throws(Exception::class)
suspend fun openAppleCore(folder: String, secrets: SecretStore): Core {
    NSFileManager.defaultManager.createDirectoryAtPath(folder, true, null, null)
    return Core.open(
        driver = NativeSqliteDriver(
            MemilloDb.Schema,
            "memillo.db",
            onConfiguration = { it.copy(extendedConfig = it.extendedConfig.copy(basePath = folder)) },
        ),
        engine = Darwin.create {
            configureSession {
                // The core keeps the notes itself: nothing of them belongs in a second place.
                URLCache = null
                requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
            }
        },
        secrets = secrets,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )
}

/**
 * A StateFlow for Swift, which sees a flow's values as `Any`: a class keeps their type.
 * [watch] calls back on the main thread, at once with the present value and then at each change.
 */
class Watched<T : Any>(private val flow: StateFlow<T>) {
    val value: T get() = flow.value

    fun watch(onEach: (T) -> Unit): Watching =
        Watching(CoroutineScope(Dispatchers.Main.immediate).launch { flow.collect { onEach(it) } })
}

class Watching internal constructor(private val job: Job) {
    fun stop() = job.cancel()
}

val Core.watchedState: Watched<State> get() = Watched(sync.state)
val Core.watchedStatus: Watched<SyncStatus> get() = Watched(sync.status)
val Core.watchedNotices: Watched<List<Notice>> get() = Watched(sync.notices)
val Core.watchedSession: Watched<Session> get() = Watched(account.session)
val Core.watchedSettings: Watched<Settings> get() = Watched(settings.settings)
