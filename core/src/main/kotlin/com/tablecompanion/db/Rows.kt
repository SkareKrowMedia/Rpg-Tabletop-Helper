package com.tablecompanion.db

data class CampaignRow(
    val id: Long,
    val name: String,
    val createdAt: String,
    val themeJson: String,
)

data class SessionRow(
    val id: Long,
    val campaignId: Long,
    val name: String,
    val startedAt: String,
    val joinCode: String,
    val partyChatPaused: Boolean,
)

data class PlayerRow(
    val id: Long,
    val campaignId: Long,
    val realName: String,
    val revoked: Boolean,
    val partyMuted: Boolean,
    val firstJoinedAt: String,
    val lastSeenAt: String,
)

data class CharacterRow(
    val id: Long,
    val playerId: Long,
    val name: String,
    val race: String,
    val status: String,
)

data class DeviceRow(
    val id: Long,
    val playerId: Long,
    val label: String,
    val createdAt: String,
    val lastSeenAt: String,
    val revoked: Boolean,
)

data class JoinRequestRow(
    val id: Long,
    val kind: String,
    val playerId: Long?,
    val realName: String,
    val characterName: String,
    val race: String,
    val status: String,
    val createdAt: String,
)

data class RaceRow(val id: Long, val name: String)

data class MessageRow(
    val id: Long,
    val senderPlayerId: Long?,
    val senderName: String?,
    val senderCharacter: String?,
    val audience: String,
    val kind: String?,
    val body: String,
    val createdAt: String,
)

data class NoteRow(
    val id: Long,
    val title: String,
    val body: String,
    val visibility: String,
    val pinned: Boolean,
    val createdAt: String,
    val updatedAt: String,
)

data class JourneyRow(
    val id: Long,
    val campaignId: Long,
    val title: String,
    val goal: String,
    val reward: String,
    val createdAt: String,
    val updatedAt: String,
)

data class JourneyPartRow(
    val id: Long,
    val journeyId: Long,
    val text: String,
    val done: Boolean,
    val sortOrder: Int,
)

data class PlayerNoteRow(
    val id: Long,
    val volumeId: Long?,
    val title: String,
    val body: String,
    val revision: Int,
    val updatedAt: String,
)

/** One volume of a player's journal: a campaign's worth of entries. */
data class JournalVolumeRow(
    val id: Long,
    val playerId: Long,
    val campaignId: Long?,
    val campaignName: String,
    val characterName: String,
    val number: Int,
    val openedAt: String,
    val closedAt: String?,
    val imported: Boolean,
)

data class JournalImportEntry(
    val title: String,
    val body: String,
    val updatedAt: String,
)

data class JournalImportVolume(
    val campaignName: String,
    val characterName: String,
    val number: Int,
    val openedAt: String,
    val closedAt: String?,
    val entries: List<JournalImportEntry>,
)

data class ReferenceRow(
    val id: Long,
    val name: String,
    val dataJson: String,
    val visible: Boolean,
)

/** A volume of a book that a player has read, and how: "solo" or "group". */
data class BookStudyRow(
    val playerId: Long,
    val itemId: Long,
    val volume: Int,
    val mode: String,
    val readAt: String,
)

data class TownRow(val id: Long, val name: String, val visited: Boolean)

data class ShopRow(
    val id: Long,
    val name: String,
    val keeper: String,
    val category: String,
    val hidden: Boolean,
)

data class ShopItemRow(
    val id: Long,
    val name: String,
    val description: String,
    val costText: String,
    val priceCc: Int?,
    val availability: String,
)

data class DiceRollRow(
    val id: Long,
    val playerId: Long?,
    val playerName: String,
    val characterName: String?,
    val diceSpec: String,
    val resultsJson: String,
    val total: Int,
    val createdAt: String,
)
