package com.tablecompanion.db

/** A blessing or a curse the GM can hand out; the same list is reused for every player. */
data class ConditionRow(val id: Long, val kind: String, val name: String)

const val BLESSING = "blessing"
const val CURSE = "curse"

private val DEFAULT_CONDITIONS = listOf(
    BLESSING to "Well rested",
    BLESSING to "Blessed",
    BLESSING to "Inspired",
    BLESSING to "Fortified",
    CURSE to "Cursed",
    CURSE to "Poisoned",
    CURSE to "Exhausted",
    CURSE to "Wounded",
)

class ConditionStore(private val db: Db) {

    fun conditions(campaignId: Long): List<ConditionRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM conditions WHERE campaign_id = ? ORDER BY kind, sort_order, id",
            campaignId,
        ) { row -> ConditionRow(row.getLong("id"), row.getString("kind"), row.getString("name")) }
    }

    /** Returns null when that name is already on the list, so a double tap cannot duplicate it. */
    fun add(campaignId: Long, kind: String, name: String): Long? = db.tx { connection ->
        val existing = connection.query(
            "SELECT id FROM conditions WHERE campaign_id = ? AND kind = ? AND lower(name) = lower(?)",
            campaignId,
            kind,
            name,
        ) { it.getLong("id") }.firstOrNull()
        if (existing != null) {
            null
        } else {
            val order = connection.query(
                "SELECT COALESCE(MAX(sort_order), 0) + 1 AS next FROM conditions WHERE campaign_id = ?",
                campaignId,
            ) { it.getInt("next") }.first()
            connection.insert(
                "INSERT INTO conditions(campaign_id, kind, name, sort_order) VALUES(?,?,?,?)",
                campaignId,
                kind,
                name,
                order,
            )
        }
    }

    fun remove(campaignId: Long, conditionId: Long) = db.read { connection ->
        connection.update("DELETE FROM conditions WHERE id = ? AND campaign_id = ?", conditionId, campaignId)
    }

    fun count(campaignId: Long): Int = db.read { connection ->
        connection.query("SELECT COUNT(*) AS total FROM conditions WHERE campaign_id = ?", campaignId) {
            it.getInt("total")
        }.first()
    }

    fun apply(playerId: Long, conditionId: Long) = db.read { connection ->
        connection.update(
            "INSERT OR IGNORE INTO player_conditions(player_id, condition_id, applied_at) VALUES(?,?,?)",
            playerId,
            conditionId,
            now(),
        )
    }

    fun clear(playerId: Long, conditionId: Long) = db.read { connection ->
        connection.update(
            "DELETE FROM player_conditions WHERE player_id = ? AND condition_id = ?",
            playerId,
            conditionId,
        )
    }

    /** playerId -> condition ids, for the whole campaign in one query. */
    fun appliedByPlayer(campaignId: Long): Map<Long, List<Long>> = db.read { connection ->
        connection.query(
            """SELECT pc.player_id, pc.condition_id FROM player_conditions pc
               JOIN players p ON p.id = pc.player_id
               JOIN conditions c ON c.id = pc.condition_id
               WHERE p.campaign_id = ? AND c.campaign_id = ?
               ORDER BY pc.condition_id""",
            campaignId,
            campaignId,
        ) { row -> row.getLong("player_id") to row.getLong("condition_id") }
            .groupBy({ it.first }, { it.second })
    }

    /** Gives a brand new campaign something to pick from on the first session. */
    fun seedDefaults(campaignId: Long) {
        DEFAULT_CONDITIONS.forEachIndexed { index, (kind, name) ->
            db.read { connection ->
                connection.insert(
                    "INSERT INTO conditions(campaign_id, kind, name, sort_order) VALUES(?,?,?,?)",
                    campaignId,
                    kind,
                    name,
                    index,
                )
            }
        }
    }
}
