package com.tablecompanion.db

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

class DiceStore(private val db: Db) {

    fun record(
        sessionId: Long,
        playerId: Long?,
        characterId: Long?,
        diceSpec: String,
        results: List<Int>,
        total: Int,
    ): Long = db.read { connection ->
        connection.insert(
            """INSERT INTO dice_rolls(session_id, player_id, character_id, dice_spec, results_json, total, created_at)
               VALUES(?,?,?,?,?,?,?)""",
            sessionId,
            playerId,
            characterId,
            diceSpec,
            com.tablecompanion.AppJson.encodeToString(ListSerializer(Int.serializer()), results),
            total,
            now(),
        )
    }

    /**
     * The latest rolls. [includeGm] is false for players: GM rolls are kept on the GM console,
     * so they never leave the host. A GM roll has no player row, which is how it is told apart.
     */
    fun recent(sessionId: Long, limit: Int = 50, includeGm: Boolean = true): List<DiceRollRow> = db.read { connection ->
        val visibility = if (includeGm) "" else " AND d.player_id IS NOT NULL"
        connection.query(
            """SELECT d.*, COALESCE(p.real_name, 'GM') AS player_name, c.name AS character_name
               FROM dice_rolls d
               LEFT JOIN players p ON p.id = d.player_id
               LEFT JOIN characters c ON c.id = d.character_id
               WHERE d.session_id = ?$visibility
               ORDER BY d.id DESC
               LIMIT ?""",
            sessionId,
            limit,
        ) { row ->
            DiceRollRow(
                row.getLong("id"),
                row.getLong("player_id").takeIf { !row.wasNull() },
                row.getString("player_name"),
                row.getStringOrNull("character_name"),
                row.getString("dice_spec"),
                row.getString("results_json"),
                row.getInt("total"),
                row.getString("created_at"),
            )
        }
    }
}
