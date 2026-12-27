// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.memillo.shared.api.MemilloException
import app.memillo.shared.model.Kind
import app.memillo.shared.notes.Editor
import app.memillo.shared.sync.Notice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.io.IOException

/** The app's side of docs/design/sync.md, with a server that does what the test wants. */
class SyncTest {
    @Test
    fun typingIsOneChangeUntilItMayBeSent() = test {
        val n = core.notes.create(Kind.Text)
        val text = core.notes.editor(n, Editor.Field.Text)
        val title = core.notes.editor(n, Editor.Field.Title)
        text.typed("a")
        text.typed("ab")
        title.typed("T")
        text.typed("abc")
        assertEquals(3, state.unsent)
        assertFailsWith<MemilloException.Unreachable> { core.sync.refresh() }
        text.typed("abcd") // the last one may have arrived
        text.typed("abcde")
        assertEquals(4, state.unsent)
        sync = { Fake.answer(it) }
        core.sync.refresh()
        val sent = asked.last { it.isNotEmpty() }
        assertEquals(listOf(null, "abc", null, "abcde"), sent.map { it.text("set", "body") })
        assertEquals(listOf(null, "", null, "abc"), sent.map { it.text("base") })
        assertEquals(asked.first().map { it.text("id") }, sent.take(3).map { it.text("id") }, "sent again with the same ids")
        assertEquals(0, state.unsent)
    }

    @Test
    fun unsentChangesSurvive() = test {
        val n = list()
        core.lists.addLines(n, "a\nb")
        val long = "é\"\n".repeat(400_000) // more than Android reads at once
        core.notes.setText(n, long)
        reopen()
        assertEquals("a b", open(n))
        assertEquals(long, state.rows.note(n)!!.body)
        core.notes.setText(n, "$long.")
        assertEquals(5, state.unsent, "one that was kept may have been sent")

        sync = { Fake.answer(it, rows = """, "notes": [{"id": "$n", "owner": "ana", "members": [], "kind": "list", "title": "Mine", "body": "x"}], "members": [{"note": "$n", "color": "teal"}]""") }
        core.sync.refresh()
        assertEquals(0, state.unsent)
        reopen()
        assertEquals("Mine", state.rows.note(n)!!.title)
        assertEquals("teal", state.rows.member(n).color)
        assertTrue(state.loaded && state.unsent == 0)
    }

    @Test
    fun onlyARealAnswerCounts() = test {
        list()
        for (bad in listOf("", "{}", "<html>", """{"epoch": "e", "rev": 1}""", """{"epoch": "e", "rev": 1, "results": []}""", """{"rev": 3, "results": [{"id": "x", "status": "ok"}]}""")) {
            sync = { 200 to bad }
            assertFailsWith<MemilloException.Unreadable>(bad) { core.sync.refresh() }
            assertEquals(1, state.unsent, bad)
        }
        sync = { 503 to """{"error": "the server is stopping"}""" }
        assertEquals(503, assertFailsWith<MemilloException.Refused> { core.sync.refresh() }.status)
        assertEquals(1, state.unsent)
        assertTrue(core.sync.status.value.offline)
    }

    @Test
    fun aFullDiskLosesNothing() = test {
        list()
        core.saved()
        driver.execute(null, "CREATE TRIGGER full BEFORE INSERT ON kept BEGIN SELECT RAISE(ABORT, 'full'); END", 0)
        sync = { Fake.answer(it, rows = """, "labels": [{"id": "l", "name": "x"}]""") }
        assertTrue(runCatching { core.sync.refresh() }.isFailure)
        assertEquals(1, state.unsent, "the answer couldn't be kept, so it wasn't taken")
        driver.execute(null, "DROP TRIGGER full", 0)
        core.sync.refresh()
        assertEquals(0 to 1, state.unsent to state.rows.labels.size)

        driver.execute(null, "CREATE TRIGGER full BEFORE INSERT ON queue BEGIN SELECT RAISE(ABORT, 'full'); END", 0)
        list()
        core.sync.status.first { it.unsaved }
        driver.execute(null, "DROP TRIGGER full", 0)
        list()
        core.sync.status.first { !it.unsaved }
        reopen()
        assertEquals(2, state.unsent, "the one that couldn't be saved was saved later")
    }

    @Test
    fun muchGoesInSeveralRequests() = test {
        repeat(5) { core.notes.setText(core.notes.create(Kind.Text), "x".repeat(1_900_000)) }
        sync = { Fake.answer(it) }
        core.sync.refresh()
        assertEquals(listOf(5, 4, 1), asked.map { it.size }.filter { it > 0 })
    }

    @Test
    fun whatWentWrongIsTold() = test {
        val n = list()
        sync = { c -> if (c.isEmpty()) Fake.answer(c) else 200 to """{"epoch": "e", "rev": 1, "results": [{"id": ${c[0]["id"]}, "status": "ok", "copy": "c1"}]}""" }
        core.sync.refresh()
        val copied = core.sync.notices.value.single()
        assertEquals(Notice.What.Copied to "c1", copied.what to copied.note)
        core.sync.dismiss(copied)
        core.notes.trash(n)
        sync = { Fake.answer(it, "denied") }
        core.sync.refresh()
        assertEquals(listOf(Notice.What.Denied), core.sync.notices.value.map { it.what })
    }

    @Test
    fun othersTextWhileTyping() = test {
        val n = core.notes.create(Kind.Text)
        val box = core.notes.editor(n, Editor.Field.Text)
        box.typed("one\ntwo")
        fun theirs(body: String) = Fake.answer(emptyList(), rows = """, "notes": [{"id": "$n", "owner": "ana", "body": "$body"}]""")
        sync = { if (it.isEmpty()) theirs("zero\\none\\ntwo") else Fake.answer(it) }
        core.sync.refresh()
        assertNull(box.incoming(state, "one\ntwo!", 5, 5), "the box has something that isn't saved yet")
        val shown = box.incoming(state, "one\ntwo", 5, 7)!!
        assertEquals("zero\none\ntwo", shown.text)
        assertEquals(10 to 12, shown.start to shown.end)
        assertNull(box.incoming(state, shown.text, 0, 0))
        box.typed("zero\none\ntwo\nthree")
        core.notes.setText(n, "x")
        assertEquals("x", box.incoming(state, "zero\none\ntwo\nthree", 3, 3)!!.text)
        assertFalse(box.typed("€".repeat(700_000)), "more than the server takes")
    }

    @Test
    fun theLoopSendsByItselfAndTriesAgain() = test {
        var waiting = CompletableDeferred<Unit>()
        sync = { if (it.isEmpty()) waiting.complete(Unit); Fake.answer(it) }
        core.sync.start()
        core.sync.start() // once is enough
        waiting.await()
        list()
        core.sync.state.first { it.unsent == 0 }
        sync = { throw IOException("offline") }
        list()
        core.sync.status.first { it.offline }
        sync = { Fake.answer(it) }
        core.sync.reconnected()
        core.sync.state.first { it.unsent == 0 }
        core.sync.status.first { !it.offline }
        repeat(20) {
            core.sync.stop()
            core.sync.start() // before the last one has ended
        }
        list()
        core.sync.state.first { it.unsent == 0 }
        core.sync.stop()
    }

    @Test
    fun signedOutElsewhere() = test {
        val n = list()
        core.lists.add(n, "kept")
        sync = { 401 to """{"error": "sign in"}""" }
        core.sync.start()
        core.account.session.first { it == Session.Ended }
        reopen()
        assertEquals("kept", open(n))
        user = """{"id": "u1", "name": "ana", "totp": true}"""
        assertEquals(SignedIn.Done, signIn())
        sync = { Fake.answer(it) }
        assertEquals(2, state.unsent)
        core.sync.refresh()
        assertEquals(0, state.unsent)
    }

    @Test
    fun anotherUserOnTheDevice() = test {
        val n = list()
        user = """{"id": "u2", "name": "ben"}"""
        val lose = assertIs<SignedIn.WouldLose>(signIn("ben"))
        assertEquals("ana" to 1, lose.user to lose.unsent)
        core.account.keep()
        core.account.replace()
        assertEquals("ana", core.account.user!!.name)
        signIn("ben")
        core.account.replace()
        assertNull(state.rows.note(n))
        assertEquals("ben" to 0, state.user to state.unsent)
        list()
        core.account.signOut()
        assertEquals(Session.None to null, core.account.session.value to secret.value)
        reopen()
        assertEquals(0 to Session.None, state.unsent to core.account.session.value)
        assertEquals("", core.account.server)
    }

    @Test
    fun editsFromManyThreads() = test {
        val n = list()
        sync = { Fake.answer(it) }
        coroutineScope {
            (0 until 8).map { t -> async(kotlinx.coroutines.Dispatchers.Default) { repeat(50) { core.lists.addAgain(n, "$t-$it") } } }.forEach { it.await() }
        }
        assertEquals(400, state.rows.items(n).size)
        assertEquals(401, state.unsent)
        delay(10)
        reopen()
        assertEquals(400, state.rows.items(n).size)
        assertEquals((1L..401L).toList(), state.queue.map { it.n })
    }

    @Test
    fun addresses() {
        for ((typed, want) in listOf(
            " notes.example.org " to "https://notes.example.org", "http://10.0.0.2:3070/" to "http://10.0.0.2:3070",
            "https://x.org/link?code=ABC" to "https://x.org", "x.org/memillo/" to "https://x.org/memillo",
        )) assertEquals(want, Account.address(typed))
    }
}
