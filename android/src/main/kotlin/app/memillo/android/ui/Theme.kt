// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import android.app.Activity
import android.app.UiModeManager
import android.graphics.Color.TRANSPARENT
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.memillo.shared.Core
import app.memillo.shared.settings.Theme
import kotlinx.coroutines.flow.MutableStateFlow
import app.memillo.shared.settings.Settings as CoreSettings

private val light = lightColorScheme(
    primary = Color(0xFF0D6E6E), onPrimary = Color.White, primaryContainer = Color(0xFFBFE9E5), onPrimaryContainer = Color(0xFF002020),
    secondary = Color(0xFF4A6363), secondaryContainer = Color(0xFFCDE8E6), onSecondaryContainer = Color(0xFF051F1F),
)
private val dark = darkColorScheme(
    primary = Color(0xFF5CC4BF), onPrimary = Color(0xFF0B2020), primaryContainer = Color(0xFF0B5050), onPrimaryContainer = Color(0xFFBFE9E5),
    secondary = Color(0xFFB1CCCA), secondaryContainer = Color(0xFF324B4B), onSecondaryContainer = Color(0xFFCDE8E6),
)

val LocalDark = staticCompositionLocalOf { false }

/** Material 3 in the wallpaper's colors, or Memillo's own before Android 12. [core] knows whether light or dark was chosen. */
@Composable
fun MemilloTheme(core: Core?, content: @Composable () -> Unit) {
    val settings by (core?.settings?.settings ?: none).collectAsStateWithLifecycle()
    val isDark = when (settings.theme) {
        Theme.System -> isSystemInDarkTheme()
        Theme.Light -> false
        Theme.Dark -> true
    }
    val activity = LocalActivity.current
    LaunchedEffect(settings.theme) { if (core != null) activity?.startIn(settings.theme) }
    LaunchedEffect(isDark) {
        val bars = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { isDark }
        (activity as? ComponentActivity)?.enableEdgeToEdge(bars, bars)
    }
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        isDark -> dark
        else -> light
    }
    MaterialTheme(colors) { CompositionLocalProvider(LocalDark provides isDark, content = content) }
}

private val none = MutableStateFlow(CoreSettings())

/** So the screen Android shows while the app starts is in [theme] too. Before Android 12 it's the phone's. */
private fun Activity.startIn(theme: Theme) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    getSystemService(UiModeManager::class.java).setApplicationNightMode(
        when (theme) {
            Theme.System -> UiModeManager.MODE_NIGHT_AUTO
            Theme.Light -> UiModeManager.MODE_NIGHT_NO
            Theme.Dark -> UiModeManager.MODE_NIGHT_YES
        },
    )
}

/** The notes' colors, as on the web page. */
object Tint {
    private class Pair(val paper: Long, val darkPaper: Long, val edge: Long, val darkEdge: Long)

    private val colors = mapOf(
        "red" to Pair(0xFFFBE3DF, 0xFF45272A, 0xFFEEC4BD, 0xFF64393C),
        "orange" to Pair(0xFFFCE8D5, 0xFF46301F, 0xFFEECDAC, 0xFF664730),
        "yellow" to Pair(0xFFFBF3CB, 0xFF403A1D, 0xFFE6DA99, 0xFF5E562D),
        "green" to Pair(0xFFE0F1DA, 0xFF263A27, 0xFFBCDAB2, 0xFF3A5639),
        "teal" to Pair(0xFFD5EFEB, 0xFF1A3C3A, 0xFFA9D6CF, 0xFF2A5854),
        "blue" to Pair(0xFFDCEBFA, 0xFF213549, 0xFFB4CFEA, 0xFF345069),
        "purple" to Pair(0xFFEBE3F8, 0xFF362D4B, 0xFFD0C0EA, 0xFF50436D),
        "pink" to Pair(0xFFFAE1EC, 0xFF452939, 0xFFECBFD3, 0xFF653D54),
        "brown" to Pair(0xFFEFE6DC, 0xFF3A3027, 0xFFD8C7B5, 0xFF56483B),
        "gray" to Pair(0xFFE6E9EA, 0xFF30383A, 0xFFCBD1D3, 0xFF485355),
    )

    /** False for none, and for one this version doesn't know. */
    fun has(name: String) = name in colors
    fun paper(name: String, dark: Boolean) = colors.getValue(name).let { Color(if (dark) it.darkPaper else it.paper) }

    @Composable
    fun paper(name: String): Color = if (has(name)) paper(name, LocalDark.current) else MaterialTheme.colorScheme.surface

    @Composable
    fun edge(name: String): Color = colors[name]?.let { Color(if (LocalDark.current) it.darkEdge else it.edge) } ?: MaterialTheme.colorScheme.outlineVariant
}
