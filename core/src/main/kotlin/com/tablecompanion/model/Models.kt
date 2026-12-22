package com.tablecompanion.model

import kotlinx.serialization.Serializable

// ---------- identities ----------

@Serializable
data class CharacterDto(
    val id: Long,
    val name: String,
    val race: String,
    val status: String,
)

@Serializable
data class MeDto(
    val playerId: Long? = null,
    val realName: String = "",
    val isGm: Boolean = false,
    val partyMuted: Boolean = false,
    val character: CharacterDto? = null,
    val retiredCharacters: List<CharacterDto> = emptyList(),
    val townId: Long? = null,
    val partyChatPaused: Boolean = false,
)

// ---------- messages ----------

@Serializable
data class MessageDto(
    val id: Long,
    val senderPlayerId: Long? = null,
    val senderName: String,
    val senderCharacter: String? = null,
    val fromGm: Boolean,
    val audience: String,
    val kind: String? = null,
    val body: String,
    val createdAt: String,
    val recipientIds: List<Long> = emptyList(),
    val mine: Boolean = false,
    val read: Boolean = true,
)

@Serializable
data class SendMessageRequest(
    val audience: String,
    val body: String,
    val kind: String? = null,
    val recipientIds: List<Long> = emptyList(),
)

// ---------- notes ----------

@Serializable
data class NoteDto(
    val id: Long,
    val title: String,
    val body: String,
    val visibility: String,
    val pinned: Boolean,
    val recipientIds: List<Long> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class NoteRequest(
    val title: String,
    val body: String,
    val visibility: String = "all",
    val recipientIds: List<Long> = emptyList(),
    val pinned: Boolean = false,
)

// ---------- journeys ----------

/** One part of a journey. The GM ticks it when the party finishes it. */
@Serializable
data class JourneyPartDto(
    val id: Long,
    val text: String,
    val done: Boolean = false,
)

/** A goal the party works toward, with the parts that lead there and an optional reward line. */
@Serializable
data class JourneyDto(
    val id: Long,
    val title: String,
    val goal: String = "",
    val reward: String = "",
    val parts: List<JourneyPartDto> = emptyList(),
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Serializable
data class PlayerNoteDto(
    val id: Long,
    val title: String,
    val body: String,
    val revision: Int,
    val updatedAt: String,
)

@Serializable
data class PlayerNoteRequest(
    val title: String,
    val body: String,
    val revision: Int,
)

/** One volume on a player's shelf: a campaign's entries, open while it is the current campaign. */
@Serializable
data class JournalVolumeDto(
    val id: Long,
    val number: Int,
    val campaignName: String,
    val characterName: String = "",
    val openedAt: String,
    val closedAt: String? = null,
    val imported: Boolean = false,
    val entries: List<PlayerNoteDto> = emptyList(),
)

@Serializable
data class JournalEntryExport(
    val title: String,
    val body: String,
    val updatedAt: String = "",
)

@Serializable
data class JournalVolumeExport(
    val campaignName: String,
    val characterName: String = "",
    val number: Int = 1,
    val openedAt: String = "",
    val closedAt: String? = null,
    val entries: List<JournalEntryExport> = emptyList(),
)

/** The portable file a player keeps: enough to rebuild their shelf on another host. */
@Serializable
data class JournalExport(
    val format: String,
    val version: Int = 1,
    val owner: String = "",
    val exportedAt: String = "",
    val volumes: List<JournalVolumeExport> = emptyList(),
)

const val JOURNAL_FORMAT = "table-companion.journal"

// ---------- reference data ----------

@Serializable
data class ScriptoraDto(
    val id: Long,
    val reference: String,
    val text: String,
    val cost: String,
    val limits: String,
    val effect: String,
    val unlocked: Boolean = false,
    val unlockedPlayerIds: List<Long> = emptyList(),
)

@Serializable
data class BookDto(
    val id: Long,
    val title: String,
    val author: String = "",
    val skills: String = "",
    val volumes: String = "",
    val studyYield: String = "",
    val setBonus: String = "",
    val unlocked: Boolean = false,
    val unlockedPlayerIds: List<Long> = emptyList(),
    /** True when the book's text gave a readable volume list and study yield. */
    val trackable: Boolean = false,
    val studyVolumes: List<BookVolumeDto> = emptyList(),
    /** The most skill points the whole book can add to one player. */
    val studyCap: Int = 0,
    /** The skill points this player has earned from the book so far. */
    val studyAwarded: Int = 0,
    /** The volumes this player has read. */
    val studyMarks: List<BookMarkDto> = emptyList(),
    /** Every player's progress with the book, for the GM console. */
    val studyByPlayer: List<BookStudyDto> = emptyList(),
)

/** One volume of a book, in reading order, with the points each way of reading it awards. */
@Serializable
data class BookVolumeDto(
    val index: Int,
    val label: String,
    val tier: Int,
    val soloPoints: Int,
    val groupPoints: Int,
)

/** A volume a player has read: "solo" earns the full rate, "group" the reduced rate. */
@Serializable
data class BookMarkDto(val volume: Int, val mode: String, val readAt: String)

/** One player's study of a book: how many volumes, and how many skill points out of the cap. */
@Serializable
data class BookStudyDto(val playerId: Long, val realName: String, val read: Int, val awarded: Int)

@Serializable
data class BestiaryEntryDto(
    val id: Long,
    val group: String,
    val name: String,
    val tier: String,
    val exp: String,
    val level: Int? = null,
    val hp: Int? = null,
    val ac: Int? = null,
    val primaryAttack: String = "",
    val traits: Map<String, Int> = emptyMap(),
    val governingTrait: String = "",
    val incomplete: Boolean = false,
    val visible: Boolean = false,
)

@Serializable
data class ShopItemDto(
    val id: Long,
    val name: String,
    val description: String,
    val costText: String,
    val priceCc: Int? = null,
    val availability: String = "",
)

@Serializable
data class ShopDto(
    val id: Long,
    val name: String,
    val keeper: String,
    val category: String,
    val hidden: Boolean = false,
    val items: List<ShopItemDto> = emptyList(),
)

@Serializable
data class TownDto(
    val id: Long,
    val name: String,
    val visited: Boolean,
    val current: Boolean = false,
    val shops: List<ShopDto> = emptyList(),
)

@Serializable
data class RaceDto(val id: Long, val name: String)

// ---------- blessings and curses ----------

@Serializable
data class ConditionDto(val id: Long, val kind: String, val name: String)

// ---------- dice ----------

@Serializable
data class DiceRollDto(
    val id: Long,
    val playerId: Long? = null,
    val playerName: String,
    val characterName: String? = null,
    val diceSpec: String,
    val results: List<Int>,
    val total: Int,
    val createdAt: String,
)

@Serializable
data class DiceRequest(val count: Int = 1, val sides: Int = 20, val modifier: Int = 0)

// ---------- joining ----------

@Serializable
data class JoinRequestBody(
    val joinCode: String = "",
    val realName: String = "",
    val characterName: String = "",
    val race: String = "",
)

@Serializable
data class JoinAccepted(val requestId: Long, val pollToken: String)

@Serializable
data class JoinStatus(
    val status: String,
    val me: MeDto? = null,
    val message: String? = null,
)

@Serializable
data class NewCharacterBody(val characterName: String, val race: String)

// ---------- gm ----------

@Serializable
data class DeviceSummary(
    val id: Long,
    val label: String,
    val createdAt: String,
    val lastSeenAt: String,
    val revoked: Boolean,
)

@Serializable
data class PlayerSummary(
    val id: Long,
    val realName: String,
    val character: CharacterDto? = null,
    val retiredCharacters: List<CharacterDto> = emptyList(),
    val partyMuted: Boolean = false,
    val revoked: Boolean = false,
    val connected: Boolean = false,
    val townId: Long? = null,
    val devices: List<DeviceSummary> = emptyList(),
    val conditionIds: List<Long> = emptyList(),
)

@Serializable
data class PendingRequest(
    val id: Long,
    val kind: String,
    val realName: String,
    val characterName: String,
    val race: String,
    val createdAt: String,
    val playerId: Long? = null,
)

@Serializable
data class HostInfo(
    val url: String,
    val ip: String,
    val port: Int,
    val joinCode: String,
    val campaignName: String,
    val sessionName: String,
    val sessionStartedAt: String,
    val qrUrl: String = "/api/qr.png",
    /** True when the host can be stopped from the GM console (the tablet host). */
    val stoppable: Boolean = false,
    /** SHA-256 of the host's certificate, shown so players can compare it. */
    val certificateFingerprint: String = "",
)

@Serializable
data class GmState(
    val host: HostInfo,
    val players: List<PlayerSummary> = emptyList(),
    val pending: List<PendingRequest> = emptyList(),
    val partyChatPaused: Boolean = false,
    val theme: ThemeDto = ThemeDto(),
    val races: List<RaceDto> = emptyList(),
    val conditions: List<ConditionDto> = emptyList(),
)

@Serializable
data class ThemeDto(
    val bg: String = "#1b1b1b",
    val text: String = "#f2f2f2",
    val accent: String = "#c9a227",
    val font: String = "Georgia, serif",
    val fontSize: String = "16px",
)

@Serializable
data class OkResponse(val ok: Boolean = true, val message: String? = null)

@Serializable
data class ApiError(val error: String)

@Serializable
data class PartyMemberDto(val id: Long, val realName: String, val characterName: String)

@Serializable
data class PublicInfo(
    val campaignName: String,
    val sessionName: String,
    val races: List<RaceDto>,
    val theme: ThemeDto,
    val party: List<PartyMemberDto> = emptyList(),
    val requiresJoinCode: Boolean = true,
)

// ---------- imports ----------

@Serializable
data class ImportPreview(
    val kind: String,
    val encoding: String,
    val columns: List<String>,
    val rows: List<List<String>>,
    val warnings: List<String>,
    val totalRows: Int,
)

@Serializable
data class ImportResult(
    val kind: String,
    val imported: Int,
    val skipped: Int,
    val warnings: List<String>,
)
