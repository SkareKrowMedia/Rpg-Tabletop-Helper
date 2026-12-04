package com.tablecompanion.desktop

import com.tablecompanion.HostConfig
import java.awt.Desktop
import java.net.URI
import java.nio.file.Path

fun main(args: Array<String>) {
    val root = Path.of("").toAbsolutePath()
    val port = System.getenv("TC_PORT")?.toIntOrNull() ?: 8443
    val dataDir = System.getenv("TC_DATA")?.let { Path.of(it) } ?: root.resolve("data")
    val config = HostConfig(
        port = port,
        dataDir = dataDir,
        webDir = root.resolve("web"),
    )

    val host = TableCompanion(config)
    val session = host.store.session()
    val gmUrl = "${host.url}/api/gm/login?t=${host.gmToken}"

    println(
        """
        |
        |  Table Companion - hosting "${session.name}"
        |
        |  Players join at : ${host.url}
        |  Join code      : ${session.joinCode}
        |  GM console     : $gmUrl
        |  Data folder    : ${config.dataDir}
        |
        |  Everyone must accept the self-signed certificate warning once.
        |  Press Ctrl+C to stop hosting.
        |""".trimMargin(),
    )

    if (System.getenv("TC_NO_BROWSER").isNullOrBlank()) {
        runCatching {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(gmUrl))
        }.onFailure { println("Could not open a browser automatically: ${it.message}") }
    }

    host.start(wait = true)
}
