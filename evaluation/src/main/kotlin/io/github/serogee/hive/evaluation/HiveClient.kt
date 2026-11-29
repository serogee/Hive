package io.github.serogee.hive.evaluation

import io.github.serogee.hive.core.api.AnswerReceipt
import io.github.serogee.hive.core.api.ApiError
import io.github.serogee.hive.core.api.ApiPaths
import io.github.serogee.hive.core.api.CreateRoomRequest
import io.github.serogee.hive.core.api.HealthResponse
import io.github.serogee.hive.core.api.HiveJson
import io.github.serogee.hive.core.api.HostCommand
import io.github.serogee.hive.core.api.JoinRoomRequest
import io.github.serogee.hive.core.api.Membership
import io.github.serogee.hive.core.api.RoomEvent
import io.github.serogee.hive.core.api.RoomResults
import io.github.serogee.hive.core.api.RoomState
import io.github.serogee.hive.core.api.SubmitAnswerRequest
import io.github.serogee.hive.core.model.RoomId
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** A request that the server refused or that did not finish. The message never holds a token. */
class TrialException(message: String) : RuntimeException(message)

/**
 * The HTTP and WebSocket calls that the app makes, for one server. A signed-in Host passes its
 * [bearer] token; Players and phone hosts pass none.
 */
class HiveClient(
    val baseUrl: String,
    private val bearer: String? = null,
    connectTimeoutMillis: Long = 3_000,
) : Closeable {
    val http = HttpClient(OkHttp) {
        expectSuccess = false
        install(WebSockets) { pingIntervalMillis = 15_000 }
        install(HttpTimeout) {
            requestTimeoutMillis = TIMEOUT_MILLIS
            this.connectTimeoutMillis = connectTimeoutMillis
            socketTimeoutMillis = TIMEOUT_MILLIS
        }
    }

    private suspend fun <T> call(
        method: HttpMethod,
        path: String,
        serializer: KSerializer<T>,
        participant: String? = null,
        body: String? = null,
    ): T {
        val response = http.request(baseUrl + path) {
            this.method = method
            bearer?.let { bearerAuth(it) }
            participant?.let { header(ApiPaths.PARTICIPANT_TOKEN_HEADER, it) }
            if (body != null) setBody(TextContent(body, ContentType.Application.Json))
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val error = runCatching { HiveJson.decodeFromString(ApiError.serializer(), text) }.getOrNull()
            throw TrialException(error?.let { "${it.code}: ${it.message}" } ?: "HTTP ${response.status.value}")
        }
        return HiveJson.decodeFromString(serializer, text)
    }

    private fun <T> json(serializer: KSerializer<T>, value: T) = HiveJson.encodeToString(serializer, value)

    suspend fun health(): HealthResponse = call(HttpMethod.Get, ApiPaths.HEALTH, HealthResponse.serializer())

    /** The health reply as JSON, to read fields that a newer server may add, such as a version. */
    suspend fun healthJson(): JsonObject = call(HttpMethod.Get, ApiPaths.HEALTH, JsonObject.serializer()).jsonObject

    suspend fun createRoom(request: CreateRoomRequest): Membership =
        call(HttpMethod.Post, ApiPaths.ROOMS, Membership.serializer(), body = json(CreateRoomRequest.serializer(), request))

    suspend fun join(roomId: RoomId, name: String): Membership = call(
        HttpMethod.Post,
        ApiPaths.participants(roomId.value),
        Membership.serializer(),
        body = json(JoinRoomRequest.serializer(), JoinRoomRequest(name, asGuest = true)),
    )

    suspend fun state(roomId: RoomId, participant: String): RoomState =
        call(HttpMethod.Get, ApiPaths.state(roomId.value), RoomState.serializer(), participant)

    suspend fun command(roomId: RoomId, participant: String, command: HostCommand): RoomState = call(
        HttpMethod.Post,
        ApiPaths.commands(roomId.value),
        RoomState.serializer(),
        participant,
        json(HostCommand.serializer(), command),
    )

    suspend fun answer(roomId: RoomId, participant: String, request: SubmitAnswerRequest): AnswerReceipt = call(
        HttpMethod.Post,
        ApiPaths.answers(roomId.value),
        AnswerReceipt.serializer(),
        participant,
        json(SubmitAnswerRequest.serializer(), request),
    )

    suspend fun results(roomId: RoomId, participant: String): RoomResults =
        call(HttpMethod.Get, ApiPaths.results(roomId.value), RoomResults.serializer(), participant)

    /** Opens the room's WebSocket as the participant with [participant] as reconnect credential. */
    suspend fun events(roomId: RoomId, participant: String): DefaultClientWebSocketSession {
        val url = baseUrl.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + ApiPaths.events(roomId.value)
        return http.webSocketSession(url) {
            bearer?.let { bearerAuth(it) }
            header(ApiPaths.PARTICIPANT_TOKEN_HEADER, participant)
        }
    }

    override fun close() = http.close()

    companion object {
        /** Each measurement fails after this long. */
        const val TIMEOUT_MILLIS = 10_000L
    }
}

/** One open room WebSocket. Every event goes to [events] in the order it arrived. */
class EventStream private constructor(private val session: DefaultClientWebSocketSession, scope: CoroutineScope) {
    val events = Channel<RoomEvent>(Channel.UNLIMITED)

    private val reader: Job = scope.launch {
        try {
            for (frame in session.incoming) {
                if (frame !is Frame.Text) continue
                val event = runCatching { HiveJson.decodeFromString(RoomEvent.serializer(), frame.readText()) }.getOrNull() ?: continue
                events.send(event)
            }
        } finally {
            events.close()
        }
    }

    /** Waits for the first event that [match] accepts, and drops the events before it. */
    suspend fun <T : RoomEvent> await(timeoutMillis: Long = HiveClient.TIMEOUT_MILLIS, match: (RoomEvent) -> T?): T =
        withTimeout(timeoutMillis) {
            var found: T? = null
            while (found == null) found = match(events.receive())
            found
        }

    /** Drops the connection at once, as when the network goes away. */
    fun drop() {
        reader.cancel()
        session.cancel()
    }

    companion object {
        /** Opens the WebSocket and waits for its first event, which says the stream is live. */
        suspend fun open(scope: CoroutineScope, client: HiveClient, roomId: RoomId, participant: String): EventStream {
            val stream = EventStream(client.events(roomId, participant), scope)
            try {
                stream.await { it as? RoomEvent.Subscribed }
            } catch (e: Exception) {
                stream.drop()
                throw e
            }
            return stream
        }
    }
}
