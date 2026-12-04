package com.tablecompanion

import com.tablecompanion.api.Api
import com.tablecompanion.api.gmRoutes
import com.tablecompanion.api.playerRoutes
import com.tablecompanion.api.publicRoutes
import com.tablecompanion.api.wsRoutes
import com.tablecompanion.model.ApiError
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets

/**
 * The Ktor application, independent of the server engine. Desktop installs it on Netty,
 * the Android host on CIO.
 */
fun Application.installTableCompanion(api: Api) {
    install(ContentNegotiation) {
        json(AppJson)
    }
    install(WebSockets) {
        maxFrameSize = 4L * 1024 * 1024
    }
    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ApiError("That request could not be read."))
        }
        exception<Throwable> { call, cause ->
            cause.printStackTrace()
            call.respond(HttpStatusCode.InternalServerError, ApiError(cause.message ?: "Server error"))
        }
    }
    routing {
        publicRoutes(api)
        playerRoutes(api)
        gmRoutes(api)
        wsRoutes(api)
        val content = api.config.webContent
        if (content != null) content.install(this) else DirectoryWebContent(api.config.webDir.toFile()).install(this)
    }
}
