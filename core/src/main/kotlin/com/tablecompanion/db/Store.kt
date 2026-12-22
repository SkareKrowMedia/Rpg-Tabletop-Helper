package com.tablecompanion.db

import com.tablecompanion.auth.Tokens

/** Facade over the per-area stores, pinned to one campaign and one session. */
class Store(private val db: Db, campaignName: String, sessionName: String) {

    val players = PlayerStore(db)
    val messages = MessageStore(db)
    val notes = NoteStore(db)
    val journeys = JourneyStore(db)
    val catalog = CatalogStore(db)
    val dice = DiceStore(db)
    val conditions = ConditionStore(db)

    val campaignId: Long = players.ensureCampaign(campaignName)
    val sessionId: Long = players.ensureSession(campaignId, sessionName, Tokens.joinCode()).id

    init {
        // Existing campaign databases get the starter list once, on the first start after upgrade.
        if (meta("conditions_seeded") == null) {
            conditions.seedDefaults(campaignId)
            setMeta("conditions_seeded", "1")
        }
    }

    fun session(): SessionRow = players.session(sessionId)

    fun backupTo(target: java.nio.file.Path) = db.backupTo(target)

    /** Small key/value facts about the campaign file, such as the seeded sample version. */
    fun meta(key: String): String? = db.read { session ->
        session.query("SELECT value FROM app_meta WHERE key = ?", key) { it.getString("value") }.firstOrNull()
    }

    fun setMeta(key: String, value: String) = db.tx { session ->
        session.update("DELETE FROM app_meta WHERE key = ?", key)
        session.update("INSERT INTO app_meta(key, value) VALUES(?,?)", key, value)
    }

    // ---------- starting over ----------

    /** What [clearTable] removed, so the GM is told what happened instead of guessing. */
    data class Cleared(val players: Int, val messages: Int, val notes: Int, val rolls: Int)

    /** What [archiveSession] archived, so the GM is told what happened instead of guessing. */
    data class Archived(val messages: Int, val notes: Int, val rolls: Int)

    /**
     * "Clear the table": everything this session produced goes, including the players, so
     * the party joins again from the new join code. What the GM set up stays — theme, races,
     * the blessing and curse list, and the imported reference data — because that is
     * campaign rather than session. The GM route writes a backup before calling this.
     */
    fun clearTable(): Cleared = db.tx { session ->
        val campaign = campaignId
        val cleared = Cleared(
            players = countOf(session, "SELECT COUNT(*) AS n FROM players WHERE campaign_id = ?", campaign),
            messages = countOf(session, "SELECT COUNT(*) AS n FROM messages WHERE session_id = ?", sessionId),
            notes = countOf(session, "SELECT COUNT(*) AS n FROM notes WHERE campaign_id = ?", campaign),
            rolls = countOf(session, "SELECT COUNT(*) AS n FROM dice_rolls WHERE session_id = ?", sessionId),
        )

        clearChatAndRolls(session)
        session.update("DELETE FROM note_visibility WHERE note_id IN (SELECT id FROM notes WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM notes WHERE campaign_id = ?", campaign)
        session.update("DELETE FROM journey_parts WHERE journey_id IN (SELECT id FROM journeys WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM journeys WHERE campaign_id = ?", campaign)
        session.update("DELETE FROM player_notes WHERE player_id IN (SELECT id FROM players WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM journal_volumes WHERE player_id IN (SELECT id FROM players WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM book_study WHERE player_id IN (SELECT id FROM players WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM player_conditions WHERE player_id IN (SELECT id FROM players WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM scriptora_unlocks WHERE player_id IN (SELECT id FROM players WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM character_location WHERE character_id IN (SELECT id FROM characters WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM characters WHERE campaign_id = ?", campaign)
        session.update("DELETE FROM player_devices WHERE player_id IN (SELECT id FROM players WHERE campaign_id = ?)", campaign)
        session.update("DELETE FROM join_requests WHERE campaign_id = ?", campaign)
        session.update("DELETE FROM players WHERE campaign_id = ?", campaign)
        // The party's map is session knowledge, so it starts unknown again.
        session.update("UPDATE towns SET visited = 0 WHERE campaign_id = ?", campaign)
        reopenWithNewCode(session)
        cleared
    }

    /**
     * "Archive and start a new chapter": backs up first (the route does that), then archives
     * the chat log, GM notes and dice rolls of this session. Players, characters, their private
     * journals, unlocks, towns, shops and journeys carry over — only the session's shared
     * output is cleared and a fresh join code is minted.
     */
    fun archiveSession(): Archived = db.tx { session ->
        val archived = Archived(
            messages = countOf(session, "SELECT COUNT(*) AS n FROM messages WHERE session_id = ?", sessionId),
            notes = countOf(session, "SELECT COUNT(*) AS n FROM notes WHERE session_id = ?", sessionId),
            rolls = countOf(session, "SELECT COUNT(*) AS n FROM dice_rolls WHERE session_id = ?", sessionId),
        )

        clearChatAndRolls(session)
        session.update("DELETE FROM note_visibility WHERE note_id IN (SELECT id FROM notes WHERE session_id = ?)", sessionId)
        session.update("DELETE FROM notes WHERE session_id = ?", sessionId)
        reopenWithNewCode(session)
        archived
    }

    /** This session's chat log and dice rolls, with the read and recipient rows that point at them. */
    private fun clearChatAndRolls(session: SqlSession) {
        session.update("DELETE FROM message_reads WHERE message_id IN (SELECT id FROM messages WHERE session_id = ?)", sessionId)
        session.update("DELETE FROM message_recipients WHERE message_id IN (SELECT id FROM messages WHERE session_id = ?)", sessionId)
        session.update("DELETE FROM messages WHERE session_id = ?", sessionId)
        session.update("DELETE FROM dice_rolls WHERE session_id = ?", sessionId)
    }

    /** A fresh join code and party chat open again: the next chapter starts clean. */
    private fun reopenWithNewCode(session: SqlSession) {
        session.update(
            "UPDATE sessions SET join_code = ?, party_chat_paused = 0 WHERE id = ?",
            Tokens.joinCode(),
            sessionId,
        )
    }

    /** The names of the players the GM kicked, newest last, so a purge can name them. */
    fun revokedPlayerNames(): List<String> = db.read { session ->
        session.query(
            "SELECT real_name FROM players WHERE campaign_id = ? AND revoked = 1 ORDER BY id",
            campaignId,
        ) { it.getString("real_name") }
    }

    /**
     * "Purge kicked players": drops the players the GM already removed, with everything of
     * theirs — private journals, rolls, unlocks, characters and devices. Messages they wrote
     * go too, and a direct message the GM sent to nobody who is left is dropped as well.
     * The GM route writes a backup before calling this.
     */
    fun purgeRevokedPlayers(): Int = db.tx { session ->
        val ids = session.query(
            "SELECT id FROM players WHERE campaign_id = ? AND revoked = 1",
            campaignId,
        ) { it.getLong("id") }
        if (ids.isEmpty()) return@tx 0

        for (id in ids) {
            for (sql in PLAYER_DELETES) session.update(sql, id)
            session.update(
                "DELETE FROM character_location WHERE character_id IN (SELECT id FROM characters WHERE player_id = ?)",
                id,
            )
            session.update("DELETE FROM characters WHERE player_id = ?", id)
            session.update("DELETE FROM player_devices WHERE player_id = ?", id)
            session.update("DELETE FROM join_requests WHERE player_id = ?", id)
            session.update("DELETE FROM players WHERE id = ?", id)
        }

        // A direct message whose last recipient was purged would otherwise linger as a note
        // addressed to nobody.
        session.update("DELETE FROM messages WHERE audience = 'gm_to_player' AND id NOT IN (SELECT message_id FROM message_recipients)")
        session.update("DELETE FROM message_reads WHERE message_id NOT IN (SELECT id FROM messages)")
        ids.size
    }

    private fun countOf(session: SqlSession, sql: String, arg: Long): Int =
        session.query(sql, arg) { it.getInt("n") }.first()

    private companion object {
        /** Everything keyed by a player id, in an order the foreign keys accept. */
        val PLAYER_DELETES = listOf(
            "DELETE FROM message_reads WHERE player_id = ?",
            "DELETE FROM message_recipients WHERE player_id = ?",
            "DELETE FROM messages WHERE sender_player_id = ?",
            "DELETE FROM dice_rolls WHERE player_id = ?",
            "DELETE FROM player_notes WHERE player_id = ?",
            "DELETE FROM journal_volumes WHERE player_id = ?",
            "DELETE FROM book_study WHERE player_id = ?",
            "DELETE FROM player_conditions WHERE player_id = ?",
            "DELETE FROM scriptora_unlocks WHERE player_id = ?",
        )
    }
}
