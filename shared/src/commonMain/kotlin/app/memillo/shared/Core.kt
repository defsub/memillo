// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.cash.sqldelight.db.SqlDriver
import app.memillo.shared.api.Exchange
import app.memillo.shared.api.MemilloApi
import app.memillo.shared.db.Store
import app.memillo.shared.lists.Lists
import app.memillo.shared.notes.Notes
import app.memillo.shared.remind.Reminders
import app.memillo.shared.settings.SecretStore
import app.memillo.shared.settings.SettingsStore
import app.memillo.shared.sync.Sync
import io.ktor.client.engine.HttpClientEngine
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Everything the apps share, put together. An app opens one, and keeps it as long as it runs. Only one
 * may use the database at a time.
 */
class Core private constructor(
    private val store: Store,
    val account: Account,
    val settings: SettingsStore,
    val sync: Sync,
    api: MemilloApi,
    now: () -> Long,
) {
    val notes = Notes(sync, api)
    val lists = Lists(sync)
    val reminders = Reminders(sync, now)

    /** Waits until all that was changed is in the database: before the system may end the app. */
    suspend fun saved() = store.run { }

    companion object {
        /** Reads what was kept on this device, then has it all in memory. */
        suspend fun open(
            driver: SqlDriver,
            engine: HttpClientEngine,
            secrets: SecretStore,
            scope: CoroutineScope,
            dispatcher: CoroutineDispatcher = Dispatchers.Default,
            now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
        ): Core = open(driver, engine, secrets, scope, dispatcher, now) { it }

        internal suspend fun open(
            driver: SqlDriver,
            engine: HttpClientEngine,
            secrets: SecretStore,
            scope: CoroutineScope,
            dispatcher: CoroutineDispatcher,
            now: () -> Long,
            through: (Exchange) -> Exchange,
        ): Core {
            val store = Store(driver, scope, dispatcher)
            return store.run {
                val known = Account.kept(store)
                val account = Account(store, secrets, known)
                val api = MemilloApi(engine, account::access)
                val sync = Sync(store, through(api), scope, now, Sync.kept(store, known?.user?.name.orEmpty()), account::ended)
                account.api = api
                account.sync = sync
                Core(store, account, SettingsStore(store, SettingsStore.kept(store)), sync, api, now)
            }
        }
    }
}
