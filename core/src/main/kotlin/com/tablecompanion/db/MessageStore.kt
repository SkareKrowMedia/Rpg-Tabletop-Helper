package com.tablecompanion.db

class MessageStore(private val db: Db) {

    fun send(
        sessionId: Long,
        senderPlayerId: Long?,
        senderCharacterId: Long?,
        audience: String,
        kind: String?,
        body: String,
        recipientIds: List<Long>,
    ): Long = db.tx { connection ->
        val messageId = connection.insert(
            """INSERT INTO messages(session_id, sender_player_id, sender_character_id, audience, kind, body, created_at)
               VALUES(?,?,?,?,?,?,?)""",
            sessionId,
            senderPlayerId,
            senderCharacterId,
            audience,
            kind,
            body,
            now(),
        )
        val recipients = (recipientIds + listOfNotNull(senderPlayerId)).distinct()
        recipients.forEach { playerId ->
            connection.update(
                "INSERT OR IGNORE INTO message_recipients(message_id, player_id) VALUES(?,?)",
                messageId,
                playerId,
            )
        }
        messageId
    }

    private fun readers(session: SqlSession, messageIds: List<Long>): Map<Long, List<Long>> {
        if (messageIds.isEmpty()) return emptyMap()
        val placeholders = messageIds.joinToString(",") { "?" }
        val rows = session.query(
            "SELECT message_id, player_id FROM message_recipients WHERE message_id IN ($placeholders)",
            *messageIds.toTypedArray(),
        ) { it.getLong("message_id") to it.getLong("player_id") }
        return rows.groupBy({ it.first }, { it.second })
    }

    fun listForPlayer(sessionId: Long, playerId: Long): List<MessageRow> = db.read { connection ->
        val rows = connection.query(
            """SELECT m.*, p.real_name AS sender_name, ch.name AS sender_character
               FROM messages m
               LEFT JOIN players p ON p.id = m.sender_player_id
               LEFT JOIN characters ch ON ch.id = m.sender_character_id
               WHERE m.session_id = ?
                 AND (
                   m.audience = 'gm_to_all'
                   OR m.audience = 'player_to_party'
                   OR m.sender_player_id = ?
                   OR (m.audience IN ('gm_to_player', 'player_to_players', 'player_to_gm')
                       AND EXISTS (SELECT 1 FROM message_recipients r WHERE r.message_id = m.id AND r.player_id = ?))
                 )
               ORDER BY m.id ASC""",
            sessionId,
            playerId,
            playerId,
        ) { row ->
            MessageRow(
                row.getLong("id"),
                row.getLong("sender_player_id").takeIf { !row.wasNull() },
                row.getStringOrNull("sender_name"),
                row.getStringOrNull("sender_character"),
                row.getString("audience"),
                row.getStringOrNull("kind"),
                row.getString("body"),
                row.getString("created_at"),
            )
        }
        rows
    }

    fun listAll(sessionId: Long): List<MessageRow> = db.read { connection ->
        connection.query(
            """SELECT m.*, p.real_name AS sender_name, ch.name AS sender_character
               FROM messages m
               LEFT JOIN players p ON p.id = m.sender_player_id
               LEFT JOIN characters ch ON ch.id = m.sender_character_id
               WHERE m.session_id = ?
               ORDER BY m.id ASC""",
            sessionId,
        ) { row ->
            MessageRow(
                row.getLong("id"),
                row.getLong("sender_player_id").takeIf { !row.wasNull() },
                row.getStringOrNull("sender_name"),
                row.getStringOrNull("sender_character"),
                row.getString("audience"),
                row.getStringOrNull("kind"),
                row.getString("body"),
                row.getString("created_at"),
            )
        }
    }

    fun recipientMap(messageIds: List<Long>): Map<Long, List<Long>> = db.read { connection -> readers(connection, messageIds) }

    fun readSet(playerId: Long): Set<Long> = db.read { connection ->
        connection.query("SELECT message_id FROM message_reads WHERE player_id = ?", playerId) {
            it.getLong("message_id")
        }.toSet()
    }

    fun markRead(messageId: Long, playerId: Long) = db.read { connection ->
        connection.update(
            "INSERT OR IGNORE INTO message_reads(message_id, player_id, read_at) VALUES(?,?,?)",
            messageId,
            playerId,
            now(),
        )
    }
}
