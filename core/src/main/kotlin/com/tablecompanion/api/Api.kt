package com.tablecompanion.api

import com.tablecompanion.AppJson
import com.tablecompanion.HostConfig
import com.tablecompanion.auth.GmSessions
import com.tablecompanion.db.CharacterRow
import com.tablecompanion.db.PlayerRow
import com.tablecompanion.db.SessionRow
import com.tablecompanion.db.Store
import com.tablecompanion.model.CharacterDto
import com.tablecompanion.model.MeDto
import com.tablecompanion.model.ThemeDto
import com.tablecompanion.realtime.HostAlerts
import com.tablecompanion.realtime.Hub
import kotlinx.serialization.json.Json

data class Intent(val player: PlayerRow, val character: CharacterRow?, val deviceId: Long)

class Api(
    val store: Store,
    val hub: Hub,
    val config: HostConfig,
    val ip: String,
    val gm: GmSessions,
    /** Shown to the GM so players can compare it with the warning their device shows. */
    val certificateFingerprint: String,
    val alerts: HostAlerts = HostAlerts.NONE,
    /**
     * Stops the host process itself when the GM asks from the browser. The Android host
     * hands in the service's stop; the desktop host leaves it null, so it is not offered.
     */
    val onStopHosting: (() -> Unit)? = null,
) {
    val json: Json = AppJson

    fun session(): SessionRow = store.session()

    fun url(): String = "https://$ip:${config.port}"

    fun theme(): ThemeDto = runCatching {
        json.decodeFromString(ThemeDto.serializer(), store.players.campaign(store.campaignId).themeJson)
    }.getOrElse { ThemeDto() }

    fun characterDto(row: CharacterRow?): CharacterDto? =
        row?.let { CharacterDto(it.id, it.name, it.race, it.status) }

    fun meDto(intent: Intent): MeDto {
        val retired = store.players.charactersForPlayer(intent.player.id).filter { it.status != "active" }
        return MeDto(
            playerId = intent.player.id,
            realName = intent.player.realName,
            isGm = false,
            partyMuted = intent.player.partyMuted,
            character = characterDto(intent.character),
            retiredCharacters = retired.map { CharacterDto(it.id, it.name, it.race, it.status) },
            townId = intent.character?.let { store.players.locationOf(it.id) },
            partyChatPaused = session().partyChatPaused,
        )
    }

    fun gmMeDto(): MeDto = MeDto(
        isGm = true,
        realName = "Game Master",
        partyChatPaused = session().partyChatPaused,
    )
}
