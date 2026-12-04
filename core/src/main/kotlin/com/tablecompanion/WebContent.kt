package com.tablecompanion

import io.ktor.server.http.content.staticFiles
import io.ktor.server.routing.Route
import java.io.File

/**
 * Where the web UI is served from. The desktop host uses [DirectoryWebContent] over the
 * repository's `web/` folder; the Android host supplies its own implementation that reads
 * the same files out of the APK assets, so there is one UI codebase.
 */
fun interface WebContent {
    fun install(route: Route)
}

class DirectoryWebContent(private val directory: File) : WebContent {
    override fun install(route: Route) {
        route.staticFiles("/", directory)
    }
}
