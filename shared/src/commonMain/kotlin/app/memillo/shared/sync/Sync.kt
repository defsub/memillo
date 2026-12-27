// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.sync

import app.memillo.shared.api.Exchange
import app.memillo.shared.api.MemilloException
import app.memillo.shared.api.memilloJson
import app.memillo.shared.db.Store
import app.memillo.shared.model.Change
import app.memillo.shared.model.Changes
import app.memillo.shared.model.Fields
import app.memillo.shared.model.Item
import app.memillo.shared.model.Label
import app.memillo.shared.model.Member
import app.memillo.shared.model.Note
import app.memillo.shared.model.Outcome
import app.memillo.shared.model.Reminder
import app.memillo.shared.model.Rows
import app.memillo.shared.model.Section
import app.memillo.shared.model.ToSend
import kotlin.coroutines.cancellation.CancellationException
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer

@OptIn(ExperimentalUuidApi::class)
internal fun newId(): String = Uuid.generateV7().toString()

/** A change that isn't sent for sure. Once it may have been [sent], it must stay as it is. */
internal class Queued(val n: Long, val change: Change, val sent: Boolean)

/** All that the app knows. It never changes: an edit or an answer makes another. */
@OptIn(ExperimentalObjCName::class)
@ObjCName("CoreState")
class State internal constructor(
    /** This user's name. */
    val user: String = "",
    internal val epoch: String = "",
    internal val rev: Long = 0,
    internal val server: Rows = Rows(),
    internal val queue: List<Queued> = emptyList(),
    /** What to show: the server's rows with the unsent changes on top. */
    val rows: Rows = server,
    private val next: Long = (queue.lastOrNull()?.n ?: 0) + 1,
    /** How many at the start of the queue are being sent. */
    internal val sending: Int = 0,
) {
    /** False until the server has answered once. */
    val loaded: Boolean get() = epoch != ""
    val unsent: Int get() = queue.size

    private fun copy(
        epoch: String = this.epoch, rev: Long = this.rev, server: Rows = this.server, queue: List<Queued> = this.queue,
        rows: Rows = this.rows, next: Long = this.next, sending: Int = this.sending,
    ) = State(user, epoch, rev, server, queue, rows, next, sending)

    internal fun with(changes: List<Change>): State = copy(
        queue = queue + changes.mapIndexed { i, c -> Queued(next + i, c, false) },
        rows = changes.fold(rows) { rows, c -> rows.with(c, user) },
        next = next + changes.size,
    )

    /**
     * Text as it's typed: it goes into the last change of the same field if that can't have been
     * sent yet, or else [fresh] is added.
     */
    internal fun typed(fresh: Change): State {
        val body = fresh.set.body != null
        val at = queue.indexOfLast { q ->
            q.change.type == fresh.type && q.change.row == fresh.row && if (body) q.change.set.body != null else q.change.set.title != null
        }
        val last = queue.getOrNull(at)
        if (last == null || last.sent || body && last.change.set.body != fresh.base) return with(listOf(fresh))
        val set = last.change.set
        val now = last.change.copy(time = fresh.time, set = if (body) set.copy(body = fresh.set.body) else set.copy(title = fresh.set.title))
        return copy(
            queue = queue.toMutableList().also { it[at] = Queued(last.n, now, false) },
            rows = rows.with(fresh, user),
        )
    }

    /** Marks as many as go in one request. */
    internal fun send(): State {
        var count = 0
        var size = 0L
        for (q in queue) {
            size += 300 + (q.change.base?.length ?: 0) + (q.change.set.body?.length ?: 0) + (q.change.set.text?.length ?: 0)
            if (count > 0 && size > MOST_TEXT || count == MOST_CHANGES) break
            count++
        }
        return copy(queue = queue.mapIndexed { i, q -> if (i < count && !q.sent) Queued(q.n, q.change, true) else q }, sending = count)
    }

    /** The server's answer, to the first [sent] of the queue if any. */
    internal fun answered(changes: Changes, sent: Int): State {
        val server = server.with(changes)
        val left = queue.drop(sent)
        return copy(changes.epoch, changes.rev, server, left, left.fold(server) { rows, q -> rows.with(q.change, user) }, sending = 0)
    }

    private companion object {
        const val MOST_CHANGES = 500

        /** The server takes 32 MB, and a character can be 3 bytes, or more in JSON. */
        const val MOST_TEXT = 5_000_000L
    }
}

/** A change that didn't go as the user meant it, to tell them. */
data class Notice(val id: String, val what: What, val note: String, val message: String = "") {
    enum class What {
        /** Someone changed the same text; the user's is in the note [Notice.note]. */
        Copied,

        /** The note was deleted, or isn't shared with the user any more. */
        Gone,

        /** Only the owner may do that. */
        Denied,

        /** The server didn't take it; [Notice.message] says why. */
        Refused,
    }
}

data class SyncStatus(
    /** The last try failed; it goes on trying. [problem] is why. */
    val offline: Boolean = false,
    val problem: MemilloException? = null,
    /** The device can't save changes: closing the app would lose what's unsent. */
    val unsaved: Boolean = false,
)

/**
 * Keeps this device's copy and the server's the same. The rules are in docs/design/sync.md; the
 * web's store.js does the same.
 */
class Sync internal constructor(
    private val store: Store,
    private val server: Exchange,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    first: State,
    private val onNotAllowed: () -> Unit,
) {
    private val _state = MutableStateFlow(first)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val _notices = MutableStateFlow<List<Notice>>(emptyList())
    val notices: StateFlow<List<Notice>> = _notices.asStateFlow()

    private val exchange = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val retry = Channel<Unit>(Channel.CONFLATED)
    private val due = MutableStateFlow(first.queue.isNotEmpty())
    private val timer = MutableStateFlow<Job?>(null)
    private val loop = MutableStateFlow<Job?>(null)

    /** The changes as they are in the database, to skip saving one twice. Only for the store's thread. */
    private val saved = first.queue.associateTo(HashMap()) { it.n to it.change }

    init {
        scope.launch { store.failing.collect { failing -> _status.update { it.copy(unsaved = failing) } } }
    }

    // --- Edits ---

    internal fun edit(changes: List<Change>) {
        if (changes.isEmpty()) return
        _state.update { it.with(changes) }
        save()
        send(Duration.ZERO)
    }

    internal fun change(type: String, row: String, set: Fields, base: String? = null): Change = Change(newId(), type, row, now(), base, set)

    internal fun type(note: String, title: String? = null, body: String? = null, from: String? = null) {
        val fresh = change("note", note, Fields(title = title, body = body), from)
        _state.update { it.typed(fresh) }
        save()
        send(700.milliseconds)
    }

    /** Saves the changes that aren't yet as they are now, also any that couldn't be saved before. */
    private fun save() {
        val done = mutableListOf<Queued>()
        store.write(after = { for (q in done) saved[q.n] = q.change }) {
            for (q in _state.value.queue) {
                if (saved[q.n] === q.change) continue
                putQueued(q.n, memilloJson.encodeToString(Change.serializer(), q.change))
                done += q
            }
        }
    }

    /** Sends the queue after a while, which begins again with each call. */
    private fun send(after: Duration) {
        val job = scope.launch {
            delay(after)
            due.value = true
            wake.trySend(Unit)
        }
        timer.getAndUpdate { job }?.cancel()
    }

    // --- The conversation with the server ---

    /** Stays in touch with the server until [stop]. For while the app is in front. */
    fun start() {
        val last = loop.value
        if (last?.isActive == true) return
        val job = scope.launch(start = CoroutineStart.LAZY) { run() }
        if (loop.compareAndSet(last, job)) {
            job.invokeOnCompletion { loop.compareAndSet(job, null) }
            job.start()
        } else {
            job.cancel()
        }
    }

    fun stop() {
        loop.value?.cancel()
    }

    /** The device has a connection again: no need to wait for the next try. */
    fun reconnected() {
        retry.trySend(Unit)
    }

    /**
     * Sends what's unsent and gets what's new, now. For pulling down, and for the platform's
     * background work while the app isn't open.
     */
    @Throws(MemilloException::class, CancellationException::class)
    suspend fun refresh() {
        interrupt()
        try {
            while (_state.value.queue.isNotEmpty()) push()
            take(server.pull(_state.value.epoch, _state.value.rev, 0), emptyList())
            worked()
        } catch (e: MemilloException) {
            failed(e)
            throw e
        } finally {
            exchange.unlock()
        }
    }

    /** Takes [exchange], the next in line, and ends the long wait of whoever has it. */
    private suspend fun interrupt() {
        val waker = scope.launch {
            while (true) {
                wake.trySend(Unit)
                delay(50.milliseconds)
            }
        }
        try {
            exchange.lock()
        } finally {
            waker.cancel()
        }
    }

    private suspend fun run() {
        var pause = 1.seconds
        while (true) {
            try {
                exchange.lock()
                try {
                    // An edit is in the queue before it's due, so none is missed here.
                    if (due.compareAndSet(true, false) && _state.value.queue.isNotEmpty()) {
                        push()
                        if (_state.value.queue.isNotEmpty()) due.value = true
                    } else {
                        val state = _state.value
                        untilWoken { server.pull(state.epoch, state.rev, if (state.loaded && !_status.value.offline) WAIT else 0) }
                            ?.let { take(it, emptyList()) }
                    }
                } finally {
                    exchange.unlock()
                }
                pause = 1.seconds
                worked()
            } catch (e: MemilloException) {
                if (_state.value.queue.isNotEmpty()) due.value = true
                failed(e)
                if (e is MemilloException.NotAllowed) return
                withTimeoutOrNull(pause) { retry.receive() }
                pause = minOf(pause * 2, 30.seconds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The database, most likely: nothing was taken, so the same is asked again.
                if (_state.value.queue.isNotEmpty()) due.value = true
                _status.update { it.copy(unsaved = true) }
                delay(pause)
                pause = minOf(pause * 2, 30.seconds)
            }
        }
    }

    private suspend fun <T : Any> untilWoken(ask: suspend () -> T): T? = coroutineScope {
        val answer = async { ask() }
        val woken = async { wake.receive() }
        val result = select {
            answer.onAwait { it }
            woken.onAwait { null }
        }
        answer.cancel()
        woken.cancel()
        result
    }

    private fun worked() = _status.update { it.copy(offline = false, problem = null) }

    private fun failed(e: MemilloException) {
        _status.update { it.copy(offline = true, problem = e) }
        if (e is MemilloException.NotAllowed) onNotAllowed()
    }

    private suspend fun push() {
        val state = _state.updateAndGet { it.send() }
        val sent = state.queue.take(state.sending)
        val answer = server.push(ToSend(state.epoch, state.rev, sent.map { it.change }))
        // Never take something else for an answer: the changes would be gone.
        if (answer.results.size != sent.size) throw MemilloException.Unreadable(null)
        take(answer, sent)
        val notices = answer.results.zip(sent).mapNotNull { (r, q) -> notice(r, q.change) }
        if (notices.isNotEmpty()) _notices.update { it + notices }
    }

    /** First into the database, as one transaction, and only then into the state: so a failure leaves both as they were. */
    private suspend fun take(answer: Changes, sent: List<Queued>) = withContext(NonCancellable) {
        store.run {
            if (answer.reset) deleteAllKept()
            fun <T> put(kind: Keeps<T>, rows: List<T>) = rows.forEach {
                putKept(kind.name, kind.id(it), kind.note(it), memilloJson.encodeToString(kind.type, it))
            }
            put(Keeps.notes, answer.notes)
            put(Keeps.items, answer.items)
            put(Keeps.sections, answer.sections)
            put(Keeps.members, answer.members)
            put(Keeps.labels, answer.labels)
            put(Keeps.reminders, answer.reminders)
            answer.gone.forEach(::deleteKept)
            for (q in sent) deleteQueued(q.n)
            putValue(EPOCH, answer.epoch)
            putValue(REV, answer.rev.toString())
            putValue(FORMAT, FORMAT_NOW)
        }
        _state.update { it.answered(answer, sent.size) }
        // Once more, as they may have been saved in between.
        store.write(after = { for (q in sent) saved -= q.n }) { for (q in sent) deleteQueued(q.n) }
    }

    private fun notice(r: Outcome, c: Change): Notice? {
        val note = c.set.note ?: if (c.type == "item" || c.type == "section" || c.type == "reminder") "" else c.row
        return when {
            r.copy != "" -> Notice(r.id, Notice.What.Copied, r.copy)
            r.status == "gone" -> Notice(r.id, Notice.What.Gone, note)
            r.status == "denied" -> Notice(r.id, Notice.What.Denied, note)
            r.status == "invalid" -> Notice(r.id, Notice.What.Refused, note, r.error)
            else -> null
        }
    }

    /** The user has seen it. */
    fun dismiss(notice: Notice) = _notices.update { it - notice }

    /** Stops, and forgets everything, also what's unsent. */
    internal suspend fun forget(user: String) {
        loop.value?.let {
            it.cancel()
            it.join()
        }
        timer.value?.cancel()
        interrupt()
        try {
            store.run {
                deleteAllKept()
                deleteQueue()
                deleteValue(EPOCH)
                deleteValue(REV)
                saved.clear()
            }
            store.scrub()
            _state.value = State(user)
            _notices.value = emptyList()
            due.value = false
            _status.update { it.copy(offline = false, problem = null) }
        } finally {
            exchange.unlock()
        }
    }

    internal companion object {
        private const val WAIT = 50
        private const val EPOCH = "epoch"
        private const val REV = "rev"
        private const val FORMAT = "format"

        /** Change it when the app begins to keep a field that it dropped before: then it asks for all rows again. */
        private const val FORMAT_NOW = "1"

        /** What was kept, when the app starts. */
        fun kept(store: Store, user: String): State {
            // With another format, the rows are still good to show, but asked for again.
            val known = store.value(FORMAT) == FORMAT_NOW
            val all = Kept()
            store.kept(all::add)
            val rows = Rows().with(all.changes())
            val queue = store.queue().map { (n, json) -> Queued(n, memilloJson.decodeFromString(Change.serializer(), json), true) }
            return State(
                user, if (known) store.value(EPOCH).orEmpty() else "", if (known) store.value(REV)?.toLongOrNull() ?: 0 else 0,
                rows, queue, queue.fold(rows) { r, q -> r.with(q.change, user) },
            )
        }
    }
}

/** How a kind of row is kept in the database. */
private class Keeps<T>(val name: String, val type: KSerializer<T>, val id: (T) -> String, val note: (T) -> String) {
    companion object {
        val notes = Keeps("note", Note.serializer(), { it.id }, { it.id })
        val items = Keeps("item", Item.serializer(), { it.id }, { it.note })
        val sections = Keeps("section", Section.serializer(), { it.id }, { it.note })
        val members = Keeps("member", Member.serializer(), { it.note }, { it.note })
        val labels = Keeps("label", Label.serializer(), { it.id }, { "" })
        val reminders = Keeps("reminder", Reminder.serializer(), { it.id }, { it.note })
    }
}

private class Kept {
    private val notes = mutableListOf<Note>()
    private val items = mutableListOf<Item>()
    private val sections = mutableListOf<Section>()
    private val members = mutableListOf<Member>()
    private val labels = mutableListOf<Label>()
    private val reminders = mutableListOf<Reminder>()

    fun add(kind: String, json: String) {
        when (kind) {
            Keeps.notes.name -> notes += memilloJson.decodeFromString(Keeps.notes.type, json)
            Keeps.items.name -> items += memilloJson.decodeFromString(Keeps.items.type, json)
            Keeps.sections.name -> sections += memilloJson.decodeFromString(Keeps.sections.type, json)
            Keeps.members.name -> members += memilloJson.decodeFromString(Keeps.members.type, json)
            Keeps.labels.name -> labels += memilloJson.decodeFromString(Keeps.labels.type, json)
            Keeps.reminders.name -> reminders += memilloJson.decodeFromString(Keeps.reminders.type, json)
        }
    }

    fun changes() = Changes("", 0, false, notes, items, sections, members, labels, reminders)
}
