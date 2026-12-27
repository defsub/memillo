// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.memillo.shared.api.Access
import app.memillo.shared.api.Device
import app.memillo.shared.api.MemilloApi
import app.memillo.shared.api.MemilloException
import app.memillo.shared.api.TokenRequest
import app.memillo.shared.api.memilloJson
import app.memillo.shared.db.Store
import app.memillo.shared.model.User
import app.memillo.shared.settings.SecretStore
import app.memillo.shared.sync.Sync
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

enum class Session {
    /** Nobody is signed in. */
    None,

    /** Signed in, as far as is known: offline is fine. */
    Open,

    /** The server ended the sign-in. The notes and unsent changes are kept for signing in again. */
    Ended,
}

@Serializable
internal data class Known(val server: String, val user: User)

/** What came of signing in. */
sealed interface SignedIn {
    data object Done : SignedIn

    /** The password was right; ask for a two-factor code, and try again with it. */
    data object NeedsPasscode : SignedIn

    /**
     * Another user has [unsent] changes on this device. Ask, then call [Account.replace], which loses them, or
     * [Account.keep].
     */
    data class WouldLose(val user: String, val unsent: Int) : SignedIn
}

/** To sign in with another device: the user opens [url] there, where they are signed in, or enters [code]. */
class LinkCode internal constructor(val server: String, val code: String, internal val secret: String, internal val seconds: Int, internal val interval: Int) {
    @Volatile
    internal var cancelled = false

    /** Ends the wait for it. Swift can't cancel a suspend function. */
    fun cancel() {
        cancelled = true
    }

    val url: String get() = "$server/link?code=$code"
}

/** Who is signed in, and to which server. */
class Account internal constructor(
    private val store: Store,
    private val secrets: SecretStore,
    known: Known?,
) {
    private val _known = MutableStateFlow(known)
    private val _session = MutableStateFlow(if (known == null) Session.None else if (secrets.get().isNullOrEmpty()) Session.Ended else Session.Open)
    val session: StateFlow<Session> = _session.asStateFlow()

    /** The server's address, to fill in when signing in again. */
    val server: String get() = _known.value?.server ?: ""
    val user: User? get() = _known.value?.user

    @Volatile
    private var token = secrets.get().orEmpty()

    /** A sign-in that waits for [replace] or [keep]. */
    @Volatile
    private var waiting: Pair<Known, String>? = null

    internal lateinit var api: MemilloApi
    internal lateinit var sync: Sync

    internal fun access() = Access(server, token)

    internal fun ended() {
        if (_session.value == Session.Open) _session.value = Session.Ended
    }

    /**
     * Signs in with a password, and a [passcode] if [SignedIn.NeedsPasscode] came before. [device] is a name
     * for this one, for the list of devices.
     */
    @Throws(MemilloException::class, CancellationException::class)
    suspend fun signIn(server: String, user: String, password: String, passcode: String, device: String): SignedIn {
        val address = address(server)
        val answer = api.token(address, TokenRequest(user = user.trim(), password = password, passcode = passcode.filter { !it.isWhitespace() }, device = device))
        return if (answer.passcode) SignedIn.NeedsPasscode else finish(address, answer.token)
    }

    /** Begins to sign in without a password; [signIn] then waits for the user to approve it. */
    @Throws(MemilloException::class, CancellationException::class)
    suspend fun newCode(server: String, device: String): LinkCode {
        val address = address(server)
        val code = api.code(address, device)
        return LinkCode(address, code.code, code.secret, code.expiresIn, code.interval)
    }

    /** Waits until the code is approved elsewhere. If it gets too old, that's a [MemilloException.Refused] with status 404. */
    @Throws(MemilloException::class, CancellationException::class)
    suspend fun signIn(code: LinkCode): SignedIn {
        val end = TimeSource.Monotonic.markNow() + code.seconds.seconds
        while (true) {
            val answer = try {
                api.token(code.server, TokenRequest(secret = code.secret))
            } catch (e: MemilloException.Unreachable) {
                null // the phone may have gone to the browser and lost its connection for a moment
            }
            if (answer != null && !answer.pending && !code.cancelled) return finish(code.server, answer.token)
            if (code.cancelled || end.hasPassedNow()) throw MemilloException.Refused(404, "the code is too old")
            delay(code.interval.coerceIn(1, 30).seconds)
        }
    }

    private suspend fun finish(server: String, token: String): SignedIn {
        if (token == "") throw MemilloException.Unreadable(null)
        val next = Known(server, api.me(Access(server, token)))
        val last = _known.value
        waiting = next to token
        if (last != null && last.user.id != next.user.id && sync.state.value.unsent > 0) {
            return SignedIn.WouldLose(last.user.name, sync.state.value.unsent)
        }
        replace()
        return SignedIn.Done
    }

    /** Finishes a sign-in that [SignedIn.WouldLose] told of. */
    suspend fun replace() {
        val (next, token) = waiting ?: return
        // Notes of another user go; the same one's stay, also if the server has a new address.
        if (_known.value?.user?.id != next.user.id) sync.forget(next.user.name)
        store.run { putValue(NAME, memilloJson.encodeToString(next)) }
        secrets.set(token)
        this.token = token
        _known.value = next
        waiting = null
        _session.value = Session.Open
    }

    /** Gives up a sign-in that [SignedIn.WouldLose] told of. */
    fun keep() {
        waiting = null
    }

    /** Signs out, and deletes the notes from this device. Ask first if there are unsent changes: they are lost. */
    suspend fun signOut() {
        sync.stop()
        try {
            if (_session.value == Session.Open) api.signOut()
        } catch (_: MemilloException) {
            // Offline: this device forgets the token all the same.
        }
        sync.forget("")
        store.run { deleteValue(NAME) }
        secrets.set(null)
        token = ""
        _known.value = null
        _session.value = Session.None
    }

    @Throws(MemilloException::class, CancellationException::class)
    suspend fun devices(): List<Device> = api.devices()

    @Throws(MemilloException::class, CancellationException::class)
    suspend fun signOut(device: Device) = api.signOut(device.id)

    internal companion object {
        private const val NAME = "account"

        fun kept(store: Store): Known? = store.value(NAME)?.let { runCatching { memilloJson.decodeFromString<Known>(it) }.getOrNull() }

        /** What the user typed as an address: HTTPS unless they say otherwise. */
        fun address(typed: String): String {
            val s = typed.trim().substringBefore('?').substringBefore('#').trimEnd('/').removeSuffix("/link").removeSuffix("/api").trimEnd('/')
            return if ("://" in s) s else "https://$s"
        }
    }
}
