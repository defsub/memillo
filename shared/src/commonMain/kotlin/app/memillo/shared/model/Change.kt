// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** An edit, as the server wants it. */
@Serializable
internal data class Change(
    val id: String,
    val type: String,
    val row: String,
    val time: Long,
    /** With a `body` in [set]: the text that the edit began from. */
    val base: String? = null,
    val set: Fields,
)

/** Only the fields that changed. */
@Serializable
internal data class Fields(
    val kind: Kind? = null,
    val title: String? = null,
    val body: String? = null,
    val trashed: Boolean? = null,
    val note: String? = null,
    val text: String? = null,
    val checked: Boolean? = null,
    val parent: String? = null,
    val section: String? = null,
    val position: String? = null,
    val due: String? = null,
    val name: String? = null,
    val item: String? = null,
    val time: Long? = null,
    val done: Boolean? = null,
    val pinned: Boolean? = null,
    val color: String? = null,
    val archived: Boolean? = null,
    /** True puts a label on, false takes it off. */
    val labels: Map<String, Boolean>? = null,
    val user: String? = null,
    val member: Boolean? = null,
    val deleted: Boolean? = null,
)

@Serializable
internal data class ToSend(val epoch: String, val after: Long, val changes: List<Change>)

/** What became of a change. */
@Serializable
internal data class Outcome(val id: String, val status: String, val error: String = "", val copy: String = "")

/** What changed on the server. Without an epoch it's not an answer from Memillo, so that has no default. */
@Serializable
internal data class Changes(
    val epoch: String,
    val rev: Long,
    val reset: Boolean = false,
    val notes: List<Note> = emptyList(),
    val items: List<Item> = emptyList(),
    val sections: List<Section> = emptyList(),
    val members: List<Member> = emptyList(),
    val labels: List<Label> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val gone: List<String> = emptyList(),
    val results: List<Outcome> = emptyList(),
)

@Serializable
data class User(val id: String, val name: String, @SerialName("totp") val twoFactor: Boolean = false)

/** A note's title and text until [time], when [user] changed them. */
@Serializable
data class Version(val title: String, val body: String, val time: Long, val user: String)
