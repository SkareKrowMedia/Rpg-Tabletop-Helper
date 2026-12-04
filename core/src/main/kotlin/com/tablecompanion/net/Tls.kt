package com.tablecompanion.net

import io.ktor.network.tls.certificates.buildKeyStore
import io.ktor.network.tls.certificates.saveToFile
import io.ktor.network.tls.extensions.HashAlgorithm
import io.ktor.network.tls.extensions.SignatureAlgorithm
import java.io.File
import java.net.InetAddress
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.Certificate
import javax.security.auth.x500.X500Principal

/**
 * Self-signed TLS material for the host. Section 8.1 accepts the one-time browser
 * warning; players still need the join code and GM approval.
 *
 * The certificate is generated in-process (no keytool) so the same code runs on
 * Android, where spawning an external tool is not possible.
 *
 * The LAN address is added as an iPAddress SAN, not a dNSName: browsers verify an IP
 * connection against the IP SAN, and a DNS entry would surface as a name mismatch
 * instead of the ordinary "not trusted" warning.
 */
object Tls {

    private const val ALIAS = "table-companion"
    private const val PASSWORD = "table-companion-local"

    /** Bump when the certificate layout changes so stores from older builds are replaced. */
    private const val SCHEME = "v2"

    private const val DAYS_VALID = 3650L

    /** [fingerprint] is SHA-256 of the certificate, printed for players to compare. */
    data class Material(
        val keyStore: KeyStore,
        val alias: String,
        val password: CharArray,
        val fingerprint: String,
    )

    fun ensure(dataDir: File, ip: String): Material {
        val dir = File(dataDir, "tls").apply { mkdirs() }
        val store = File(dir, "keystore.p12")
        val sanFile = File(dir, "san.txt")
        val san = "$SCHEME|IP:$ip,IP:127.0.0.1,DNS:localhost"

        // Plain streams, not Files.readText/writeText: those arrived in API 33 and Fire OS is
        // based on Android 11.
        val existingSan = if (sanFile.exists()) {
            sanFile.inputStream().use { it.readBytes().decodeToString().trim() }
        } else {
            null
        }
        if (!store.exists() || existingSan != san) {
            generateKeyStore(store, ip)
            sanFile.outputStream().use { it.write(san.toByteArray()) }
        }

        val keyStore = loadKeyStore(store)
        return Material(keyStore, ALIAS, PASSWORD.toCharArray(), fingerprint(keyStore.getCertificate(ALIAS)))
    }

    /**
     * The same value a player's device shows when it asks about the certificate for the
     * first time, so the two can be read out loud and compared.
     */
    private fun fingerprint(certificate: Certificate?): String {
        val der = certificate?.encoded ?: return ""
        return MessageDigest.getInstance("SHA-256").digest(der)
            .joinToString(":") { byte -> "%02X".format(byte.toInt() and 0xFF) }
    }

    /**
     * The key store type follows the platform default (PKCS12 on a JDK, BKS on Android),
     * so the type is detected instead of assumed.
     */
    private fun loadKeyStore(store: File): KeyStore {
        var last: Throwable? = null
        for (type in listOf("PKCS12", "JKS", "BKS")) {
            try {
                val keyStore = KeyStore.getInstance(type)
                store.inputStream().use { keyStore.load(it, PASSWORD.toCharArray()) }
                return keyStore
            } catch (error: Throwable) {
                last = error
            }
        }
        throw IllegalStateException("Could not read the certificate at ${store.absolutePath}", last)
    }

    private fun generateKeyStore(store: File, ip: String) {
        store.delete()
        val keyStore = buildKeyStore {
            certificate(ALIAS) {
                password = PASSWORD
                subject = X500Principal("CN=Table Companion")
                hash = HashAlgorithm.SHA256
                sign = SignatureAlgorithm.RSA
                daysValid = DAYS_VALID
                keySizeInBits = 2048
                domains = listOf("localhost")
                ipAddresses = listOf(InetAddress.getByName(ip), InetAddress.getByName("127.0.0.1"))
            }
        }
        keyStore.saveToFile(store, PASSWORD)
    }
}
