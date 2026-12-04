package com.tablecompanion.api

import com.tablecompanion.auth.Tokens
import com.tablecompanion.db.now
import com.tablecompanion.model.ApiError
import com.tablecompanion.model.JoinAccepted
import com.tablecompanion.model.JoinRequestBody
import com.tablecompanion.model.JoinStatus
import com.tablecompanion.model.OkResponse
import com.tablecompanion.model.PublicInfo
import com.tablecompanion.net.Qr
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.plugins.origin
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.publicRoutes(api: Api) {

    get("/api/public") {
        val session = api.session()
        call.respond(
            PublicInfo(
                campaignName = api.store.players.campaign(api.store.campaignId).name,
                sessionName = session.name,
                races = api.store.players.races(api.store.campaignId).map { com.tablecompanion.model.RaceDto(it.id, it.name) },
                theme = api.theme(),
                party = api.store.players.players(api.store.campaignId)
                    .filter { !it.revoked }
                    .map { player ->
                        com.tablecompanion.model.PartyMemberDto(
                            id = player.id,
                            realName = player.realName,
                            characterName = api.store.players.activeCharacter(player.id)?.name.orEmpty(),
                        )
                    },
                requiresJoinCode = true,
            ),
        )
    }

    post("/api/join/request") {
        val body = call.receive<JoinRequestBody>()
        val remote = call.request.origin.remoteHost
        if (!JoinRateLimiter.allow(remote)) {
            call.respond(HttpStatusCode.TooManyRequests, ApiError("Too many join attempts. Wait a few minutes and try again."))
            return@post
        }

        val session = api.session()
        if (!body.joinCode.trim().equals(session.joinCode, ignoreCase = true)) {
            call.respond(HttpStatusCode.Forbidden, ApiError("That join code is not right."))
            return@post
        }

        val realName = body.realName.trim().take(60)
        val characterName = body.characterName.trim().take(60)
        if (realName.isEmpty() || characterName.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Please fill in your name and your character's name."))
            return@post
        }

        val races = api.store.players.races(api.store.campaignId)
        val race = races.firstOrNull { it.name.equals(body.race.trim(), ignoreCase = true) }?.name
            ?: races.firstOrNull()?.name
            ?: "Human"

        val pollToken = Tokens.newToken()
        val requestId = api.store.players.createJoinRequest(
            campaignId = api.store.campaignId,
            kind = "join",
            playerId = null,
            realName = realName,
            characterName = characterName,
            race = race,
            pollTokenHash = Tokens.sha256(pollToken),
        )
        api.alerts.joinRequest(realName, characterName, race, "join")
        api.hub.emitGm("requests.changed", "requests")
        call.respond(JoinAccepted(requestId, pollToken))
    }

    get("/api/join/status") {
        val pollToken = call.request.headers["X-Join-Token"]
        if (pollToken.isNullOrBlank()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Missing join token"))
            return@get
        }
        val found = api.store.players.joinRequestByPollHash(Tokens.sha256(pollToken))
        if (found == null) {
            call.respond(HttpStatusCode.NotFound, ApiError("That join request is gone. Start again."))
            return@get
        }
        val request = found.second

        when (request.status) {
            "pending" -> call.respond(JoinStatus("pending"))
            "denied" -> call.respond(JoinStatus("denied", message = "The GM declined this request."))
            "approved" -> {
                if (request.kind == "new_character") {
                    call.respond(JoinStatus("approved"))
                    return@get
                }
                call.setAuthCookie(PLAYER_COOKIE, pollToken)
                val device = api.store.players.deviceByHash(Tokens.sha256(pollToken))
                val player = device?.let { api.store.players.player(it.playerId) }
                if (device == null || player == null) {
                    call.respond(HttpStatusCode.NotFound, ApiError("This join was approved but the device is no longer valid."))
                    return@get
                }
                val intent = Intent(player, api.store.players.activeCharacter(player.id), device.id)
                call.respond(JoinStatus("approved", me = api.meDto(intent)))
            }
            else -> call.respond(JoinStatus("unknown"))
        }
    }

    get("/api/gm/login") {
        val token = call.request.queryParameters["t"].orEmpty()
        if (token.isEmpty() || !Tokens.constantTimeEquals(Tokens.sha256(token), api.gmTokenHash)) {
            call.respond(HttpStatusCode.Forbidden, ApiError("Invalid GM token"))
            return@get
        }
        call.setAuthCookie(GM_COOKIE, token)
        call.respondRedirect("/", permanent = false)
    }

    /** Leaves the session on this device: the browser drops both cookies and its offline copy. */
    post("/api/leave") {
        call.clearCookie(PLAYER_COOKIE)
        call.clearCookie(GM_COOKIE)
        call.respond(OkResponse(message = "Left the session."))
    }

    get("/api/qr.png") {
        if (!call.requireGm(api)) return@get
        val session = api.session()
        val target = "${api.url()}/#code=${session.joinCode}"
        call.respondBytes(Qr.png(target, 360), ContentType.Image.PNG)
    }
}

/** Used by the desktop launcher to show the host details before the browser opens. */
fun describeHost(api: Api): String {
    val session = api.session()
    return """
        Table Companion host running.
          Players: ${api.url()}
          Join code: ${session.joinCode}
          GM console: ${api.url()}/api/gm/login?t=<gm token>
    """.trimIndent() + "\n  Started: ${now()}\n"
}

private fun ApplicationCall.unused() = Unit
