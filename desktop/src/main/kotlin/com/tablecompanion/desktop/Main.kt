package com.tablecompanion.desktop

import com.tablecompanion.HostConfig
import com.tablecompanion.auth.GmSessions
import java.awt.Desktop
import java.net.URI
import java.nio.file.Path
import kotlin.concurrent.thread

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
    // A one-time address: nothing that lives in a file or a browser history is enough
    // to sign in on its own. Run the host again for a new one.
    val gmUrl = host.runtime.gmLink()

    println(
        """
        |
        |  Table Companion - hosting "${session.name}"
        |
        |  Players join at : ${host.url}
        |  Join code      : ${session.joinCode}
        |  GM console     : $gmUrl
        |  Certificate    : ${host.runtime.certificateFingerprint}
        |
                |  The GM console link works once, for ${GmSessions.TICKET_SECONDS / 60} minutes; type g
        |  and press Enter for a fresh one.
        |  Everyone must accept the self-signed certificate warning once, and a player
        |  can compare that warning's fingerprint with the line above.
        |  Data folder    : ${config.dataDir}
        |  Press Ctrl+C to stop hosting.
        |""".trimMargin(),
    )

    if (System.getenv("TC_NO_BROWSER").isNullOrBlank()) {
        runCatching {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(gmUrl))
        }.onFailure { println("Could not open a browser automatically: ${it.message}") }
    }

    // `start` owns this thread, so a small daemon reads the keyboard: a one-time link
    // expires while the table is playing, and restarting the host to print another would
    // drop everybody at the table.
    thread(isDaemon = true, name = "gm-console") {
        println("  Type g and press Enter for a fresh GM console link.")
        print("  > ")
        System.out.flush()
        while (true) {
            val line = readLine()?.trim()?.lowercase() ?: break
            when (line) {
                "", "g", "gm", "link" -> println("GM console     : ${host.runtime.gmLink()}")
                else -> println("Type g for a fresh GM console link.")
            }
            print("  > ")
            System.out.flush()
        }
    }

    host.start(wait = true)
}
