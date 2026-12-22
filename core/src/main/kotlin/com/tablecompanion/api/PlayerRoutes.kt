package com.tablecompanion.api

import com.tablecompanion.AppJson
import com.tablecompanion.auth.Tokens
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import com.tablecompanion.books.StudyPlan
import com.tablecompanion.books.toDtos
import com.tablecompanion.csv.BestiaryRow
import com.tablecompanion.csv.BookItem
import com.tablecompanion.csv.ScriptoraItem
import com.tablecompanion.db.ReferenceRow
import com.tablecompanion.model.BookMarkDto
import com.tablecompanion.dice.Dice
import com.tablecompanion.dice.DiceSpec
import com.tablecompanion.model.ApiError
import com.tablecompanion.model.BestiaryEntryDto
import com.tablecompanion.model.BookDto
import com.tablecompanion.model.DiceRollDto
import com.tablecompanion.model.DiceRequest
import com.tablecompanion.model.JoinAccepted
import com.tablecompanion.model.JourneyDto
import com.tablecompanion.model.JourneyPartDto
import com.tablecompanion.model.MessageDto
import com.tablecompanion.model.NewCharacterBody
import com.tablecompanion.model.NoteDto
import com.tablecompanion.model.OkResponse
import com.tablecompanion.db.JournalImportEntry
import com.tablecompanion.db.JournalImportVolume
import com.tablecompanion.model.JOURNAL_FORMAT
import com.tablecompanion.model.JournalEntryExport
import com.tablecompanion.model.JournalExport
import com.tablecompanion.model.JournalVolumeDto
import com.tablecompanion.model.JournalVolumeExport
import com.tablecompanion.model.PlayerNoteDto
import com.tablecompanion.model.PlayerNoteRequest
import java.time.Instant
import com.tablecompanion.model.ScriptoraDto
import com.tablecompanion.model.SendMessageRequest
import com.tablecompanion.model.ShopDto
import com.tablecompanion.model.ShopItemDto
import com.tablecompanion.model.TownDto
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put

private val PLAYER_AUDIENCES = setOf("player_to_party", "player_to_players", "player_to_gm")

fun Route.playerRoutes(api: Api) {

    get("/api/me") {
        if (call.isGm(api)) {
            call.respond(api.gmMeDto())
            return@get
        }
        val intent = call.requireIntent(api.store) ?: return@get
        call.respond(api.meDto(intent))
    }

    // ---------- messages ----------

    get("/api/messages") {
        val intent = call.requireIntent(api.store) ?: return@get
        val rows = api.store.messages.listForPlayer(api.session().id, intent.player.id)
        val recipients = api.store.messages.recipientMap(rows.map { it.id })
        val reads = api.store.messages.readSet(intent.player.id)
        call.respond(rows.map { row -> row.toDto(recipients[row.id].orEmpty(), reads, intent.player.id) })
    }

    post("/api/messages") {
        val intent = call.requireIntent(api.store) ?: return@post
        val body = call.receive<SendMessageRequest>()
        val text = body.body.trim().take(4000)
        if (text.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("A message cannot be empty."))
            return@post
        }
        if (body.audience !in PLAYER_AUDIENCES) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Unknown audience."))
            return@post
        }

        val session = api.session()
        if (body.audience == "player_to_party") {
            if (session.partyChatPaused) {
                call.respond(HttpStatusCode.Forbidden, ApiError("The GM has paused the party chat."))
                return@post
            }
            if (intent.player.partyMuted) {
                call.respond(HttpStatusCode.Forbidden, ApiError("The GM muted you in the party chat. You can still send private messages."))
                return@post
            }
        }

        val recipientIds = if (body.audience == "player_to_players") {
            val valid = api.store.players.players(api.store.campaignId).map { it.id }.toSet()
            body.recipientIds.filter { it in valid && it != intent.player.id }.distinct()
        } else {
            emptyList()
        }
        if (body.audience == "player_to_players" && recipientIds.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Pick at least one player to message."))
            return@post
        }

        api.store.messages.send(
            sessionId = session.id,
            senderPlayerId = intent.player.id,
            senderCharacterId = intent.character?.id,
            audience = body.audience,
            kind = null,
            body = text,
            recipientIds = recipientIds,
        )
        // Private notes between two players are none of the host's business.
        if (body.audience == "player_to_party" || body.audience == "player_to_gm") {
            api.alerts.chatMessage(intent.player.realName, text, body.audience == "player_to_gm")
        }
        api.hub.emitAll("messages.changed", "messages")
        call.respond(OkResponse())
    }

    post("/api/messages/{id}/read") {
        val intent = call.requireIntent(api.store) ?: return@post
        val messageId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad message id"))
        api.store.messages.markRead(messageId, intent.player.id)
        call.respond(OkResponse())
    }

    // ---------- GM notes (read-only for players) ----------

    get("/api/notes") {
        val intent = call.requireIntent(api.store) ?: return@get
        val rows = api.store.notes.forPlayer(api.session().id, intent.player.id)
        call.respond(rows.map { row ->
            NoteDto(
                id = row.id,
                title = row.title,
                body = row.body,
                visibility = row.visibility,
                pinned = row.pinned,
                recipientIds = api.store.notes.recipients(row.id),
                createdAt = row.createdAt,
                updatedAt = row.updatedAt,
            )
        })
    }

    // ---------- journeys ----------

    // The GM posts a journey for the table; every player at the table reads the same list.
    get("/api/journeys") {
        val intent = call.requireIntent(api.store) ?: return@get
        call.respond(journeysFor(api))
    }

    // ---------- private player journal ----------
    //
    // The journal is a shelf of volumes, one per campaign, kept apart from the GM's shared notes.
    // Volumes belong to the player's name, not to a single campaign, so an earlier campaign's
    // entries stay readable (and editable) after the table moves on to a new campaign.

    get("/api/me/journal") {
        val intent = call.requireIntent(api.store) ?: return@get
        call.respond(api.journalFor(intent))
    }

    post("/api/me/notes") {
        val intent = call.requireIntent(api.store) ?: return@post
        val body = call.receive<PlayerNoteRequest>()
        val current = api.currentVolume(intent)
        val id = api.store.notes.createPlayerNote(
            playerId = intent.player.id,
            characterId = intent.character?.id,
            volumeId = current.id,
            title = body.title.trim().take(120).ifEmpty { "Untitled note" },
            body = body.body.take(20_000),
        )
        val created = api.store.notes.journalEntries(intent.player.id).first { it.id == id }
        call.respond(created.toDto())
    }

    put("/api/me/notes/{id}") {
        val intent = call.requireIntent(api.store) ?: return@put
        val noteId = call.parameters["id"]?.toLongOrNull()
            ?: return@put call.respond(HttpStatusCode.BadRequest, ApiError("Bad note id"))
        val body = call.receive<PlayerNoteRequest>()
        val updated = api.store.notes.updatePlayerNote(
            noteId = noteId,
            playerId = intent.player.id,
            title = body.title.trim().take(120).ifEmpty { "Untitled note" },
            body = body.body.take(20_000),
            revision = body.revision,
        )
        if (updated == null) {
            call.respond(HttpStatusCode.Conflict, ApiError("This entry changed on another device. Reopen it to see the latest version."))
            return@put
        }
        call.respond(updated.toDto())
    }

    delete("/api/me/notes/{id}") {
        val intent = call.requireIntent(api.store) ?: return@delete
        val noteId = call.parameters["id"]?.toLongOrNull()
            ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiError("Bad note id"))
        api.store.notes.deletePlayerNote(noteId, intent.player.id)
        call.respond(OkResponse())
    }

    /** The readable copy of the whole shelf, one heading per volume. */
    get("/api/me/notes/export") {
        val intent = call.requireIntent(api.store) ?: return@get
        val text = buildString {
            appendLine("# Journal — ${intent.character?.name ?: intent.player.realName}")
            appendLine()
            api.journalFor(intent).forEach { volume ->
                val suffix = if (volume.closedAt == null) " (current)" else ""
                appendLine("## Volume ${volume.number} — ${volume.campaignName}$suffix")
                if (volume.characterName.isNotBlank()) appendLine("*${volume.characterName}*")
                appendLine()
                if (volume.entries.isEmpty()) appendLine("_No entries yet._")
                volume.entries.forEach { entry ->
                    appendLine("### ${entry.title}")
                    appendLine()
                    appendLine(entry.body)
                    appendLine()
                }
            }
        }
        call.response.header(
            "Content-Disposition",
            "attachment; filename=\"table-companion-journal.md\"",
        )
        call.respondText(text, ContentType.parse("text/markdown; charset=utf-8"))
    }

    /** The portable file: what a player keeps so the journal survives a new host. */
    get("/api/me/journal/backup") {
        val intent = call.requireIntent(api.store) ?: return@get
        val payload = JournalExport(
            format = JOURNAL_FORMAT,
            owner = intent.player.realName,
            exportedAt = Instant.now().toString(),
            volumes = api.journalFor(intent).map { volume ->
                JournalVolumeExport(
                    campaignName = volume.campaignName,
                    characterName = volume.characterName,
                    number = volume.number,
                    openedAt = volume.openedAt,
                    closedAt = volume.closedAt,
                    entries = volume.entries.map { entry ->
                        JournalEntryExport(title = entry.title, body = entry.body, updatedAt = entry.updatedAt)
                    },
                )
            },
        )
        call.response.header(
            "Content-Disposition",
            "attachment; filename=\"table-companion-journal.json\"",
        )
        call.respondText(
            AppJson.encodeToString(JournalExport.serializer(), payload),
            ContentType.parse("application/json; charset=utf-8"),
        )
    }

    post("/api/me/journal/import") {
        val intent = call.requireIntent(api.store) ?: return@post
        val payload = runCatching { call.receive<JournalExport>() }.getOrNull()
        if (payload == null || payload.format != JOURNAL_FORMAT || payload.version > 1) {
            call.respond(HttpStatusCode.BadRequest, ApiError("That is not a Table Companion journal backup."))
            return@post
        }
        val volumes = payload.volumes.take(200).map { volume ->
            JournalImportVolume(
                campaignName = volume.campaignName.trim().take(120).ifEmpty { "Imported campaign" },
                characterName = volume.characterName.trim().take(120),
                number = volume.number.coerceIn(1, 999),
                openedAt = volume.openedAt.take(40),
                closedAt = volume.closedAt?.take(40),
                entries = volume.entries.take(1000).map { entry ->
                    JournalImportEntry(
                        title = entry.title.trim().take(120).ifEmpty { "Untitled note" },
                        body = entry.body.take(20_000),
                        updatedAt = entry.updatedAt.take(40),
                    )
                },
            )
        }
        val added = api.store.notes.importVolumes(intent.player.id, volumes)
        call.respond(OkResponse(message = "Added $added volume${if (added == 1) "" else "s"} to your shelf."))
    }

    // ---------- reference data ----------

    get("/api/scriptora") {
        val intent = call.requireIntent(api.store) ?: return@get
        val rows = api.store.catalog.scriptoraForPlayer(api.store.campaignId, intent.player.id)
        call.respond(rows.map { row ->
            val item = AppJson.decodeFromString(ScriptoraItem.serializer(), row.dataJson)
            ScriptoraDto(
                id = row.id,
                reference = item.reference,
                text = item.text,
                cost = item.cost,
                limits = item.limits,
                effect = item.effect,
                unlocked = true,
            )
        })
    }

    get("/api/books") {
        val intent = call.requireIntent(api.store) ?: return@get
        val rows = api.store.catalog.booksForPlayer(api.store.campaignId, intent.player.id)
        call.respond(rows.map { row -> playerBookDto(api, intent.player.id, row) })
    }

    // Marks one volume read for this player, solo or with the group, or clears the mark when
    // the mode is null. A group read is declared to the party chat the first time it is set.
    post("/api/books/study") {
        val intent = call.requireIntent(api.store) ?: return@post
        val body = call.receive<BookStudyBody>()
        val mode = body.mode?.trim()?.takeIf { it.isNotEmpty() }
        if (mode != null && mode !in StudyPlan.MODES) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Unknown study mode."))
            return@post
        }
        val row = api.store.catalog.booksForPlayer(api.store.campaignId, intent.player.id)
            .firstOrNull { it.id == body.itemId }
        if (row == null) {
            call.respond(HttpStatusCode.BadRequest, ApiError("That book is not unlocked for you."))
            return@post
        }
        val item = AppJson.decodeFromString(BookItem.serializer(), row.dataJson)
        val plan = StudyPlan.of(item)
        if (plan == null) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Study tracking is off for this book."))
            return@post
        }
        val volume = plan.volumes.firstOrNull { it.index == body.volume }
        if (volume == null) {
            call.respond(HttpStatusCode.BadRequest, ApiError("That volume is not in this book."))
            return@post
        }
        val before = api.store.catalog.studyMarksFor(intent.player.id, row.id)
            .firstOrNull { it.volume == body.volume }?.mode
        // A group read must be declared to the table, so it follows the party chat rules: no
        // declaration gets past a paused chat or a mute, and the record is left untouched.
        val declaring = mode == StudyPlan.MODE_GROUP && before != StudyPlan.MODE_GROUP
        if (declaring) {
            if (api.session().partyChatPaused) {
                call.respond(
                    HttpStatusCode.Forbidden,
                    ApiError("The GM has paused the party chat, so a group read cannot be declared right now."),
                )
                return@post
            }
            if (intent.player.partyMuted) {
                call.respond(
                    HttpStatusCode.Forbidden,
                    ApiError("The GM muted you in the party chat, so a group read cannot be declared right now. Solo study still works."),
                )
                return@post
            }
        }
        api.store.catalog.setBookStudy(intent.player.id, row.id, body.volume, mode)

        if (declaring) {
            val name = intent.character?.name?.takeIf { it.isNotBlank() } ?: intent.player.realName
            val points = volume.groupPoints
            val text = "$name studies \"${item.title}\", Volume ${volume.index} of ${plan.volumes.size} " +
                "(${volume.label}) with the group. Group rate: +$points skill point${if (points == 1) "" else "s"}."
            api.store.messages.send(
                sessionId = api.session().id,
                senderPlayerId = intent.player.id,
                senderCharacterId = intent.character?.id,
                audience = "player_to_party",
                kind = null,
                body = text,
                recipientIds = emptyList(),
            )
            api.alerts.chatMessage(intent.player.realName, text, false)
            api.hub.emitAll("messages.changed", "messages")
        }
        api.hub.emitAll("reference.changed", "books")
        call.respond(OkResponse())
    }

    get("/api/bestiary") {
        val intent = call.requireIntent(api.store) ?: return@get
        val rows = api.store.catalog.bestiaryVisible(api.store.campaignId)
        call.respond(rows.map { row ->
            val entry = AppJson.decodeFromString(BestiaryRow.serializer(), row.dataJson)
            if (entry.incomplete) return@map BestiaryEntryDto(
                id = row.id,
                group = entry.group,
                name = entry.name,
                tier = entry.tier,
                exp = entry.exp,
                traits = entry.traits,
                governingTrait = governingTrait(entry.traits, entry.group),
                incomplete = true,
                visible = false,
            )
            BestiaryEntryDto(
                id = row.id,
                group = entry.group,
                name = entry.name,
                tier = entry.tier,
                exp = entry.exp,
                level = entry.level,
                hp = entry.hp,
                ac = entry.ac,
                primaryAttack = entry.primaryAttack,
                traits = entry.traits,
                governingTrait = governingTrait(entry.traits, entry.group),
                incomplete = false,
                visible = true,
            )
        }.filter { !it.incomplete })
    }

    get("/api/shops") {
        val intent = call.requireIntent(api.store) ?: return@get
        val currentTown = intent.character?.let { api.store.players.locationOf(it.id) }
        val towns = api.store.catalog.visitedTowns(api.store.campaignId)
        call.respond(towns.map { town ->
            TownDto(
                id = town.id,
                name = town.name,
                visited = true,
                current = town.id == currentTown,
                shops = api.store.catalog.shops(town.id).filter { !it.hidden }.map { shop ->
                    ShopDto(
                        id = shop.id,
                        name = shop.name,
                        keeper = shop.keeper,
                        category = shop.category,
                        hidden = false,
                        items = api.store.catalog.items(shop.id).map { item ->
                            ShopItemDto(
                                id = item.id,
                                name = item.name,
                                description = item.description,
                                costText = item.costText,
                                priceCc = item.priceCc,
                                availability = item.availability,
                            )
                        },
                    )
                },
            )
        })
    }

    // ---------- dice ----------

    get("/api/dice/rolls") {
        call.requireIntent(api.store) ?: return@get
        // GM rolls stay on the GM console; players only ever see their own table's rolls.
        call.respond(api.recentRolls(includeGm = false))
    }

    post("/api/dice/roll") {
        val intent = call.requireIntent(api.store) ?: return@post
        val body = call.receive<DiceRequest>()
        val spec = Dice.parse("${body.count}d${body.sides}${if (body.modifier >= 0) "+" else ""}${body.modifier}")
        if (spec == null) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Dice must be 1-20 of d4, d6, d8, d10, d20 or d100."))
            return@post
        }
        val (results, total) = Dice.roll(spec)
        api.store.dice.record(api.session().id, intent.player.id, intent.character?.id, spec.label, results, total)
        api.hub.emitAll("dice.changed", "dice")
        call.respond(api.recentRolls(includeGm = false))
    }

    // ---------- new character ----------

    post("/api/me/new-character") {
        val intent = call.requireIntent(api.store) ?: return@post
        val body = call.receive<NewCharacterBody>()
        val name = body.characterName.trim().take(60)
        if (name.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Give the new character a name."))
            return@post
        }
        val races = api.store.players.races(api.store.campaignId)
        val race = races.firstOrNull { it.name.equals(body.race.trim(), ignoreCase = true) }?.name
            ?: races.firstOrNull()?.name ?: "Human"

        val pollToken = Tokens.newToken()
        val requestId = api.store.players.createJoinRequest(
            campaignId = api.store.campaignId,
            kind = "new_character",
            playerId = intent.player.id,
            realName = intent.player.realName,
            characterName = name,
            race = race,
            pollTokenHash = Tokens.sha256(pollToken),
        )
        api.alerts.joinRequest(intent.player.realName, name, race, "new_character")
        api.hub.emitGm("requests.changed", "requests")
        call.respond(JoinAccepted(requestId, pollToken))
    }
}

// ---------- shared mapping helpers ----------

/** Every journey in this campaign with its parts, for the GM console and for players. */
fun journeysFor(api: Api): List<JourneyDto> {
    val parts = api.store.journeys.partsForCampaign(api.store.campaignId).groupBy { it.journeyId }
    return api.store.journeys.journeys(api.store.campaignId).map { journey ->
        JourneyDto(
            id = journey.id,
            title = journey.title,
            goal = journey.goal,
            reward = journey.reward,
            parts = parts[journey.id].orEmpty().map { JourneyPartDto(it.id, it.text, it.done) },
            createdAt = journey.createdAt,
            updatedAt = journey.updatedAt,
        )
    }
}

fun Api.recentRolls(includeGm: Boolean = true): List<DiceRollDto> =
    store.dice.recent(session().id, includeGm = includeGm).map { row ->
        DiceRollDto(
            id = row.id,
            playerId = row.playerId,
            playerName = row.playerName,
            characterName = row.characterName,
            diceSpec = row.diceSpec,
            results = runCatching {
                AppJson.decodeFromString(ListSerializer(Int.serializer()), row.resultsJson)
            }.getOrElse { emptyList() },
            total = row.total,
            createdAt = row.createdAt,
        )
    }

fun com.tablecompanion.db.MessageRow.toDto(recipients: List<Long>, reads: Set<Long>, meId: Long?) = MessageDto(
    id = id,
    senderPlayerId = senderPlayerId,
    senderName = senderName ?: "Game Master",
    senderCharacter = senderCharacter,
    fromGm = senderPlayerId == null,
    audience = audience,
    kind = kind,
    body = body,
    createdAt = createdAt,
    recipientIds = recipients,
    mine = senderPlayerId != null && senderPlayerId == meId,
    read = id in reads,
)

private fun Api.currentVolume(intent: Intent): com.tablecompanion.db.JournalVolumeRow =
    store.notes.ensureCurrentVolume(
        playerId = intent.player.id,
        campaignId = store.campaignId,
        campaignName = store.players.campaign(store.campaignId).name,
        characterName = intent.character?.name.orEmpty(),
    )

private fun Api.journalFor(intent: Intent): List<JournalVolumeDto> {
    currentVolume(intent)
    val entries = store.notes.journalEntries(intent.player.id).groupBy { it.volumeId }
    return store.notes.volumes(intent.player.id).map { volume ->
        JournalVolumeDto(
            id = volume.id,
            number = volume.number,
            campaignName = volume.campaignName,
            characterName = volume.characterName,
            openedAt = volume.openedAt,
            closedAt = volume.closedAt,
            imported = volume.imported,
            entries = entries[volume.id].orEmpty().map { it.toDto() },
        )
    }
}

fun com.tablecompanion.db.PlayerNoteRow.toDto() = PlayerNoteDto(
    id = id,
    title = title,
    body = body,
    revision = revision,
    updatedAt = updatedAt,
)

/** A player's view of a book: its text plus the volumes they have read and the points earned. */
private fun playerBookDto(api: Api, playerId: Long, row: ReferenceRow): BookDto {
    val item = AppJson.decodeFromString(BookItem.serializer(), row.dataJson)
    val plan = StudyPlan.of(item)
    // Marks for a volume the current text no longer has are left out, so they cannot award points.
    val marks = if (plan == null) {
        emptyList()
    } else {
        api.store.catalog.studyMarksFor(playerId, row.id).filter { mark -> plan.volumes.any { it.index == mark.volume } }
    }
    return BookDto(
        id = row.id,
        title = item.title,
        author = item.author,
        skills = item.skills,
        volumes = item.volumes,
        studyYield = item.studyYield,
        setBonus = item.setBonus,
        unlocked = true,
        trackable = plan != null,
        studyVolumes = plan?.toDtos().orEmpty(),
        studyCap = plan?.cap ?: 0,
        studyAwarded = plan?.awardedBy(marks.associate { it.volume to it.mode }) ?: 0,
        studyMarks = marks.map { BookMarkDto(it.volume, it.mode, it.readAt) },
    )
}

fun governingTrait(traits: Map<String, Int>, group: String): String {
    if (traits.isEmpty()) return group
    val max = traits.values.maxOrNull() ?: return group
    val winners = traits.filterValues { it == max }.keys
    if (traits.values.distinct().size == 1) return if (group.isNotBlank()) group else "Balanced"
    if (winners.size == 1) return winners.first()
    return winners.joinToString(" / ")
}

@Suppress("unused")
private val unusedSpec = DiceSpec::class
