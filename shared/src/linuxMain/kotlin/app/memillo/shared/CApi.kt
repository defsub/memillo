// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package app.memillo.shared

import app.memillo.shared.api.MemilloException
import app.memillo.shared.api.memilloJson
import app.memillo.shared.settings.SecretStore
import kotlin.coroutines.cancellation.CancellationException
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.CName
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import platform.posix.free
import platform.posix.strdup

// The core for C and C++. What each function does and promises is in linux/core/memillo.h, which has to
// change along with this file.

private typealias Text = CPointer<ByteVar>
private typealias Fetch = CPointer<CFunction<(COpaquePointer?, Long, Text?) -> Unit>>
private typealias Say = CPointer<CFunction<(COpaquePointer?, Long, Text?, Text?) -> Unit>>

private const val TOKEN_CHANGED = 0L

private class Connection(folder: String, token: String?, private val say: Say, private val fetch: Fetch, private val context: COpaquePointer?) {
    private val secrets = object : SecretStore {
        override fun get() = token
        override fun set(value: String?) = say(TOKEN_CHANGED, JsonPrimitive(value))
    }
    private val linux = runBlocking {
        LinuxCore.open(folder, secrets, HostEngine { id, request -> memScoped { fetch(context, id, request?.toString()?.cstr?.ptr) } })
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = MutableStateFlow(emptyMap<Long, Job>())
    private val data = AppData(linux.core)

    fun `do`(name: String, arguments: String?): String = try {
        buildJsonObject { put("value", data.now(name, asked(arguments))) }
    } catch (e: Exception) {
        buildJsonObject { put("error", e.toJson()) }
    }.toString()

    fun ask(id: Long, name: String, arguments: String?) = run(id) { say(id, data.answer(name, asked(arguments))) }
    fun follow(id: Long, name: String, arguments: String?) = run(id) { data.value(name, asked(arguments)).collect { say(id, it) } }

    fun cancel(id: Long) {
        jobs.getAndUpdate { it - id }[id]?.cancel()
    }

    fun close() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
        linux.close()
    }

    private fun asked(arguments: String?) = Asked(arguments?.let { memilloJson.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap()))

    /** An exception that got away would end the whole app, so each is an answer instead. */
    private fun run(id: Long, work: suspend () -> Unit) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                say(id, null, e.toJson())
            }
        }
        jobs.getAndUpdate { it + (id to job) }[id]?.cancel()
        job.invokeOnCompletion { jobs.update { if (it[id] === job) it - id else it } }
        job.start()
    }

    private fun say(id: Long, value: JsonElement?, error: JsonElement? = null) = memScoped {
        say(context, id, value?.toString()?.cstr?.ptr, error?.toString()?.cstr?.ptr)
    }
}

internal fun Throwable.toJson(): JsonObject = buildJsonObject {
    val e = this@toJson
    val kind = when (e) {
        is MemilloException.NotAllowed -> "notAllowed"
        is MemilloException.Refused -> "refused"
        is MemilloException.Unreachable -> "unreachable"
        is MemilloException.Unreadable -> "unreadable"
        else -> "bug"
    }
    put("kind", kind)
    if (e is MemilloException.Refused) put("status", e.status)
    put("message", e.message ?: e.toString())
}

private fun COpaquePointer.connection() = asStableRef<Connection>().get()

@CName("memillo_open")
fun memilloOpen(folder: Text, token: Text?, say: Say, fetch: Fetch, context: COpaquePointer?): COpaquePointer? = try {
    StableRef.create(Connection(folder.toKString(), token?.toKString(), say, fetch, context)).asCPointer()
} catch (e: Throwable) {
    println("Memillo can't open ${folder.toKString()}: $e")
    null
}

@CName("memillo_do")
fun memilloDo(core: COpaquePointer, name: Text, arguments: Text?): Text? =
    strdup(core.connection().`do`(name.toKString(), arguments?.toKString()))

@CName("memillo_free")
fun memilloFree(text: Text?) = free(text)

@CName("memillo_ask")
fun memilloAsk(core: COpaquePointer, id: Long, name: Text, arguments: Text?) = core.connection().ask(id, name.toKString(), arguments?.toKString())

@CName("memillo_follow")
fun memilloFollow(core: COpaquePointer, id: Long, name: Text, arguments: Text?) =
    core.connection().follow(id, name.toKString(), arguments?.toKString())

@CName("memillo_cancel")
fun memilloCancel(core: COpaquePointer, id: Long) = core.connection().cancel(id)

@CName("memillo_fetched")
fun memilloFetched(id: Long, about: Text, body: Text?, length: Long) =
    HostEngine.fetched(id, about.toKString(), body?.readBytes(length.toInt()) ?: ByteArray(0))

@CName("memillo_close")
fun memilloClose(core: COpaquePointer) {
    val ref = core.asStableRef<Connection>()
    ref.get().close()
    ref.dispose()
}
