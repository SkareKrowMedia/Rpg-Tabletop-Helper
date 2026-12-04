package com.tablecompanion.api

import com.tablecompanion.auth.GmSessions
import com.tablecompanion.auth.Tokens
import com.tablecompanion.db.Store
import com.tablecompanion.model.ApiError
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.response.respond
import java.util.ArrayDeque

const val PLAYER_COOKIE = "tc_player"
const val GM_COOKIE = "tc_gm"

/** A player's device stays signed in for months; the GM's browser session does not. */
const val PLAYER_COOKIE_SECONDS = 60 * 60 * 24 * 180
const val GM_COOKIE_SECONDS = GmSessions.SESSION_SECONDS

fun ApplicationCall.setAuthCookie(name: String, value: String, maxAgeSeconds: Int = PLAYER_COOKIE_SECONDS) {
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

/**
 * True for a request from this host's own pages, and for a request with no Origin at all:
 * a typed address, or a tool such as curl, is not a browser being driven by a page.
 * Cookies are shared across ports of the same address, so this check is what keeps another
 * service on the GM's laptop from reaching the host with the GM's own cookies.
 */
fun ApplicationCall.fromSameOrigin(): Boolean {
    val origin = request.headers[HttpHeaders.Origin] ?: return true
    val point = request.origin
    return origin == "${point.scheme}://${point.serverHost}:${point.serverPort}" ||
        origin == "${point.scheme}://${point.serverHost}"
}

suspend fun ApplicationCall.requireSameOrigin(): Boolean {
    if (fromSameOrigin()) return true
    respond(HttpStatusCode.Forbidden, ApiError("That request came from another page."))
    return false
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
    return api.gm.isSession(token)
}

suspend fun ApplicationCall.requireIntent(store: Store): Intent? {
    if (!requireSameOrigin()) return null
    val resolved = intent(store)
    if (resolved == null) {
        respond(HttpStatusCode.Unauthorized, ApiError("Please join the session first"))
        return null
    }
    return resolved
}

suspend fun ApplicationCall.requireGm(api: Api): Boolean {
    if (!requireSameOrigin()) return false
    if (!isGm(api)) {
        respond(HttpStatusCode.Forbidden, ApiError("Game Master access required"))
        return false
    }
    return true
}

/**
 * Small in-memory throttle so a stranger cannot brute force the join code.
 *
 * Bounded in both directions: one address gets ten attempts per five minutes, and the
 * map holds at most [MAX_KEYS] addresses. When a flood of new addresses fills it, the
 * limiter fails closed until an old window expires: forgetting a live entry would reset
 * the count of whoever had been throttled, which is exactly what a flood is for.
 */
object JoinRateLimiter {

    private const val LIMIT = 10
    private const val WINDOW_MILLIS = 5 * 60 * 1000L
    private const val MAX_KEYS = 512
    /** A plain map behind one lock: the count is exact, and no entry is dropped early. */
    private val attempts = HashMap<String, ArrayDeque<Long>>()
    private val lock = Any()

    fun allow(key: String): Boolean = synchronized(lock) {
        val now = System.currentTimeMillis()
        val queue = attempts[key] ?: openSlot(key, now) ?: return@synchronized false
        record(queue, now)
    }

    /** The queue for an address seen for the first time, or null while the map is full. */
    private fun openSlot(key: String, now: Long): ArrayDeque<Long>? {
        if (attempts.size >= MAX_KEYS) {
            attempts.entries.removeAll { (_, queue) -> dropOld(queue, now).isEmpty() }
            if (attempts.size >= MAX_KEYS) return null
        }
        return attempts.getOrPut(key) { ArrayDeque() }
    }

    private fun record(queue: ArrayDeque<Long>, now: Long): Boolean {
        dropOld(queue, now)
        if (queue.size >= LIMIT) return false
        queue.addLast(now)
        return true
    }

    private fun dropOld(queue: ArrayDeque<Long>, now: Long): ArrayDeque<Long> {
        while (queue.isNotEmpty() && now - queue.peekFirst() > WINDOW_MILLIS) queue.removeFirst()
        return queue
    }
}
