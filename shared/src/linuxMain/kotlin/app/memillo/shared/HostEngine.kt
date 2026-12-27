// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

@file:OptIn(InternalAPI::class)

package app.memillo.shared

import app.memillo.shared.api.memilloJson
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.callContext
import io.ktor.client.engine.mergeHeaders
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headers
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Has the app make the core's web requests, with the system's TLS: [fetch] is given a number and the
 * request, or null to cancel it. Everything asked for is small, so an answer comes in one piece.
 * Redirects are left to Ktor, as are timeouts of the whole.
 */
internal class HostEngine(private val fetch: (Long, JsonObject?) -> Unit) : HttpClientEngineBase("memillo-host") {
    override val config = HttpClientEngineConfig()
    override val supportedCapabilities = setOf(HttpTimeoutCapability)
    override val dispatcher = Dispatchers.Default

    private val asking = Mutex()
    private var shut = false

    /** Once this returns, the app isn't asked for anything more. */
    suspend fun shut() {
        asking.withLock { shut = true }
        close()
    }

    override suspend fun execute(data: HttpRequestData): HttpResponseData {
        val headers = buildMap { mergeHeaders(data.headers, data.body) { name, value -> put(name, JsonPrimitive(value)) } }
        val timeout = data.getCapabilityOrNull(HttpTimeoutCapability)
        val request = buildJsonObject {
            put("method", data.method.value)
            put("url", data.url.toString())
            put("headers", JsonObject(headers))
            put(
                "body",
                when (val body = data.body) {
                    is OutgoingContent.NoContent -> null
                    is OutgoingContent.ByteArrayContent -> body.bytes().decodeToString()
                    else -> throw IOException("Can't send ${body::class}")
                },
            )
            put("connectTimeout", timeout?.connectTimeoutMillis)
            put("socketTimeout", timeout?.socketTimeoutMillis)
        }
        val answer = CompletableDeferred<Fetched>()
        val id = last.updateAndGet { it + 1 }
        waiting.update { it + (id to answer) }
        val fetched = try {
            ask(id, request)
            answer.await()
        } finally {
            if (id in waiting.getAndUpdate { it - id }) withContext(NonCancellable) { ask(id, null) }
        }
        return HttpResponseData(
            HttpStatusCode.fromValue(fetched.status),
            GMTDate(),
            headers { fetched.headers.forEach { (name, value) -> append(name, value) } },
            HttpProtocolVersion.HTTP_1_1,
            ByteReadChannel(fetched.body),
            callContext(),
        )
    }

    private suspend fun ask(id: Long, request: JsonObject?) = asking.withLock {
        if (!shut) fetch(id, request) else if (request != null) throw IOException("closed")
    }

    private class Fetched(val status: Int, val headers: Map<String, String>, val body: ByteArray)

    /** Shared by every core, so that an answer that comes after its core was closed does no harm. */
    companion object {
        private val last = MutableStateFlow(0L)
        private val waiting = MutableStateFlow(emptyMap<Long, CompletableDeferred<Fetched>>())

        /** The app's answer: `about` has "status" and "headers", or an "error". */
        fun fetched(id: Long, about: String, body: ByteArray) {
            val answer = waiting.getAndUpdate { it - id }[id] ?: return
            try {
                val said = memilloJson.parseToJsonElement(about).jsonObject
                val error = said["error"]
                if (error != null) throw IOException(error.jsonPrimitive.content)
                val headers = said.getValue("headers").jsonObject.mapValues { it.value.jsonPrimitive.content }
                answer.complete(Fetched(said.getValue("status").jsonPrimitive.int, headers, body))
            } catch (e: Exception) {
                answer.completeExceptionally(e)
            }
        }
    }
}
