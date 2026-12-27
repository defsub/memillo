// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.memillo.shared.db.MemilloDb
import app.memillo.shared.settings.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job

/** The [Core] on Linux, and what has to be put away when the app is done with it. */
internal class LinuxCore private constructor(
    val core: Core,
    private val driver: SqlDriver,
    private val engine: HostEngine,
    private val scope: CoroutineScope,
) {
    /** Waits until everything is saved, then closes it all. */
    suspend fun close() {
        core.sync.stop()
        core.saved()
        engine.shut()
        scope.coroutineContext.job.cancelAndJoin()
        driver.close()
    }

    companion object {
        suspend fun open(folder: String, secrets: SecretStore, engine: HostEngine): LinuxCore {
            val driver = NativeSqliteDriver(
                MemilloDb.Schema,
                "memillo.db",
                onConfiguration = { it.copy(extendedConfig = it.extendedConfig.copy(basePath = folder)) },
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            return LinuxCore(Core.open(driver, engine, secrets, scope), driver, engine, scope)
        }
    }
}
