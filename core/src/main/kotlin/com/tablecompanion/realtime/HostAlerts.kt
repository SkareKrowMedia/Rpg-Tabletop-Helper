package com.tablecompanion.realtime

/**
 * Things worth telling whoever is running the host about while they are not looking at the
 * web app. The Android host turns these into system notifications; the desktop host ignores
 * them, because the browser page already shows everything.
 */
interface HostAlerts {

    /** Somebody asked to join, or a player asked for a new character. */
    fun joinRequest(realName: String, characterName: String, race: String, kind: String)

    /** A player wrote in the party chat, or to the GM directly. */
    fun chatMessage(from: String, preview: String, privateToGm: Boolean)

    companion object {
        val NONE: HostAlerts = object : HostAlerts {
            override fun joinRequest(realName: String, characterName: String, race: String, kind: String) = Unit
            override fun chatMessage(from: String, preview: String, privateToGm: Boolean) = Unit
        }
    }
}
