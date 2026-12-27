// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.settings

import app.memillo.shared.db.Store
import app.memillo.shared.api.memilloJson
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

/** Where the token is kept: each platform's own protected storage. */
interface SecretStore {
    fun get(): String?
    fun set(value: String?)
}

@Serializable
enum class Theme { System, Light, Dark }

@OptIn(ExperimentalObjCName::class)
@ObjCName("AppSettings")
@Serializable
data class Settings(
    val theme: Theme = Theme.System,
    /** Cards in columns, or else one below the other. */
    val grid: Boolean = true,
    /** Whether the Checked part of a list is folded. */
    val hideChecked: Boolean = false,
)

/** This device's settings, saved as they change. */
class SettingsStore internal constructor(private val store: Store, first: Settings) {
    private val _settings = MutableStateFlow(first)
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    fun update(change: (Settings) -> Settings) {
        _settings.update(change)
        // Reads the value when it runs, so the last write always saves the newest.
        store.write { putValue(NAME, memilloJson.encodeToString(_settings.value)) }
    }

    internal companion object {
        private const val NAME = "settings"

        /** A setting this version doesn't know, or can't read, falls back to its default. */
        fun kept(store: Store): Settings =
            store.value(NAME)?.let { runCatching { memilloJson.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()
    }
}
