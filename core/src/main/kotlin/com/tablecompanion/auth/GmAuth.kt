package com.tablecompanion.auth

import java.nio.file.Files
import java.nio.file.Path

/**
 * The GM token is created when a campaign is first hosted and kept next to the
 * database so a restarted host stays logged in. It never goes to players.
 *
 * Streams rather than Files.readString/writeString: those arrived in API 33 and
 * Fire OS is based on Android 11.
 */
object GmAuth {

    fun loadOrCreate(dataDir: Path): String {
        Files.createDirectories(dataDir)
        val file = dataDir.resolve("gm-token.txt")
        if (Files.exists(file)) {
            val existing = file.toFile().inputStream().use { it.readBytes().decodeToString().trim() }
            if (existing.isNotEmpty()) return existing
        }
        val token = Tokens.newToken()
        file.toFile().outputStream().use { it.write(token.toByteArray()) }
        return token
    }
}
