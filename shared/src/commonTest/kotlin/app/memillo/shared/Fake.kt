// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.cash.sqldelight.db.SqlDriver
import app.memillo.shared.model.Kind
import app.memillo.shared.sync.State
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One device whose server says what the test wants; by default it can't be reached. */
class Fake(val driver: SqlDriver = memoryDriver(), val secret: MemorySecret = MemorySecret()) {
    var user = """{"id": "u1", "name": "ana"}"""

    /** Answers a sync request that has these changes. */
    var sync: (changes: List<JsonObject>) -> Pair<Int, String> = { throw IOException("offline") }
    val asked = mutableListOf<List<JsonObject>>()

    private val engine = MockEngine { request ->
        val (status, body) = when (request.url.encodedPath) {
            "/api/token" -> 200 to """{"token": "t"}"""
            "/api/me" -> 200 to user
            "/api/sync" -> {
                val text = request.body.toByteArray().decodeToString()
                val changes = if (text == "") emptyList() else Json.parseToJsonElement(text).jsonObject["changes"]!!.jsonArray.map { it.jsonObject }
                asked += changes
                sync(changes)
            }
            else -> 404 to """{"error": "not found"}"""
        }
        respond(body, HttpStatusCode.fromValue(status))
    }
    private lateinit var scope: CoroutineScope
    lateinit var core: Core
    var time = 1_800_000_000_000

    suspend fun open() {
        scope = CoroutineScope(Dispatchers.Default + Job())
        core = Core.open(driver, engine, secret, scope, now = { time++ })
    }

    /** The app is ended and opened again: what's in memory is gone. */
    suspend fun reopen() {
        core.saved()
        kill()
        open()
    }

    suspend fun kill() = scope.coroutineContext.job.cancelAndJoin()

    suspend fun signIn(name: String = "ana") = core.account.signIn("notes.example.org", name, "password", "", "test")

    val state: State get() = core.sync.state.value
    fun list(): String = core.notes.create(Kind.List)
    fun open(note: String): String = core.lists.contents(state, note).open.joinToString(" ") {
        when (it) {
            is app.memillo.shared.lists.Line.Head -> "[${it.section.name}]"
            is app.memillo.shared.lists.Line.Entry -> (if (it.sub) ">" else "") + it.item.text
        }
    }

    companion object {
        fun answer(changes: List<JsonObject>, status: String = "ok", rows: String = "") =
            200 to """{"epoch": "e", "rev": 1, "results": [${changes.joinToString { """{"id": ${it["id"]}, "status": "$status"}""" }}]$rows}"""
    }
}

fun JsonObject.text(vararg path: String): String? = path.dropLast(1).fold(this) { o, n -> o[n]!!.jsonObject }[path.last()]?.jsonPrimitive?.content

fun test(what: suspend Fake.() -> Unit) = runBlocking {
    withTimeout(30_000) {
        val fake = Fake()
        fake.open()
        fake.signIn()
        try {
            fake.what()
        } finally {
            fake.kill()
        }
    }
}
