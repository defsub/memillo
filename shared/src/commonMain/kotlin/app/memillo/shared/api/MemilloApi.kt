// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.api

import app.memillo.shared.model.Changes
import app.memillo.shared.model.ToSend
import app.memillo.shared.model.User
import app.memillo.shared.model.Version
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@OptIn(ExperimentalSerializationApi::class)
internal val memilloJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}

/** What sync needs of the server; the tests put a bad connection in between. */
internal interface Exchange {
    suspend fun push(what: ToSend): Changes

    /** What changed after [after]; if nothing, waits up to [wait] seconds. */
    suspend fun pull(epoch: String, after: Long, wait: Int): Changes
}

/** A signed-in device, or a script's token. */
@Serializable
data class Device(
    val id: String,
    val name: String = "",
    val kind: String = "device",
    val created: Long = 0,
    val seen: Long = 0,
    val current: Boolean = false,
)

@Serializable
internal data class NewCode(
    val code: String,
    val secret: String,
    @SerialName("expires_in") val expiresIn: Int = 600,
    val interval: Int = 3,
)

@Serializable
internal data class TokenRequest(
    val secret: String? = null,
    val user: String? = null,
    val password: String? = null,
    val passcode: String? = null,
    val device: String? = null,
)

@Serializable
internal data class TokenAnswer(val token: String = "", val passcode: Boolean = false, val pending: Boolean = false)

@Serializable
private data class Failure(val error: String = "")

/** Where the server is, and the token. Read anew for each request. */
internal class Access(val server: String, val token: String)

internal class MemilloApi(engine: HttpClientEngine, private val access: () -> Access) : Exchange {
    private val client = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) { connectTimeoutMillis = 10_000 }
    }

    override suspend fun push(what: ToSend): Changes =
        call("POST", "sync", Changes.serializer(), memilloJson.encodeToString(what), seconds = 120)

    override suspend fun pull(epoch: String, after: Long, wait: Int): Changes =
        call("GET", "sync?epoch=$epoch&after=$after&wait=$wait", Changes.serializer(), seconds = 60 + wait)

    suspend fun me(access: Access): User = call("GET", "me", User.serializer(), access = access)
    suspend fun versions(note: String): List<Version> = call("GET", "notes/$note/versions", ListSerializer(Version.serializer()))
    suspend fun devices(): List<Device> = call("GET", "devices", ListSerializer(Device.serializer()))

    suspend fun signOut(device: String) {
        call("DELETE", "devices/$device", null)
    }

    suspend fun signOut() {
        call("DELETE", "token", null)
    }

    suspend fun code(server: String, device: String): NewCode =
        call("POST", "code", NewCode.serializer(), memilloJson.encodeToString(TokenRequest(device = device)), access = Access(server, ""))

    suspend fun token(server: String, request: TokenRequest): TokenAnswer =
        call("POST", "token", TokenAnswer.serializer(), memilloJson.encodeToString(request), access = Access(server, ""))

    private suspend fun call(method: String, path: String, type: Nothing?, access: Access = access()) {
        text(method, path, null, 30, access)
    }

    private suspend fun <T> call(
        method: String, path: String, type: KSerializer<T>, body: String? = null, seconds: Int = 30, access: Access = access(),
    ): T {
        val text = text(method, path, body, seconds, access)
        return try {
            memilloJson.decodeFromString(type, text)
        } catch (e: IllegalArgumentException) {
            throw MemilloException.Unreadable(e)
        }
    }

    private suspend fun text(method: String, path: String, body: String?, seconds: Int, access: Access): String {
        val (status, text) = try {
            val answer = client.request("${access.server}/api/$path") {
                this.method = HttpMethod(method)
                timeout {
                    requestTimeoutMillis = seconds * 1000L
                    socketTimeoutMillis = seconds * 1000L
                }
                if (access.token != "") header("Authorization", "Bearer ${access.token}")
                if (body != null) {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            answer.status to answer.bodyAsText()
        } catch (e: CancellationException) {
            // A timeout may come as one of these too: only a real one may end the caller.
            currentCoroutineContext().ensureActive()
            throw MemilloException.Unreachable(e)
        } catch (e: Exception) {
            throw MemilloException.Unreachable(e)
        }
        if (status.isSuccess()) return text
        if (status.value == 401) throw MemilloException.NotAllowed()
        val reason = runCatching { memilloJson.decodeFromString(Failure.serializer(), text).error }.getOrDefault("")
        throw MemilloException.Refused(status.value, reason.ifEmpty { "the server answered ${status.value}" })
    }
}
