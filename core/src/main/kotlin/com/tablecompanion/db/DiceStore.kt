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

    fun recent(sessionId: Long, limit: Int = 50): List<DiceRollRow> = db.read { connection ->
        connection.query(
            """SELECT d.*, COALESCE(p.real_name, 'GM') AS player_name, c.name AS character_name
               FROM dice_rolls d
               LEFT JOIN players p ON p.id = d.player_id
               LEFT JOIN characters c ON c.id = d.character_id
               WHERE d.session_id = ?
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
