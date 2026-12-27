// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.core.net.toUri
import app.memillo.android.R
import app.memillo.shared.api.MemilloException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Date
import java.util.Locale

fun Context.words(e: MemilloException): String = when (e) {
    is MemilloException.NotAllowed -> getString(R.string.error_not_allowed)
    is MemilloException.Unreachable -> getString(R.string.error_unreachable)
    is MemilloException.Refused -> getString(R.string.error_refused, e.message ?: "${e.status}")
    is MemilloException.Unreadable -> getString(R.string.error_unreadable)
}

private fun pattern(skeleton: String) = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton))

/** "today at 18:00", "31 Jan at 9:00". */
fun Context.words(time: Long): String {
    val day = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    val words = when (day) {
        today -> getString(R.string.today)
        today.plusDays(1) -> getString(R.string.tomorrow)
        today.minusDays(1) -> getString(R.string.yesterday)
        else -> day.format(pattern(if (day.year == today.year) "dMMM" else "dMMMyyyy"))
    }
    return getString(R.string.day_at, words, DateFormat.getTimeFormat(this).format(Date(time)))
}

/** Days as the core has them, such as 2027-01-31. */
fun dayOf(day: String): LocalDate? = try {
    LocalDate.parse(day)
} catch (_: DateTimeParseException) {
    null
}

fun Context.dayWords(day: String): String = when (val date = dayOf(day)) {
    null -> day
    LocalDate.now() -> getString(R.string.today)
    LocalDate.now().plusDays(1) -> getString(R.string.tomorrow)
    else -> date.format(pattern(if (date.year == LocalDate.now().year) "EEEdMMM" else "dMMMyyyy"))
}

/** False if nothing on the phone opens [url]. */
fun Context.openLink(url: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    true
} catch (_: ActivityNotFoundException) {
    false
}
