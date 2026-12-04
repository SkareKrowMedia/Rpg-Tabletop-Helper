package com.tablecompanion.auth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * The GM's way into the console.
 *
 * There is no long-lived GM secret. The host mints a one-time ticket for the address it
 * shows, and redeeming it starts a browser session, so a link left in a browser history,
 * a screenshot or an old chat is dead within a couple of minutes. Ending every session is
 * then one click in the console.
 */
class GmSessions {

    /** One ticket at a time: minting a new one retires the address shown before it. */
    private val ticket = AtomicReference<Ticket?>(null)

    /** Hashed session tokens, so the cookie's value is not kept here. */
    private val sessions = ConcurrentHashMap<String, Long>()

    fun mintTicket(): String {
        val raw = Tokens.newToken()
        ticket.set(Ticket(Tokens.sha256(raw), System.currentTimeMillis() + TICKET_MILLIS))
        return raw
    }

    /** Starts the browser session for a ticket, or null when it was used or is too old. */
    fun redeem(raw: String): String? {
        val current = ticket.get() ?: return null
        if (!Tokens.constantTimeEquals(current.hash, Tokens.sha256(raw))) return null
        if (System.currentTimeMillis() > current.expiresAt) return null
        // Single use: only the caller that finds it still there gets a session.
        if (!ticket.compareAndSet(current, null)) return null
        return mintSession()
    }

    /** Starts a browser session; the caller puts the token in an http-only cookie. */
    fun mintSession(): String {
        val now = System.currentTimeMillis()
        val raw = Tokens.newToken()
        sessions[Tokens.sha256(raw)] = now + SESSION_MILLIS
        // Browsers that never come back expire instead of growing the map.
        sessions.entries.removeAll { it.value < now }
        return raw
    }

    /** True while the cookie still names a live session. */
    fun isSession(raw: String): Boolean {
        if (raw.isEmpty()) return false
        val hash = Tokens.sha256(raw)
        val expiresAt = sessions[hash] ?: return false
        if (System.currentTimeMillis() <= expiresAt) return true
        sessions.remove(hash)
        return false
    }

    /** Ends every browser, and the address its screen is showing with them. */
    fun revokeSessions() {
        ticket.set(null)
        sessions.clear()
    }

    private class Ticket(val hash: String, val expiresAt: Long)

    companion object {
        /** How long a printed console address stays usable. */
        const val TICKET_SECONDS = 120

        /** How long a browser stays signed in as the GM, then it needs a new address. */
        const val SESSION_SECONDS = 12 * 60 * 60

        private const val TICKET_MILLIS = TICKET_SECONDS * 1000L
        private const val SESSION_MILLIS = SESSION_SECONDS * 1000L
    }
}
