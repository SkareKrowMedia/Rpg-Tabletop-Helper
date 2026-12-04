package com.tablecompanion.auth

import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * The GM's way into the console.
 *
 * The token in `gm-token.txt` stays on the host and is never put in a URL. The address the
 * host shows carries a short-lived, single-use ticket instead, and redeeming it starts a
 * browser session, so a link that lands in a browser history or a screenshot is already dead
 * by the time anybody else finds it. Rotating the token writes a new file and ends every
 * session, which is the way out if the token itself was ever seen.
 */
class GmSessions(private val dataDir: Path) {

    /** The master token, re-read from the file the host wrote last. */
    @Volatile
    var token: String = GmAuth.loadOrCreate(dataDir)
        private set

    /** Only the newest ticket works, so an address the host is no longer showing is dead. */
    private val tickets = ConcurrentHashMap<String, Long>()
    private val sessions = ConcurrentHashMap<String, Long>()

    /** A one-time console address: what the host screen and the desktop window print. */
    fun mintTicket(): String {
        val ticket = Tokens.newToken()
        synchronized(tickets) {
            tickets.clear()
            tickets[Tokens.sha256(ticket)] = System.currentTimeMillis() + TICKET_MILLIS
        }
        return ticket
    }

    /** Starts the browser session for a ticket, or null when it was used or is too old. */
    fun redeem(ticket: String): String? {
        if (ticket.isEmpty()) return null
        val hash = Tokens.sha256(ticket)
        val expiresAt = synchronized(tickets) {
            tickets.remove(hash) ?: return null
        }
        if (System.currentTimeMillis() > expiresAt) return null
        return mintSession()
    }

    /** Starts a browser session; the caller puts the token in an http-only cookie. */
    fun mintSession(): String {
        val session = Tokens.newToken()
        sessions[Tokens.sha256(session)] = System.currentTimeMillis() + SESSION_MILLIS
        prune()
        return session
    }

    /** True while the cookie still names a live session. */
    fun isSession(token: String): Boolean {
        if (token.isEmpty()) return false
        val hash = Tokens.sha256(token)
        val expiresAt = sessions[hash] ?: return false
        if (System.currentTimeMillis() <= expiresAt) return true
        sessions.remove(hash)
        return false
    }

    /** Writes a new master token and signs out every browser, tickets included. */
    fun rotate() {
        token = GmAuth.save(dataDir, Tokens.newToken())
        synchronized(tickets) { tickets.clear() }
        sessions.clear()
    }

    private fun prune() {
        if (sessions.size < MAX_SESSIONS) return
        val now = System.currentTimeMillis()
        sessions.entries.removeAll { it.value < now }
        while (sessions.size >= MAX_SESSIONS) {
            val oldest = sessions.entries.minByOrNull { it.value } ?: break
            sessions.remove(oldest.key)
        }
    }

    companion object {
        /** How long a printed console address stays usable. */
        const val TICKET_SECONDS = 120

        /** How long a browser stays signed in as the GM, then it has to use a new link. */
        const val SESSION_SECONDS = 12 * 60 * 60

        private const val TICKET_MILLIS = TICKET_SECONDS * 1000L
        private const val SESSION_MILLIS = SESSION_SECONDS * 1000L
        private const val MAX_SESSIONS = 64
    }
}
