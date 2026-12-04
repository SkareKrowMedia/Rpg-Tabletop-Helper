package com.tablecompanion.db

class NoteStore(private val db: Db) {

    fun create(
        campaignId: Long,
        sessionId: Long,
        title: String,
        body: String,
        visibility: String,
        pinned: Boolean,
        recipientIds: List<Long>,
    ): Long = db.tx { connection ->
        val id = connection.insert(
            """INSERT INTO notes(campaign_id, session_id, title, body, visibility, pinned, created_at, updated_at)
               VALUES(?,?,?,?,?,?,?,?)""",
            campaignId,
            sessionId,
            title,
            body,
            visibility,
            if (pinned) 1 else 0,
            now(),
            now(),
        )
        recipientIds.distinct().forEach { playerId ->
            connection.update("INSERT OR IGNORE INTO note_visibility(note_id, player_id) VALUES(?,?)", id, playerId)
        }
        id
    }

    fun update(
        noteId: Long,
        title: String,
        body: String,
        visibility: String,
        pinned: Boolean,
        recipientIds: List<Long>,
    ) = db.tx { connection ->
        connection.update(
            "UPDATE notes SET title = ?, body = ?, visibility = ?, pinned = ?, updated_at = ? WHERE id = ?",
            title,
            body,
            visibility,
            if (pinned) 1 else 0,
            now(),
            noteId,
        )
        connection.update("DELETE FROM note_visibility WHERE note_id = ?", noteId)
        recipientIds.distinct().forEach { playerId ->
            connection.update("INSERT OR IGNORE INTO note_visibility(note_id, player_id) VALUES(?,?)", noteId, playerId)
        }
        Unit
    }

    fun delete(noteId: Long) = db.read { connection ->
        connection.update("DELETE FROM notes WHERE id = ?", noteId)
    }

    fun forPlayer(sessionId: Long, playerId: Long): List<NoteRow> = db.read { connection ->
        connection.query(
            """SELECT n.* FROM notes n
               WHERE n.session_id = ?
                 AND (n.visibility = 'all'
                      OR (n.visibility = 'selected'
                          AND EXISTS (SELECT 1 FROM note_visibility v WHERE v.note_id = n.id AND v.player_id = ?)))
               ORDER BY n.pinned DESC, n.updated_at DESC""",
            sessionId,
            playerId,
        ) { it.toNote() }
    }

    fun all(sessionId: Long): List<NoteRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM notes WHERE session_id = ? ORDER BY pinned DESC, updated_at DESC",
            sessionId,
        ) { it.toNote() }
    }

    fun recipients(noteId: Long): List<Long> = db.read { connection ->
        connection.query("SELECT player_id FROM note_visibility WHERE note_id = ?", noteId) {
            it.getLong("player_id")
        }
    }

    // ---------- player journal (private to the player; the GM cannot read these) ----------
    //
    // A journal is a shelf of volumes. A volume belongs to one player and one campaign; a new
    // campaign on the same database closes the open volume and starts the next one, so earlier
    // entries are never overwritten.

    /** Returns this campaign's volume, closing the previous one when the campaign has changed. */
    fun ensureCurrentVolume(
        playerId: Long,
        campaignId: Long,
        campaignName: String,
        characterName: String,
    ): JournalVolumeRow = db.tx { connection ->
        val open = connection.query(
            "SELECT * FROM journal_volumes WHERE player_id = ? AND closed_at IS NULL ORDER BY id DESC LIMIT 1",
            playerId,
        ) { it.toVolume() }.firstOrNull()

        val current = if (open != null && open.campaignId == campaignId) {
            open
        } else {
            if (open != null) {
                connection.update("UPDATE journal_volumes SET closed_at = ? WHERE id = ?", now(), open.id)
            }
            val number = connection.query(
                "SELECT COUNT(*) AS n FROM journal_volumes WHERE player_id = ?",
                playerId,
            ) { it.getInt("n") }.first() + 1
            val openedAt = now()
            val id = connection.insert(
                """INSERT INTO journal_volumes(player_id, campaign_id, campaign_name, character_name, number, opened_at)
                   VALUES(?,?,?,?,?,?)""",
                playerId,
                campaignId,
                campaignName,
                characterName,
                number,
                openedAt,
            )
            JournalVolumeRow(
                id = id,
                playerId = playerId,
                campaignId = campaignId,
                campaignName = campaignName,
                characterName = characterName,
                number = number,
                openedAt = openedAt,
                closedAt = null,
                imported = false,
            )
        }

        // Notes written before volumes existed belong to the volume they were written in.
        connection.update(
            "UPDATE player_notes SET volume_id = ? WHERE volume_id IS NULL AND player_id = ?",
            current.id,
            playerId,
        )
        current
    }

    /** The current volume first, then the closed ones newest first. */
    fun volumes(playerId: Long): List<JournalVolumeRow> = db.read { connection ->
        connection.query(
            """SELECT * FROM journal_volumes WHERE player_id = ?
               ORDER BY CASE WHEN closed_at IS NULL THEN 0 ELSE 1 END, id DESC""",
            playerId,
        ) { it.toVolume() }
    }

    fun journalEntries(playerId: Long): List<PlayerNoteRow> = db.read { connection ->
        connection.query(
            """SELECT n.* FROM player_notes n
               JOIN journal_volumes v ON v.id = n.volume_id
               WHERE v.player_id = ?
               ORDER BY n.updated_at DESC""",
            playerId,
        ) { it.toPlayerNote() }
    }

    /** The volume comes from [ensureCurrentVolume], so it is already this player's. */
    fun createPlayerNote(
        playerId: Long,
        characterId: Long?,
        volumeId: Long,
        title: String,
        body: String,
    ): Long = db.read { connection ->
        connection.insert(
            """INSERT INTO player_notes(player_id, character_id, volume_id, title, body, revision, created_at, updated_at)
               VALUES(?,?,?,?,?,1,?,?)""",
            playerId,
            characterId,
            volumeId,
            title,
            body,
            now(),
            now(),
        )
    }

    /** Returns null when the note is gone, is not this player's, or the supplied revision is stale. */
    fun updatePlayerNote(
        noteId: Long,
        playerId: Long,
        title: String,
        body: String,
        revision: Int,
    ): PlayerNoteRow? = db.tx { connection ->
        val current = connection.query(
            """SELECT n.* FROM player_notes n
               JOIN journal_volumes v ON v.id = n.volume_id
               WHERE n.id = ? AND v.player_id = ?""",
            noteId,
            playerId,
        ) { it.toPlayerNote() }.firstOrNull() ?: return@tx null

        if (current.revision != revision) return@tx null

        val updatedAt = now()
        connection.update(
            "UPDATE player_notes SET title = ?, body = ?, revision = revision + 1, updated_at = ? WHERE id = ?",
            title,
            body,
            updatedAt,
            noteId,
        )
        PlayerNoteRow(noteId, current.volumeId, title, body, revision + 1, updatedAt)
    }

    fun deletePlayerNote(noteId: Long, playerId: Long) = db.read { connection ->
        connection.update(
            """DELETE FROM player_notes
               WHERE id = ? AND volume_id IN (SELECT id FROM journal_volumes WHERE player_id = ?)""",
            noteId,
            playerId,
        )
    }

    /** Adds the volumes of a backup file to this shelf, skipping any it already holds. */
    fun importVolumes(playerId: Long, volumes: List<JournalImportVolume>): Int = db.tx { connection ->
        var added = 0
        val stamp = now()
        for (volume in volumes) {
            val known = connection.query(
                """SELECT id FROM journal_volumes
                   WHERE player_id = ? AND campaign_name = ? AND number = ? AND opened_at = ?""",
                playerId,
                volume.campaignName,
                volume.number,
                volume.openedAt,
            ) { it.getLong("id") }.isNotEmpty()
            if (known) continue

            val openedAt = volume.openedAt.ifEmpty { stamp }
            val volumeId = connection.insert(
                """INSERT INTO journal_volumes(
                       player_id, campaign_id, campaign_name, character_name, number, opened_at, closed_at, imported)
                   VALUES(?,?,?,?,?,?,?,1)""",
                playerId,
                null,
                volume.campaignName,
                volume.characterName,
                volume.number,
                openedAt,
                volume.closedAt ?: stamp,
            )
            for (entry in volume.entries) {
                val at = entry.updatedAt.ifEmpty { stamp }
                connection.insert(
                    """INSERT INTO player_notes(player_id, character_id, volume_id, title, body, revision, created_at, updated_at)
                       VALUES(?,?,?,?,?,1,?,?)""",
                    playerId,
                    null,
                    volumeId,
                    entry.title,
                    entry.body,
                    at,
                    at,
                )
            }
            added++
        }
        added
    }

    private fun Row.toNote() = NoteRow(
        getLong("id"),
        getString("title"),
        getString("body"),
        getString("visibility"),
        bool("pinned"),
        getString("created_at"),
        getString("updated_at"),
    )

    private fun Row.toVolume() = JournalVolumeRow(
        id = getLong("id"),
        playerId = getLong("player_id"),
        campaignId = getLong("campaign_id").takeIf { !wasNull() },
        campaignName = getString("campaign_name"),
        characterName = getString("character_name"),
        number = getInt("number"),
        openedAt = getString("opened_at"),
        closedAt = getStringOrNull("closed_at"),
        imported = bool("imported"),
    )

    private fun Row.toPlayerNote() = PlayerNoteRow(
        id = getLong("id"),
        volumeId = getLong("volume_id").takeIf { !wasNull() },
        title = getString("title"),
        body = getString("body"),
        revision = getInt("revision"),
        updatedAt = getString("updated_at"),
    )
}
