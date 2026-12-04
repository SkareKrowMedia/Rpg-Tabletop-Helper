package com.tablecompanion.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object Tokens {

    private val random = SecureRandom()
    private const val JOIN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun newToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun joinCode(length: Int = 6): String =
        (1..length).map { JOIN_ALPHABET[random.nextInt(JOIN_ALPHABET.length)] }.joinToString("")

    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
}
