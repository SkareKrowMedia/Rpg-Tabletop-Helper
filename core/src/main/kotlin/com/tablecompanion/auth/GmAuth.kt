package com.tablecompanion.auth

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

/**
 * The GM token is created when a campaign is first hosted and kept next to the
 * database so a restarted host stays logged in. It never goes to players.
 *
 * Streams rather than Files.readString/writeString: those arrived in API 33 and
 * Fire OS is based on Android 11.
 */
object GmAuth {

    fun loadOrCreate(dataDir: Path): String {
        val file = file(dataDir)
        if (Files.exists(file)) {
            val existing = file.toFile().inputStream().use { it.readBytes().decodeToString().trim() }
            if (existing.isNotEmpty()) {
                // A file written by an older build, before this was tightened, is narrowed too.
                restrict(file)
                return existing
            }
        }
        return save(dataDir, Tokens.newToken())
    }

    /** Replaces the token, so the old one stops working the moment the GM rotates it. */
    fun save(dataDir: Path, token: String): String {
        Files.createDirectories(dataDir)
        val file = file(dataDir)
        // Written to a sibling first, then moved into place: a crash mid-write cannot
        // leave a half-written token, and no copy of the old one survives the rename.
        val temp = dataDir.resolve("gm-token.new")
        temp.toFile().outputStream().use { it.write(token.toByteArray()) }
        restrict(temp)
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        restrict(file)
        return token
    }

    private fun file(dataDir: Path): Path = dataDir.resolve("gm-token.txt")

    /**
     * 0600 where the file system has POSIX modes: Linux, macOS and Android, where the app's
     * private folder is already only its own. Windows has no mode, and rewriting its access
     * list was worse than the problem: the host could then no longer read its own token on
     * the next start. There the file sits inside the hosting account's profile, which other
     * accounts on the machine cannot open anyway.
     */
    private fun restrict(file: Path) {
        runCatching {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
        }
    }
}
