// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.cash.sqldelight.db.SqlDriver
import app.memillo.shared.settings.SecretStore
import io.ktor.client.engine.HttpClientEngine
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString

expect fun memoryDriver(): SqlDriver
expect fun environment(name: String): String?

/** For the tests with a real server. */
expect fun realEngine(): HttpClientEngine

fun testdata(name: String): String =
    SystemFileSystem.source(Path(environment("MEMILLO_TESTDATA")!!, name)).buffered().use { it.readString() }

class MemorySecret(var value: String? = null) : SecretStore {
    override fun get() = value
    override fun set(value: String?) {
        this.value = value
    }
}
