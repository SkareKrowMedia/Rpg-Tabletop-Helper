package com.tablecompanion.db

import java.time.Instant

private val DEFAULT_RACES = listOf("Human", "Elf", "Dwarf", "Saurian", "Felid")
private val DEFAULT_THEME = """{"bg":"#1b1b1b","text":"#f2f2f2","accent":"#c9a227","font":"Georgia, serif","fontSize":"16px"}"""

fun now(): String = Instant.now().toString()

class PlayerStore(private val db: Db) {

    fun ensureCampaign(name: String): Long = db.tx { connection ->
        val existing = connection.query("SELECT id FROM campaigns ORDER BY id LIMIT 1") { it.getLong("id") }.firstOrNull()
        if (existing != null) {
            existing
        } else {
            val id = connection.insert(
                "INSERT INTO campaigns(name, created_at, theme_json) VALUES(?,?,?)",
                name,
                now(),
                DEFAULT_THEME,
            )
            DEFAULT_RACES.forEachIndexed { index, race ->
                connection.update(
                    "INSERT INTO races(campaign_id, name, sort_order, active) VALUES(?,?,?,1)",
                    id,
                    race,
                    index,
                )
            }
            id
        }
    }

    fun campaign(campaignId: Long): CampaignRow = db.read { connection ->
        connection.query("SELECT * FROM campaigns WHERE id = ?", campaignId) { row ->
            CampaignRow(row.getLong("id"), row.getString("name"), row.getString("created_at"), row.getString("theme_json"))
        }.first()
    }

    fun setTheme(campaignId: Long, themeJson: String) = db.read { connection ->
        connection.update("UPDATE campaigns SET theme_json = ? WHERE id = ?", themeJson, campaignId)
    }

    fun ensureSession(campaignId: Long, name: String, joinCode: String): SessionRow = db.tx { connection ->
        val existing = connection.query("SELECT * FROM sessions WHERE campaign_id = ? ORDER BY id LIMIT 1", campaignId) { row ->
            SessionRow(
                row.getLong("id"),
                row.getLong("campaign_id"),
                row.getString("name"),
                row.getString("started_at"),
                row.getString("join_code"),
                row.bool("party_chat_paused"),
            )
        }.firstOrNull()
        existing ?: run {
            val id = connection.insert(
                "INSERT INTO sessions(campaign_id, name, started_at, join_code, party_chat_paused) VALUES(?,?,?,?,0)",
                campaignId,
                name,
                now(),
                joinCode,
            )
            SessionRow(id, campaignId, name, now(), joinCode, false)
        }
    }

    fun session(sessionId: Long): SessionRow = db.read { connection ->
        connection.query("SELECT * FROM sessions WHERE id = ?", sessionId) { row ->
            SessionRow(
                row.getLong("id"),
                row.getLong("campaign_id"),
                row.getString("name"),
                row.getString("started_at"),
                row.getString("join_code"),
                row.bool("party_chat_paused"),
            )
        }.first()
    }

    fun setPartyChatPaused(sessionId: Long, paused: Boolean) = db.read { connection ->
        connection.update("UPDATE sessions SET party_chat_paused = ? WHERE id = ?", if (paused) 1 else 0, sessionId)
    }

    fun setJoinCode(sessionId: Long, code: String) = db.read { connection ->
        connection.update("UPDATE sessions SET join_code = ? WHERE id = ?", code, sessionId)
    }

    // ---------- players, characters, devices ----------

    fun createPlayer(campaignId: Long, realName: String): Long = db.read { connection ->
        connection.insert(
            "INSERT INTO players(campaign_id, real_name, first_joined_at, last_seen_at) VALUES(?,?,?,?)",
            campaignId,
            realName,
            now(),
            now(),
        )
    }

    fun player(id: Long): PlayerRow? = db.read { connection ->
        connection.query("SELECT * FROM players WHERE id = ?", id) { row ->
            PlayerRow(
                row.getLong("id"),
                row.getLong("campaign_id"),
                row.getString("real_name"),
                row.bool("revoked"),
                row.bool("party_muted"),
                row.getString("first_joined_at"),
                row.getString("last_seen_at"),
            )
        }.firstOrNull()
    }

    fun players(campaignId: Long): List<PlayerRow> = db.read { connection ->
        connection.query("SELECT * FROM players WHERE campaign_id = ? ORDER BY id", campaignId) { row ->
            PlayerRow(
                row.getLong("id"),
                row.getLong("campaign_id"),
                row.getString("real_name"),
                row.bool("revoked"),
                row.bool("party_muted"),
                row.getString("first_joined_at"),
                row.getString("last_seen_at"),
            )
        }
    }

    fun touchPlayer(id: Long) = db.read { connection ->
        connection.update("UPDATE players SET last_seen_at = ? WHERE id = ?", now(), id)
    }

    fun setPartyMuted(playerId: Long, muted: Boolean) = db.read { connection ->
        connection.update("UPDATE players SET party_muted = ? WHERE id = ?", if (muted) 1 else 0, playerId)
    }

    fun revokePlayer(playerId: Long) = db.tx { connection ->
        connection.update("UPDATE players SET revoked = 1 WHERE id = ?", playerId)
        connection.update("UPDATE player_devices SET revoked = 1 WHERE player_id = ?", playerId)
    }

    /** Clears the revoked flag so a kicked player who re-joins can play again. */
    fun unrevokePlayer(playerId: Long) = db.tx { connection ->
        connection.update("UPDATE players SET revoked = 0 WHERE id = ?", playerId)
        connection.update("UPDATE player_devices SET revoked = 0 WHERE player_id = ?", playerId)
    }

    fun createCharacter(campaignId: Long, playerId: Long, name: String, race: String): Long = db.read { connection ->
        connection.insert(
            "INSERT INTO characters(campaign_id, player_id, name, race, status, created_at) VALUES(?,?,?,?, 'active', ?)",
            campaignId,
            playerId,
            name,
            race,
            now(),
        )
    }

    fun character(id: Long): CharacterRow? = db.read { connection ->
        connection.query("SELECT * FROM characters WHERE id = ?", id) { row ->
            CharacterRow(
                row.getLong("id"),
                row.getLong("player_id"),
                row.getString("name"),
                row.getString("race"),
                row.getString("status"),
            )
        }.firstOrNull()
    }

    fun activeCharacter(playerId: Long): CharacterRow? = db.read { connection ->
        connection.query(
            "SELECT * FROM characters WHERE player_id = ? AND status = 'active' ORDER BY id DESC LIMIT 1",
            playerId,
        ) { row ->
            CharacterRow(
                row.getLong("id"),
                row.getLong("player_id"),
                row.getString("name"),
                row.getString("race"),
                row.getString("status"),
            )
        }.firstOrNull()
    }

    fun charactersForPlayer(playerId: Long): List<CharacterRow> = db.read { connection ->
        connection.query("SELECT * FROM characters WHERE player_id = ? ORDER BY id DESC", playerId) { row ->
            CharacterRow(
                row.getLong("id"),
                row.getLong("player_id"),
                row.getString("name"),
                row.getString("race"),
                row.getString("status"),
            )
        }
    }

    fun retireCharacter(characterId: Long, status: String = "deceased", note: String? = null) = db.read { connection ->
        connection.update(
            "UPDATE characters SET status = ?, retired_at = ?, death_note = ? WHERE id = ?",
            status,
            now(),
            note,
            characterId,
        )
    }

    fun createDevice(playerId: Long, tokenHash: String, label: String): Long = db.read { connection ->
        connection.insert(
            "INSERT INTO player_devices(player_id, token_hash, label, created_at, last_seen_at) VALUES(?,?,?,?,?)",
            playerId,
            tokenHash,
            label,
            now(),
            now(),
        )
    }

    fun device(id: Long): DeviceRow? = db.read { connection ->
        connection.query("SELECT * FROM player_devices WHERE id = ?", id) { row ->
            DeviceRow(
                row.getLong("id"),
                row.getLong("player_id"),
                row.getString("label"),
                row.getString("created_at"),
                row.getString("last_seen_at"),
                row.bool("revoked"),
            )
        }.firstOrNull()
    }

    fun deviceByHash(tokenHash: String): DeviceRow? = db.read { connection ->
        connection.query("SELECT * FROM player_devices WHERE token_hash = ?", tokenHash) { row ->
            DeviceRow(
                row.getLong("id"),
                row.getLong("player_id"),
                row.getString("label"),
                row.getString("created_at"),
                row.getString("last_seen_at"),
                row.bool("revoked"),
            )
        }.firstOrNull()
    }

    fun touchDevice(id: Long) = db.read { connection ->
        connection.update("UPDATE player_devices SET last_seen_at = ? WHERE id = ?", now(), id)
    }

    /**
     * Moves a device to a new secret once its join is approved, so the token the page
     * polled with never becomes the device's cookie. The old hash has to still be the one
     * on the row, which keeps two overlapping polls from overwriting each other.
     */
    fun rotateDevice(deviceId: Long, oldHash: String, newHash: String): Boolean = db.read { connection ->
        connection.update(
            "UPDATE player_devices SET token_hash = ?, revoked = 0 WHERE id = ? AND token_hash = ?",
            newHash,
            deviceId,
            oldHash,
        ) > 0
    }

    fun devicesForPlayer(playerId: Long): List<DeviceRow> = db.read { connection ->
        connection.query("SELECT * FROM player_devices WHERE player_id = ? ORDER BY id", playerId) { row ->
            DeviceRow(
                row.getLong("id"),
                row.getLong("player_id"),
                row.getString("label"),
                row.getString("created_at"),
                row.getString("last_seen_at"),
                row.bool("revoked"),
            )
        }
    }

    fun revokeDevice(deviceId: Long) = db.read { connection ->
        connection.update("UPDATE player_devices SET revoked = 1 WHERE id = ?", deviceId)
    }

    // ---------- join / new character requests ----------

    fun createJoinRequest(
        campaignId: Long,
        kind: String,
        playerId: Long?,
        realName: String,
        characterName: String,
        race: String,
        pollTokenHash: String,
    ): Long = db.read { connection ->
        connection.insert(
            """INSERT INTO join_requests(campaign_id, kind, player_id, real_name, character_name, race, status, created_at, poll_token_hash)
               VALUES(?,?,?,?,?,?, 'pending', ?, ?)""",
            campaignId,
            kind,
            playerId,
            realName,
            characterName,
            race,
            now(),
            pollTokenHash,
        )
    }

    fun pendingRequests(campaignId: Long): List<JoinRequestRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM join_requests WHERE campaign_id = ? AND status = 'pending' ORDER BY id",
            campaignId,
        ) { row ->
            JoinRequestRow(
                row.getLong("id"),
                row.getString("kind"),
                row.getLong("player_id").takeIf { !row.wasNull() },
                row.getString("real_name"),
                row.getString("character_name"),
                row.getString("race"),
                row.getString("status"),
                row.getString("created_at"),
            )
        }
    }

    fun joinRequest(id: Long): JoinRequestRow? = db.read { connection ->
        connection.query("SELECT * FROM join_requests WHERE id = ?", id) { row ->
            JoinRequestRow(
                row.getLong("id"),
                row.getString("kind"),
                row.getLong("player_id").takeIf { !row.wasNull() },
                row.getString("real_name"),
                row.getString("character_name"),
                row.getString("race"),
                row.getString("status"),
                row.getString("created_at"),
            )
        }.firstOrNull()
    }

    fun resolveJoinRequest(id: Long, status: String) = db.read { connection ->
        connection.update("UPDATE join_requests SET status = ? WHERE id = ?", status, id)
    }

    /** The poll token doubles as the device token once the GM approves the join. */
    fun pollTokenHash(id: Long): String? = db.read { connection ->
        connection.query("SELECT poll_token_hash FROM join_requests WHERE id = ?", id) {
            it.getString("poll_token_hash")
        }.firstOrNull()
    }

    fun joinRequestByPollHash(hash: String): Pair<Long, JoinRequestRow>? = db.read { connection ->
        connection.query("SELECT * FROM join_requests WHERE poll_token_hash = ?", hash) { row ->
            val request = JoinRequestRow(
                row.getLong("id"),
                row.getString("kind"),
                row.getLong("player_id").takeIf { !row.wasNull() },
                row.getString("real_name"),
                row.getString("character_name"),
                row.getString("race"),
                row.getString("status"),
                row.getString("created_at"),
            )
            request.id to request
        }.firstOrNull()
    }

    // ---------- races ----------

    fun races(campaignId: Long): List<RaceRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM races WHERE campaign_id = ? AND active = 1 ORDER BY sort_order, id",
            campaignId,
        ) { row -> RaceRow(row.getLong("id"), row.getString("name")) }
    }

    fun addRace(campaignId: Long, name: String): Long = db.read { connection ->
        val order = connection.query(
            "SELECT COALESCE(MAX(sort_order), 0) + 1 AS next FROM races WHERE campaign_id = ?",
            campaignId,
        ) { it.getInt("next") }.first()
        connection.insert(
            "INSERT INTO races(campaign_id, name, sort_order, active) VALUES(?,?,?,1)",
            campaignId,
            name,
            order,
        )
    }

    fun removeRace(campaignId: Long, raceId: Long) = db.read { connection ->
        connection.update("DELETE FROM races WHERE id = ? AND campaign_id = ?", raceId, campaignId)
    }

    // ---------- locations ----------

    fun locationOf(characterId: Long): Long? = db.read { connection ->
        connection.query("SELECT town_id FROM character_location WHERE character_id = ?", characterId) {
            it.getLong("town_id")
        }.firstOrNull()
    }

    fun setCharacterLocation(characterId: Long, townId: Long) = db.read { connection ->
        connection.update(
            "INSERT INTO character_location(character_id, town_id) VALUES(?, ?) ON CONFLICT(character_id) DO UPDATE SET town_id = excluded.town_id",
            characterId,
            townId,
        )
        connection.update("UPDATE towns SET visited = 1 WHERE id = ?", townId)
    }
}
