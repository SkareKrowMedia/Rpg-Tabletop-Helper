package com.tablecompanion

import com.tablecompanion.api.Api
import com.tablecompanion.api.gmRoutes
import com.tablecompanion.api.playerRoutes
import com.tablecompanion.api.publicRoutes
import com.tablecompanion.api.wsRoutes
import com.tablecompanion.model.ApiError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.response.header
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets

private const val MEGABYTE = 1024L * 1024L

/**
 * Everything the page loads comes from this host, so nothing it runs can be pulled in from
 * somewhere else. A frame is refused outright, and forms may only post back here.
 */
private const val SECURITY_POLICY =
    "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; " +
        "font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'none'; " +
        "form-action 'self'; frame-ancestors 'none'"

/**
 * The Ktor application, independent of the server engine: the desktop and Android hosts
 * both install it on the engine they build in their own module.
 */
fun Application.installTableCompanion(api: Api) {
    install(ContentNegotiation) {
        json(AppJson)
    }
    // A layer that costs nothing: the browser is told not to guess content types, not to
    // frame the page, and not to keep API answers where a later page could read them.
    install(DefaultHeaders) {
        header("Content-Security-Policy", SECURITY_POLICY)
        header("X-Content-Type-Options", "nosniff")
        header("X-Frame-Options", "DENY")
        header("Referrer-Policy", "no-referrer")
    }
    // Answers about the table are never kept where a later page could read them; the shell
    // files themselves stay cacheable.
    install(
        createApplicationPlugin("NoStoreApi") {
            onCallRespond { call, _ ->
                if (call.request.path().startsWith("/api/")) {
                    call.response.header(HttpHeaders.CacheControl, "no-store")
                }
            }
        },
    )
    install(WebSockets) {
        // The table's page only listens: clients never send anything but heartbeats.
        maxFrameSize = 1024
    }
    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ApiError("That request could not be read."))
        }
        exception<PayloadTooLargeException> { call, _ ->
            call.respond(HttpStatusCode.PayloadTooLarge, ApiError("That request is too large to read."))
        }
        // Only the host window gets the detail; the browser is told that it failed.
        exception<Throwable> { call, cause ->
            call.application.environment.log.error("A request failed", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiError("The host could not finish that. Ask the GM to check its window."),
            )
        }
    }
    routing {
        // A journal or catalogue import is the only large body; everything else is small,
        // so a buggy or hostile client cannot fill the host's memory with one request.
        install(RequestBodyLimit) {
            bodyLimit { call ->
                if (call.request.path().startsWith("/api/gm/import/")) 10 * MEGABYTE else MEGABYTE
            }
        }

        publicRoutes(api)
        playerRoutes(api)
        gmRoutes(api)
        wsRoutes(api)
        val content = api.config.webContent
        if (content != null) content.install(this) else DirectoryWebContent(api.config.webDir.toFile()).install(this)
    }
}
