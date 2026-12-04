package com.tablecompanion

import java.nio.file.Path

/**
 * Everything the host needs to boot. The desktop app fills this in; tests can point
 * dataDir/webDir at temporary folders.
 */
data class HostConfig(
    val port: Int = 8443,
    val dataDir: Path = Path.of("data"),
    val webDir: Path = Path.of("web"),
    val campaignName: String = "Aleara",
    val sessionName: String = "Session 1",
    /** Overrides [webDir]; Android serves the UI from APK assets. */
    val webContent: WebContent? = null,
)
