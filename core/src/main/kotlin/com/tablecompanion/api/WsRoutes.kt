package com.tablecompanion.api

import com.tablecompanion.auth.Tokens
import com.tablecompanion.realtime.Hub
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.CloseReason
import io.ktor.websocket.close
import io.ktor.websocket.readText

fun Route.wsRoutes(api: Api) {
    webSocket("/ws") {
        // Only this host's own page may listen: the socket is the live feed of the whole
        // table, and it is not guarded by cookies alone.
        if (!call.fromSameOrigin()) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Not this host's page"))
            return@webSocket
        }

        val isGm = call.isGm(api)
        val token = call.request.cookies[PLAYER_COOKIE]
        val device = token?.let { api.store.players.deviceByHash(Tokens.sha256(it)) }
        val player = device?.let { api.store.players.player(it.playerId) }
        val validPlayer = player?.takeIf { !it.revoked && !(device?.revoked ?: true) }

        if (!isGm && validPlayer == null) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Not signed in"))
            return@webSocket
        }

        val client = Hub.Client(this, validPlayer?.id, isGm)
        api.hub.register(client)
        send(Frame.Text("""{"type":"ready","scopes":[]}"""))

        try {
            for (frame in incoming) {
                if (frame is Frame.Text) {
                    // Clients only listen; inbound frames are ignored heartbeats.
                    frame.readText()
                }
            }
        } finally {
            api.hub.unregister(client)
        }
    }
}
