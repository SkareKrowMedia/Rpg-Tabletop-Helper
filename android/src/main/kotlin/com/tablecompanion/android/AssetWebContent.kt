package com.tablecompanion.android

import android.content.res.AssetManager
import com.tablecompanion.WebContent
import com.tablecompanion.model.ApiError
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.io.IOException

/** The same `web/` folder the desktop serves, packaged into the APK as assets. */
class AssetWebContent(private val assets: AssetManager) : WebContent {

    override fun install(route: Route) {
        route.get("/") { call.serve("index.html") }
        route.get("/{path...}") {
            val segments = call.parameters.getAll("path").orEmpty()
            call.serve(segments.joinToString("/").ifEmpty { "index.html" })
        }
    }

    private suspend fun ApplicationCall.serve(path: String) {
        val bytes = try {
            assets.open(path).use { it.readBytes() }
        } catch (error: IOException) {
            respond(HttpStatusCode.NotFound, ApiError("Not found"))
            return
        }
        // Never let a browser reuse a stale copy after an APK update: the web bundle changes
        // with every build, and a cached app.js would keep showing players the GM already kicked.
        response.headers.append("Cache-Control", "no-store")
        respondBytes(bytes, contentType(path))
    }

    private fun contentType(path: String): ContentType = when (path.substringAfterLast('.', "").lowercase()) {
        "html" -> ContentType.Text.Html
        "css" -> ContentType.Text.CSS
        "js" -> ContentType.Text.JavaScript
        "json" -> ContentType.Application.Json
        "png" -> ContentType.Image.PNG
        "svg" -> ContentType.Image.SVG
        "woff2" -> ContentType("font", "woff2")
        "ico" -> ContentType("image", "x-icon")
        else -> ContentType.Application.OctetStream
    }.let { type -> if (type.contentType.startsWith("text/") || type == ContentType.Application.Json) type.withCharset(Charsets.UTF_8) else type }
}
