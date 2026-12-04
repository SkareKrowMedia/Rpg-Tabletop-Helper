package com.tablecompanion.api

import com.tablecompanion.auth.Tokens
import com.tablecompanion.db.Store
import com.tablecompanion.model.ApiError
import io.ktor.http.Cookie
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

const val PLAYER_COOKIE = "tc_player"
const val GM_COOKIE = "tc_gm"

fun ApplicationCall.setAuthCookie(name: String, value: String, maxAgeSeconds: Int? = 60 * 60 * 24 * 365) {
    response.cookies.append(
        Cookie(
            name = name,
            value = value,
            maxAge = maxAgeSeconds,
            path = "/",
            httpOnly = true,
            secure = true,
            extensions = mapOf("SameSite" to "Lax"),
        ),
    )
}

fun ApplicationCall.clearCookie(name: String) {
    response.cookies.append(
        Cookie(
            name = name,
            value = "",
            maxAge = 0,
            path = "/",
            httpOnly = true,
            secure = true,
            extensions = mapOf("SameSite" to "Lax"),
        ),
    )
}

fun ApplicationCall.intent(store: Store): Intent? {
    val token = request.cookies[PLAYER_COOKIE] ?: return null
    val device = store.players.deviceByHash(Tokens.sha256(token)) ?: return null
    if (device.revoked) return null
    val player = store.players.player(device.playerId) ?: return null
    if (player.revoked) return null
    store.players.touchDevice(device.id)
    store.players.touchPlayer(player.id)
    return Intent(player, store.players.activeCharacter(player.id), device.id)
}

fun ApplicationCall.isGm(api: Api): Boolean {
    val token = request.cookies[GM_COOKIE] ?: return false
    return Tokens.constantTimeEquals(Tokens.sha256(token), api.gmTokenHash)
}

suspend fun ApplicationCall.requireIntent(store: Store): Intent? {
    val resolved = intent(store)
    if (resolved == null) {
        respond(HttpStatusCode.Unauthorized, ApiError("Please join the session first"))
        return null
    }
    return resolved
}

suspend fun ApplicationCall.requireGm(api: Api): Boolean {
    if (!isGm(api)) {
        respond(HttpStatusCode.Forbidden, ApiError("Game Master access required"))
        return false
    }
    return true
}

/** Small in-memory throttle so a stranger cannot brute force the join code. */
object JoinRateLimiter {

    private const val LIMIT = 10
    private const val WINDOW_MILLIS = 5 * 60 * 1000L
    private val attempts = ConcurrentHashMap<String, ArrayDeque<Long>>()

    fun allow(key: String): Boolean {
        val now = System.currentTimeMillis()
        val queue = attempts.getOrPut(key) { ArrayDeque() }
        synchronized(queue) {
            while (queue.isNotEmpty() && now - queue.peekFirst() > WINDOW_MILLIS) queue.removeFirst()
            if (queue.size >= LIMIT) return false
            queue.addLast(now)
            return true
        }
    }
}
