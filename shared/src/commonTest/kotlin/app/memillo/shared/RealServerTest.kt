// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.cash.sqldelight.db.SqlDriver
import app.memillo.shared.api.Exchange
import app.memillo.shared.api.MemilloException
import app.memillo.shared.model.Changes
import app.memillo.shared.model.Kind
import app.memillo.shared.model.Rows
import app.memillo.shared.model.ToSend
import app.memillo.shared.notes.Editor
import app.memillo.shared.sync.Notice
import app.memillo.shared.sync.newId
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException

/** Against a real server, which tools/test-core.sh starts. Its users are ana and ben. */
class RealServerTest {
    private val url = environment("MEMILLO_URL").orEmpty()

    private class Lost : IOException("lost")

    /** An app on a device, with a connection that loses [lost] of 100 questions, and as many answers. */
    private inner class Phone(val user: String, val name: String, val random: Random) {
        private val driver: SqlDriver = memoryDriver()
        private val secret = MemorySecret()
        private lateinit var scope: CoroutineScope
        lateinit var core: Core
        var lost = 0
        val shown get() = core.sync.state.value.rows

        suspend fun open() {
            scope = CoroutineScope(Dispatchers.Default + Job())
            core = Core.open(driver, realEngine(), secret, scope, Dispatchers.Default, { kotlin.time.Clock.System.now().toEpochMilliseconds() }) { real ->
                object : Exchange {
                    override suspend fun push(what: ToSend) = lossy { real.push(what) }
                    override suspend fun pull(epoch: String, after: Long, wait: Int) = lossy { real.pull(epoch, after, wait) }
                }
            }
        }

        private suspend fun lossy(ask: suspend () -> Changes): Changes {
            if (random.nextInt(100) < lost) throw MemilloException.Unreachable(Lost())
            val answer = ask()
            if (random.nextInt(100) < lost) throw MemilloException.Unreachable(Lost())
            return answer
        }

        suspend fun signIn() = assertEquals(SignedIn.Done, core.account.signIn(url, user, "password", "", name))

        suspend fun close() = scope.coroutineContext.job.cancelAndJoin()

        suspend fun restart() {
            val before = canonical(shown)
            val unsent = core.sync.state.value.unsent
            core.saved()
            close()
            open()
            assertEquals(unsent, core.sync.state.value.unsent)
            assertEquals(before, canonical(shown), "a restart changed what $name shows")
        }

        suspend fun sync() {
            try {
                core.sync.refresh()
            } catch (e: MemilloException.Unreachable) {
                if (e.cause !is Lost) throw e
            }
        }
    }

    private fun canonical(rows: Rows): String = buildString {
        for (n in rows.notes.sortedBy { it.id }) {
            appendLine(n).appendLine(rows.member(n.id).let { it.copy(labels = it.labels.sorted()) })
            appendLine(rows.items(n.id)).appendLine(rows.sections(n.id)).appendLine(rows.reminders(n.id).sortedBy { it.id })
        }
        appendLine(rows.labels)
    }

    private fun real(what: suspend CoroutineScope.() -> Unit) {
        if (url == "") return println("No MEMILLO_URL: not tested against a server")
        runBlocking { withTimeout(60.seconds) { what() } }
    }

    @Test
    fun randomEditsFromFourPhones() = real {
        val seed = Random.nextInt()
        val random = Random(seed)
        val phones = listOf("ana", "ana", "ben", "ben").mapIndexed { i, user -> Phone(user, "$user ${i % 2 + 1}", random) }
        for (p in phones) {
            p.open()
            p.signIn()
            p.lost = 12
        }
        val run = newId().takeLast(8)
        var count = 0
        fun line(p: Phone) = "$run line ${++count} by ${p.name}"
        val written = mutableMapOf<String, String>() // each line, and the note it was typed in
        val removed = mutableSetOf<String>()
        val copies = mutableMapOf<String, MutableList<String>>() // by the note that the copy is of

        fun type(p: Phone, id: String) {
            val now = p.shown.note(id)!!.body
            val lines = if (now == "") mutableListOf() else now.split('\n').toMutableList()
            val at = random.nextInt(lines.size + 1)
            val fresh = line(p)
            if (random.nextInt(4) > 0 || at == lines.size) {
                lines.add(at, fresh)
                written[fresh] = id
            } else {
                removed += lines[at]
                if (random.nextBoolean()) {
                    lines[at] = fresh
                    written[fresh] = id
                } else {
                    lines.removeAt(at)
                }
            }
            val editor = p.core.notes.editor(id, Editor.Field.Text)
            assertTrue(editor.typed(lines.joinToString("\n")))
        }

        fun edit(p: Phone) {
            val (notes, lists) = p.core.notes to p.core.lists
            val ids = p.shown.notes.filter { n -> n.trashed == 0L }.map { it.id }.sorted()
            val dice = random.nextInt(100)
            if (ids.isEmpty() || dice < 4) return type(p, notes.create(Kind.Text))
            val id = ids.random(random)
            val items = p.shown.items(id)
            val sections = p.shown.sections(id)
            val own = notes.isOwner(id)
            when {
                dice < 45 -> type(p, id)
                dice < 50 -> notes.editor(id, Editor.Field.Title).typed(line(p))
                dice < 62 -> lists.addLines(id, List(random.nextInt(3) + 1) { "item ${random.nextInt(30)}" }.joinToString("\n"), sections.randomOrNull(random)?.id ?: "")
                dice < 70 && items.isNotEmpty() -> lists.check(items.random(random).id, random.nextBoolean())
                dice < 76 && items.isNotEmpty() -> lists.move(items.random(random).id, random.nextInt(items.size + 1), random.nextBoolean())
                dice < 79 && items.isNotEmpty() -> lists.delete(items.random(random).id).let { if (random.nextBoolean()) it.undo() }
                dice < 81 -> lists.addSection(id, "S${random.nextInt(9)}")
                dice < 82 && sections.isNotEmpty() -> lists.deleteSection(sections.random(random).id)
                dice < 84 -> notes.pin(id, random.nextBoolean())
                dice < 86 -> notes.color(id, listOf("", "red", "teal").random(random))
                dice < 89 -> notes.label(id, notes.newLabel("L${random.nextInt(4)}"), random.nextInt(3) > 0)
                dice < 90 && p.shown.labels.isNotEmpty() -> notes.deleteLabel(p.shown.labels.random(random).id)
                dice < 92 -> p.core.reminders.set(id, "", 1_900_000_000_000 + random.nextInt(1000))
                dice < 97 && own -> notes.share(id, if (p.user == "ana") "ben" else "ana")
                dice < 98 && own -> p.shown.note(id)!!.members.forEach { notes.unshare(id, it) }
                dice < 99 && !own -> notes.leave(id)
            }
        }

        fun take(p: Phone) {
            for (n in p.core.sync.notices.value) {
                if (n.what == Notice.What.Refused) throw AssertionError("seed $seed: ${n.message}")
                p.core.sync.dismiss(n)
            }
        }
        val end = TimeSource.Monotonic.markNow() + 15.seconds
        var steps = 0
        while (steps < 4000 && end.hasNotPassedNow()) {
            steps++
            val p = phones.random(random)
            if (random.nextInt(150) == 0) p.restart() else if (random.nextInt(3) > 0) edit(p) else p.sync()
            take(p)
        }
        for (p in phones) p.lost = 0
        repeat(3) { for (p in phones) p.sync() }

        val bodies = mutableListOf<String>()
        for (user in listOf("ana", "ben")) {
            val fresh = Phone(user, "fresh", random)
            fresh.open()
            fresh.signIn()
            fresh.sync()
            for (p in phones) if (p.user == user) {
                take(p)
                assertEquals(0, p.core.sync.state.value.unsent)
                assertEquals(canonical(fresh.shown), canonical(p.shown), "seed $seed: ${p.name} differs from a new phone")
            }
            for (n in fresh.shown.notes) {
                bodies += n.body
                if (n.copyOf != "") copies.getOrPut(n.copyOf) { mutableListOf() } += n.body
            }
            fresh.close()
        }
        val there = bodies.flatMapTo(HashSet()) { it.split('\n') }
        val kept = written.keys - removed
        val gone = kept.filter { it !in there }
        assertTrue(gone.isEmpty(), "seed $seed: lost ${gone.size} of ${kept.size}: ${gone.take(5)}")
        println("$steps steps: ${kept.size} lines kept, ${copies.size} notes with copies, seed $seed")
        assertTrue(kept.size > 100)
        for (p in phones) p.close()
    }

    @Test
    fun anotherPhoneSeesItSoon() = real {
        val (a, b) = List(2) { Phone("ana", "live $it", Random) }
        for (p in listOf(a, b)) {
            p.open()
            p.signIn()
            p.core.sync.start()
            p.core.sync.state.first { it.loaded }
        }
        kotlinx.coroutines.delay(500) // both wait by now
        val note = a.core.notes.create(Kind.List)
        val start = TimeSource.Monotonic.markNow()
        a.core.lists.add(note, "Milk")
        b.core.sync.state.first { s -> s.rows.items(note).any { it.text == "Milk" } }
        val took = start.elapsedNow()
        println("Seen after $took")
        assertTrue(took < 2.seconds, "SYNC-3: $took")
        val pulled = TimeSource.Monotonic.markNow()
        b.core.sync.refresh()
        assertTrue(pulled.elapsedNow() < 2.seconds, "pulling down waited for the long poll")

        // Signed out from the other phone: it ends, and its unsent text stays.
        val device = a.core.account.devices().first { it.name == "live 1" }
        a.core.account.signOut(device)
        b.core.account.session.first { it == Session.Ended }
        a.core.account.signOut()
        for (p in listOf(a, b)) p.close()
    }

    @Test
    fun signingInWithACode() = real {
        val old = Phone("ana", "old", Random)
        old.open()
        old.signIn()
        val new = Phone("ana", "new", Random)
        new.open()
        val code = new.core.account.newCode(url, "new")
        assertTrue(code.url.startsWith("$url/link?code="), code.url)
        coroutineScope {
            val waiting = async { new.core.account.signIn(code) }
            val token = old.core.account.access().token
            HttpClient(realEngine()).use { http ->
                http.post("$url/api/link/${code.code}") {
                    header("Authorization", "Bearer $token")
                    setBody("{}")
                }
            }
            assertEquals(SignedIn.Done, waiting.await())
        }
        assertEquals("ana", new.core.account.user?.name)
        val wrong = runCatching { new.core.account.signIn(url, "ana", "wrong", "", "x") }.exceptionOrNull()
        assertIs<MemilloException.NotAllowed>(wrong)
        val note = new.core.notes.create(Kind.Text)
        for (text in listOf("one", "two")) {
            new.core.notes.setText(note, text)
            new.core.sync.refresh()
        }
        assertTrue(new.core.notes.versions(note).any { it.body == "one" })
        for (p in listOf(old, new)) p.close()
    }
}
