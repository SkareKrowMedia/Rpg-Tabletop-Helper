package com.tablecompanion.api

import kotlinx.serialization.Serializable

@Serializable
data class MuteBody(val muted: Boolean)

@Serializable
data class PauseBody(val paused: Boolean)

@Serializable
data class ToggleBody(val value: Boolean)

@Serializable
data class UnlockBody(val itemIds: List<Long> = emptyList(), val playerIds: List<Long> = emptyList(), val all: Boolean = false)

@Serializable
data class RevokeUnlockBody(val itemId: Long, val playerId: Long)

@Serializable
data class VisibilityBody(val visible: Boolean)

@Serializable
data class HiddenBody(val hidden: Boolean)

@Serializable
data class AvailabilityBody(val text: String)

@Serializable
data class RaceBody(val name: String)

@Serializable
data class ConditionBody(val kind: String = "", val name: String = "")

@Serializable
data class ApplyConditionBody(val conditionId: Long, val active: Boolean)

@Serializable
data class LocationBody(val townId: Long)

@Serializable
data class NoteIdBody(val noteId: Long)

@Serializable
data class DiceSpecBody(val count: Int = 1, val sides: Int = 20, val modifier: Int = 0)

@Serializable
data class JourneyRequest(val title: String = "", val goal: String = "", val reward: String = "")

@Serializable
data class JourneyPartBody(val text: String = "")

/** Mark a book volume as read solo or with the group; a null mode clears the mark. */
@Serializable
data class BookStudyBody(val itemId: Long, val volume: Int, val mode: String? = null)
