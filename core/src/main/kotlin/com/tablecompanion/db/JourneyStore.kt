package com.tablecompanion.db

/** Journeys: the GM's goals for the party, with the parts the GM ticks off as they are done. */
class JourneyStore(private val db: Db) {

    fun journeys(campaignId: Long): List<JourneyRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM journeys WHERE campaign_id = ? ORDER BY id",
            campaignId,
        ) { it.toJourney() }
    }

    fun journey(id: Long): JourneyRow? = db.read { connection ->
        connection.query("SELECT * FROM journeys WHERE id = ?", id) { it.toJourney() }.firstOrNull()
    }

    /** Every part of every journey in this campaign, in the order the GM added them. */
    fun partsForCampaign(campaignId: Long): List<JourneyPartRow> = db.read { connection ->
        connection.query(
            """SELECT p.* FROM journey_parts p
               JOIN journeys j ON j.id = p.journey_id
               WHERE j.campaign_id = ?
               ORDER BY p.journey_id, p.sort_order, p.id""",
            campaignId,
        ) { it.toPart() }
    }

    fun part(id: Long): JourneyPartRow? = db.read { connection ->
        connection.query("SELECT * FROM journey_parts WHERE id = ?", id) { it.toPart() }.firstOrNull()
    }

    /** The journey a part belongs to, so a route can check the part is in this campaign. */
    fun journeyOfPart(partId: Long): JourneyRow? = db.read { connection ->
        connection.query(
            """SELECT j.* FROM journeys j
               JOIN journey_parts p ON p.journey_id = j.id
               WHERE p.id = ?""",
            partId,
        ) { it.toJourney() }.firstOrNull()
    }

    fun countParts(journeyId: Long): Int = db.read { connection ->
        connection.query(
            "SELECT COUNT(*) AS n FROM journey_parts WHERE journey_id = ?",
            journeyId,
        ) { it.getInt("n") }.first()
    }

    fun create(campaignId: Long, title: String, goal: String, reward: String): Long = db.read { connection ->
        val stamp = now()
        connection.insert(
            """INSERT INTO journeys(campaign_id, title, goal, reward, created_at, updated_at)
               VALUES(?,?,?,?,?,?)""",
            campaignId,
            title,
            goal,
            reward,
            stamp,
            stamp,
        )
    }

    fun update(journeyId: Long, title: String, goal: String, reward: String) = db.read { connection ->
        connection.update(
            "UPDATE journeys SET title = ?, goal = ?, reward = ?, updated_at = ? WHERE id = ?",
            title,
            goal,
            reward,
            now(),
            journeyId,
        )
        Unit
    }

    fun delete(journeyId: Long) = db.read { connection ->
        connection.update("DELETE FROM journeys WHERE id = ?", journeyId)
    }

    fun addPart(journeyId: Long, text: String): Long = db.tx { connection ->
        val next = connection.query(
            "SELECT COALESCE(MAX(sort_order), 0) + 1 AS n FROM journey_parts WHERE journey_id = ?",
            journeyId,
        ) { it.getInt("n") }.first()
        connection.insert(
            "INSERT INTO journey_parts(journey_id, text, done, sort_order, created_at) VALUES(?,?,0,?,?)",
            journeyId,
            text,
            next,
            now(),
        )
    }

    fun setPartDone(partId: Long, done: Boolean) = db.read { connection ->
        connection.update(
            "UPDATE journey_parts SET done = ?, done_at = ? WHERE id = ?",
            if (done) 1 else 0,
            if (done) now() else null,
            partId,
        )
        Unit
    }

    fun deletePart(partId: Long) = db.read { connection ->
        connection.update("DELETE FROM journey_parts WHERE id = ?", partId)
    }

    private fun Row.toJourney() = JourneyRow(
        id = getLong("id"),
        campaignId = getLong("campaign_id"),
        title = getString("title"),
        goal = getString("goal"),
        reward = getString("reward"),
        createdAt = getString("created_at"),
        updatedAt = getString("updated_at"),
    )

    private fun Row.toPart() = JourneyPartRow(
        id = getLong("id"),
        journeyId = getLong("journey_id"),
        text = getString("text"),
        done = bool("done"),
        sortOrder = getInt("sort_order"),
    )
}
