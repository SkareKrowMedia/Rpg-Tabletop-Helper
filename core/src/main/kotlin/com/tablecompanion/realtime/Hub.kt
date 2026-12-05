package com.tablecompanion.realtime

import io.ktor.websocket.Frame
import io.ktor.server.websocket.DefaultWebSocketServerSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class WsEvent(
    val type: String,
    val scopes: List<String> = emptyList(),
    val message: String? = null,
)

/**
 * Live updates. Events carry the scopes that changed; clients re-fetch those
 * endpoints, so visibility stays enforced by the server queries rather than the socket.
 */
class Hub(private val json: Json) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clients = ConcurrentHashMap.newKeySet<Client>()

    class Client(
        val ws: DefaultWebSocketServerSession,
        val playerId: Long?,
        val isGm: Boolean,
    )

    fun register(client: Client) {
        clients += client
    }

    fun unregister(client: Client) {
        clients -= client
    }

    fun connectedPlayerIds(): Set<Long> = clients.mapNotNull { it.playerId }.toSet()

    fun emit(type: String, vararg scopes: String) {
        val payload = json.encodeToString(WsEvent.serializer(), WsEvent(type, scopes.toList()))
        clients.forEach { client ->
            if (client.isGm) return@forEach
            send(client, payload)
        }
    }

    fun emitAll(type: String, vararg scopes: String) {
        val payload = json.encodeToString(WsEvent.serializer(), WsEvent(type, scopes.toList()))
        clients.forEach { client -> send(client, payload) }
    }

    fun emitGm(type: String, vararg scopes: String) {
        val payload = json.encodeToString(WsEvent.serializer(), WsEvent(type, scopes.toList()))
        clients.filter { it.isGm }.forEach { client -> send(client, payload) }
    }

    /** Sends an event to a single player's connected clients (e.g. the one being kicked). */
    fun emitToPlayer(playerId: Long, type: String, vararg scopes: String) {
        val payload = json.encodeToString(WsEvent.serializer(), WsEvent(type, scopes.toList()))
        clients.forEach { client ->
            if (client.playerId == playerId) send(client, payload)
        }
    }

    private fun send(client: Client, payload: String) {
        scope.launch {
            runCatching { client.ws.send(Frame.Text(payload)) }
        }
    }
}
