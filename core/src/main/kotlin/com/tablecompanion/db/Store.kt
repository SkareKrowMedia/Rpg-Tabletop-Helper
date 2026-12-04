package com.tablecompanion.db

import com.tablecompanion.auth.Tokens

/** Facade over the per-area stores, pinned to one campaign and one session. */
class Store(private val db: Db, campaignName: String, sessionName: String) {

    val players = PlayerStore(db)
    val messages = MessageStore(db)
    val notes = NoteStore(db)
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
}
