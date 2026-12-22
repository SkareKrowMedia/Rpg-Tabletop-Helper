package com.tablecompanion.api

import com.tablecompanion.AppJson
import com.tablecompanion.auth.Tokens
import com.tablecompanion.books.StudyPlan
import com.tablecompanion.books.toDtos
import com.tablecompanion.csv.BestiaryRow
import com.tablecompanion.csv.BookItem
import com.tablecompanion.csv.Csv
import com.tablecompanion.csv.Importers
import com.tablecompanion.csv.ScriptoraItem
import com.tablecompanion.dice.Dice
import com.tablecompanion.model.ApiError
import com.tablecompanion.model.BestiaryEntryDto
import com.tablecompanion.model.BookDto
import com.tablecompanion.model.BookStudyDto
import com.tablecompanion.model.CharacterDto
import com.tablecompanion.model.ConditionDto
import com.tablecompanion.model.DeviceSummary
import com.tablecompanion.model.DiceRequest
import com.tablecompanion.model.DiceRollDto
import com.tablecompanion.model.GmState
import com.tablecompanion.model.HostInfo
import com.tablecompanion.model.ImportPreview
import com.tablecompanion.model.ImportResult
import com.tablecompanion.model.MessageDto
import com.tablecompanion.model.NoteDto
import com.tablecompanion.model.NoteRequest
import com.tablecompanion.model.OkResponse
import com.tablecompanion.model.PendingRequest
import com.tablecompanion.model.PlayerSummary
import com.tablecompanion.model.RaceDto
import com.tablecompanion.model.ScriptoraDto
import com.tablecompanion.model.SendMessageRequest
import com.tablecompanion.model.ShopDto
import com.tablecompanion.model.ShopItemDto
import com.tablecompanion.model.ThemeDto
import com.tablecompanion.model.TownDto
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.concurrent.thread

private val GM_AUDIENCES = setOf("gm_to_all", "gm_to_player")
private val GM_KINDS = setOf("Info", "Sensory", "Status effect", "Secret")
private val CONDITION_KINDS = setOf("blessing", "curse")
private const val MAX_CONDITIONS = 60
private const val MAX_JOURNEYS = 50
private const val MAX_JOURNEY_PARTS = 30
private val DEBUG_COLORS = Regex("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")
private val SAFE_FONTS = setOf(
    "Georgia, serif",
    "Arial, sans-serif",
    "Verdana, sans-serif",
    "\"Times New Roman\", serif",
    "\"Courier New\", monospace",
)
private val SAFE_SIZES = setOf("14px", "16px", "18px")

fun Route.gmRoutes(api: Api) {

    get("/api/gm/state") {
        if (!call.requireGm(api)) return@get
        call.respond(gmState(api))
    }

    // The tablet's quick settings panel does not show the app's tile (Fire OS keeps its own
    // set), so the GM console offers stopping the host right in its top bar.
    post("/api/gm/host/stop") {
        if (!call.requireGm(api)) return@post
        val stop = api.onStopHosting
            ?: return@post call.respond(
                HttpStatusCode.Conflict,
                ApiError("This host is stopped from its own window."),
            )
        call.respond(OkResponse(message = "Stopping the host."))
        // Let the reply reach the browser before the server goes away under it.
        thread(isDaemon = true) {
            Thread.sleep(500)
            stop()
        }
    }

    // Sessions are held per browser, so a tablet or phone left signed in can be cut off
    // at once: every other one ends, and this browser keeps working on a new session.
    post("/api/gm/sessions/revoke") {
        if (!call.requireGm(api)) return@post
        api.gm.revokeSessions()
        call.setAuthCookie(GM_COOKIE, api.gm.mintSession(), GM_COOKIE_SECONDS)
        call.respond(OkResponse(message = "Every other browser is signed out."))
    }

    // ---------- join / new character approvals ----------

    post("/api/gm/requests/{id}/approve") {
        if (!call.requireGm(api)) return@post
        val requestId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad request id"))
        val request = api.store.players.joinRequest(requestId)
            ?: return@post call.respond(HttpStatusCode.NotFound, ApiError("That request no longer exists"))
        if (request.status != "pending") {
            return@post call.respond(HttpStatusCode.Conflict, ApiError("That request was already handled"))
        }

        if (request.kind == "join") {
            val tokenHash = api.store.players.pollTokenHash(requestId)
                ?: return@post call.respond(HttpStatusCode.InternalServerError, ApiError("Missing device token"))

            // Supplied as a query parameter so a normal, body-less approve still works.
            val linkPlayerId = call.request.queryParameters["linkPlayerId"]?.toLongOrNull()
            if (linkPlayerId != null) {
                // A cleared browser or a new phone: relink the device to the existing player so
                // their private notes and history come back (master notes 9.5).
                val existing = api.store.players.player(linkPlayerId)
                if (existing == null || existing.revoked || existing.campaignId != api.store.campaignId) {
                    return@post call.respond(HttpStatusCode.BadRequest, ApiError("That player cannot be relinked."))
                }
                api.store.players.createDevice(linkPlayerId, tokenHash, "Reconnected device")
                if (api.store.players.activeCharacter(linkPlayerId) == null) {
                    api.store.players.createCharacter(
                        api.store.campaignId,
                        linkPlayerId,
                        request.characterName,
                        request.race,
                    )
                }
            } else {
                val playerId = api.store.players.createPlayer(api.store.campaignId, request.realName)
                api.store.players.createCharacter(
                    api.store.campaignId,
                    playerId,
                    request.characterName,
                    request.race,
                )
                api.store.players.createDevice(playerId, tokenHash, "First device")
            }
        } else {
            val playerId = request.playerId
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("This request has no player"))
            // A kicked player who re-joins is un-revoked so they can play again.
            api.store.players.unrevokePlayer(playerId)
            api.store.players.activeCharacter(playerId)?.let {
                api.store.players.retireCharacter(it.id, status = "retired")
            }
            api.store.players.createCharacter(
                api.store.campaignId,
                playerId,
                request.characterName,
                request.race,
            )
        }

        api.store.players.resolveJoinRequest(requestId, "approved")
        api.hub.emitGm("requests.changed", "requests")
        api.hub.emitAll("players.changed", "players", "me")
        call.respond(OkResponse())
    }

    post("/api/gm/requests/{id}/deny") {
        if (!call.requireGm(api)) return@post
        val requestId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad request id"))
        api.store.players.resolveJoinRequest(requestId, "denied")
        api.hub.emitGm("requests.changed", "requests")
        call.respond(OkResponse())
    }

    // ---------- players ----------

    post("/api/gm/players/{id}/kick") {
        if (!call.requireGm(api)) return@post
        val playerId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad player id"))
        api.store.players.revokePlayer(playerId)
        api.hub.emitGm("players.changed", "players")
        // Only the kicked player's own browser should be told it was revoked; sending it to
        // every player (emit) bounced all of them, and emitAll bounced the GM console too.
        api.hub.emitToPlayer(playerId, "access.revoked", "me")
        call.respond(OkResponse(message = "Player removed and devices revoked."))
    }

    post("/api/gm/players/{id}/mute") {
        if (!call.requireGm(api)) return@post
        val playerId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad player id"))
        val body = call.receive<MuteBody>()
        api.store.players.setPartyMuted(playerId, body.muted)
        api.hub.emitAll("party.changed", "mute", "me")
        call.respond(OkResponse())
    }

    post("/api/gm/devices/{id}/revoke") {
        if (!call.requireGm(api)) return@post
        val deviceId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad device id"))
        val playerId = api.store.players.device(deviceId)?.playerId
        api.store.players.revokeDevice(deviceId)
        // Only the affected player's browser should be told; never the GM console or other players.
        if (playerId != null) api.hub.emitToPlayer(playerId, "access.revoked", "me")
        call.respond(OkResponse(message = "Device revoked."))
    }

    post("/api/gm/characters/{id}/retire") {
        if (!call.requireGm(api)) return@post
        val characterId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad character id"))
        api.store.players.retireCharacter(characterId, status = "deceased")
        api.hub.emitAll("players.changed", "players", "me")
        call.respond(OkResponse())
    }

    // ---------- blessings and curses ----------

    get("/api/gm/conditions") {
        if (!call.requireGm(api)) return@get
        call.respond(
            api.store.conditions.conditions(api.store.campaignId)
                .map { ConditionDto(it.id, it.kind, it.name) },
        )
    }

    post("/api/gm/conditions") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<ConditionBody>()
        val kind = body.kind.trim().lowercase()
        val name = body.name.trim().take(60)
        if (kind !in CONDITION_KINDS) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Choose whether this is a blessing or a curse."))
            return@post
        }
        if (name.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Give the blessing or curse a name."))
            return@post
        }
        if (api.store.conditions.count(api.store.campaignId) >= MAX_CONDITIONS) {
            call.respond(HttpStatusCode.BadRequest, ApiError("The list is capped at $MAX_CONDITIONS entries."))
            return@post
        }
        val id = api.store.conditions.add(api.store.campaignId, kind, name)
            ?: return@post call.respond(HttpStatusCode.Conflict, ApiError("That one is already on the list."))
        api.hub.emitAll("conditions.changed", "conditions", "players")
        call.respond(OkResponse(message = id.toString()))
    }

    delete("/api/gm/conditions/{id}") {
        if (!call.requireGm(api)) return@delete
        val conditionId = call.parameters["id"]?.toLongOrNull()
            ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiError("Bad condition id"))
        api.store.conditions.remove(api.store.campaignId, conditionId)
        api.hub.emitAll("conditions.changed", "conditions", "players")
        call.respond(OkResponse())
    }

    post("/api/gm/players/{id}/conditions") {
        if (!call.requireGm(api)) return@post
        val playerId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad player id"))
        val player = api.store.players.player(playerId)
        if (player == null || player.campaignId != api.store.campaignId) {
            return@post call.respond(HttpStatusCode.NotFound, ApiError("That player is not at this table."))
        }
        val body = call.receive<ApplyConditionBody>()
        val known = api.store.conditions.conditions(api.store.campaignId).any { it.id == body.conditionId }
        if (!known) {
            return@post call.respond(HttpStatusCode.BadRequest, ApiError("That blessing or curse is not on the list."))
        }
        if (body.active) api.store.conditions.apply(playerId, body.conditionId)
        else api.store.conditions.clear(playerId, body.conditionId)
        api.hub.emitAll("conditions.changed", "conditions", "players")
        call.respond(OkResponse())
    }

    post("/api/gm/party-chat") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<PauseBody>()
        api.store.players.setPartyChatPaused(api.session().id, body.paused)
        api.hub.emitAll("party.changed", "party")
        call.respond(OkResponse())
    }

    post("/api/gm/join-code/regenerate") {
        if (!call.requireGm(api)) return@post
        val code = Tokens.joinCode()
        api.store.players.setJoinCode(api.session().id, code)
        api.hub.emitGm("host.changed", "host")
        call.respond(OkResponse(message = code))
    }

    // ---------- messages ----------

    get("/api/gm/messages") {
        if (!call.requireGm(api)) return@get
        val rows = api.store.messages.listAll(api.session().id)
        val recipients = api.store.messages.recipientMap(rows.map { it.id })
        call.respond(rows.map { row -> row.toDto(recipients[row.id].orEmpty(), emptySet(), null) })
    }

    post("/api/gm/messages") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<SendMessageRequest>()
        val text = body.body.trim().take(4000)
        if (text.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("A message cannot be empty."))
            return@post
        }
        if (body.audience !in GM_AUDIENCES) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Unknown audience."))
            return@post
        }
        val kind = body.kind?.takeIf { it in GM_KINDS }
        val recipients = if (body.audience == "gm_to_player") {
            val valid = api.store.players.players(api.store.campaignId).map { it.id }.toSet()
            body.recipientIds.filter { it in valid }.distinct()
        } else {
            emptyList()
        }
        if (body.audience == "gm_to_player" && recipients.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Pick at least one player."))
            return@post
        }

        api.store.messages.send(
            sessionId = api.session().id,
            senderPlayerId = null,
            senderCharacterId = null,
            audience = body.audience,
            kind = kind,
            body = text,
            recipientIds = recipients,
        )
        api.hub.emitAll("messages.changed", "messages")
        call.respond(OkResponse())
    }

    // ---------- session notes ----------

    get("/api/gm/notes") {
        if (!call.requireGm(api)) return@get
        call.respond(api.store.notes.all(api.session().id).map { it.toDto(api) })
    }

    post("/api/gm/notes") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<NoteRequest>()
        val id = api.store.notes.create(
            campaignId = api.store.campaignId,
            sessionId = api.session().id,
            title = body.title.trim().take(120).ifEmpty { "Untitled note" },
            body = body.body.take(20_000),
            visibility = body.visibility.takeIf { it in setOf("all", "selected", "gm") } ?: "all",
            pinned = body.pinned,
            recipientIds = body.recipientIds,
        )
        api.hub.emitAll("notes.changed", "notes")
        call.respond(OkResponse(message = id.toString()))
    }

    put("/api/gm/notes/{id}") {
        if (!call.requireGm(api)) return@put
        val noteId = call.parameters["id"]?.toLongOrNull()
            ?: return@put call.respond(HttpStatusCode.BadRequest, ApiError("Bad note id"))
        val body = call.receive<NoteRequest>()
        api.store.notes.update(
            noteId = noteId,
            title = body.title.trim().take(120).ifEmpty { "Untitled note" },
            body = body.body.take(20_000),
            visibility = body.visibility.takeIf { it in setOf("all", "selected", "gm") } ?: "all",
            pinned = body.pinned,
            recipientIds = body.recipientIds,
        )
        api.hub.emitAll("notes.changed", "notes")
        call.respond(OkResponse())
    }

    delete("/api/gm/notes/{id}") {
        if (!call.requireGm(api)) return@delete
        val noteId = call.parameters["id"]?.toLongOrNull()
            ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiError("Bad note id"))
        api.store.notes.delete(noteId)
        api.hub.emitAll("notes.changed", "notes")
        call.respond(OkResponse())
    }

    // ---------- journeys ----------

    get("/api/gm/journeys") {
        if (!call.requireGm(api)) return@get
        call.respond(journeysFor(api))
    }

    post("/api/gm/journeys") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<JourneyRequest>()
        val title = body.title.trim().take(120)
        val goal = body.goal.trim().take(1000)
        if (title.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Give the journey a title."))
            return@post
        }
        if (goal.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Give the journey a goal. The party needs to know where it leads."))
            return@post
        }
        if (api.store.journeys.journeys(api.store.campaignId).size >= MAX_JOURNEYS) {
            call.respond(HttpStatusCode.BadRequest, ApiError("The journey list is capped at $MAX_JOURNEYS entries."))
            return@post
        }
        val id = api.store.journeys.create(
            api.store.campaignId,
            title,
            goal,
            body.reward.trim().take(300),
        )
        api.hub.emitAll("journeys.changed", "journeys")
        call.respond(OkResponse(message = id.toString()))
    }

    put("/api/gm/journeys/{id}") {
        if (!call.requireGm(api)) return@put
        val journeyId = call.parameters["id"]?.toLongOrNull()
            ?: return@put call.respond(HttpStatusCode.BadRequest, ApiError("Bad journey id"))
        val journey = api.store.journeys.journey(journeyId)
        if (journey == null || journey.campaignId != api.store.campaignId) {
            return@put call.respond(HttpStatusCode.NotFound, ApiError("That journey is gone."))
        }
        val body = call.receive<JourneyRequest>()
        val title = body.title.trim().take(120)
        val goal = body.goal.trim().take(1000)
        if (title.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Give the journey a title."))
            return@put
        }
        if (goal.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Give the journey a goal. The party needs to know where it leads."))
            return@put
        }
        api.store.journeys.update(journeyId, title, goal, body.reward.trim().take(300))
        api.hub.emitAll("journeys.changed", "journeys")
        call.respond(OkResponse())
    }

    delete("/api/gm/journeys/{id}") {
        if (!call.requireGm(api)) return@delete
        val journeyId = call.parameters["id"]?.toLongOrNull()
            ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiError("Bad journey id"))
        val journey = api.store.journeys.journey(journeyId)
        if (journey == null || journey.campaignId != api.store.campaignId) {
            return@delete call.respond(HttpStatusCode.NotFound, ApiError("That journey is gone."))
        }
        api.store.journeys.delete(journeyId)
        api.hub.emitAll("journeys.changed", "journeys")
        call.respond(OkResponse())
    }

    post("/api/gm/journeys/{id}/parts") {
        if (!call.requireGm(api)) return@post
        val journeyId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad journey id"))
        val journey = api.store.journeys.journey(journeyId)
        if (journey == null || journey.campaignId != api.store.campaignId) {
            return@post call.respond(HttpStatusCode.NotFound, ApiError("That journey is gone."))
        }
        val body = call.receive<JourneyPartBody>()
        val text = body.text.trim().take(160)
        if (text.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Write what this part of the journey is."))
            return@post
        }
        if (api.store.journeys.countParts(journeyId) >= MAX_JOURNEY_PARTS) {
            call.respond(HttpStatusCode.BadRequest, ApiError("A journey is capped at $MAX_JOURNEY_PARTS parts."))
            return@post
        }
        val id = api.store.journeys.addPart(journeyId, text)
        api.hub.emitAll("journeys.changed", "journeys")
        call.respond(OkResponse(message = id.toString()))
    }

    post("/api/gm/journey-parts/{id}/done") {
        if (!call.requireGm(api)) return@post
        val partId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad part id"))
        val journey = api.store.journeys.journeyOfPart(partId)
        if (journey == null || journey.campaignId != api.store.campaignId) {
            return@post call.respond(HttpStatusCode.NotFound, ApiError("That part is gone."))
        }
        val body = call.receive<ToggleBody>()
        api.store.journeys.setPartDone(partId, body.value)
        api.hub.emitAll("journeys.changed", "journeys")
        call.respond(OkResponse())
    }

    delete("/api/gm/journey-parts/{id}") {
        if (!call.requireGm(api)) return@delete
        val partId = call.parameters["id"]?.toLongOrNull()
            ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiError("Bad part id"))
        val journey = api.store.journeys.journeyOfPart(partId)
        if (journey == null || journey.campaignId != api.store.campaignId) {
            return@delete call.respond(HttpStatusCode.NotFound, ApiError("That part is gone."))
        }
        api.store.journeys.deletePart(partId)
        api.hub.emitAll("journeys.changed", "journeys")
        call.respond(OkResponse())
    }

    // ---------- scriptora ----------

    get("/api/gm/scriptora") {
        if (!call.requireGm(api)) return@get
        call.respond(api.store.catalog.scriptoraAll(api.store.campaignId).map { row ->
            val item = AppJson.decodeFromString(ScriptoraItem.serializer(), row.dataJson)
            ScriptoraDto(
                id = row.id,
                reference = item.reference,
                text = item.text,
                cost = item.cost,
                limits = item.limits,
                effect = item.effect,
                unlocked = false,
                unlockedPlayerIds = api.store.catalog.unlockedPlayerIds(row.id),
            )
        })
    }

    post("/api/gm/scriptora/unlock") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<UnlockBody>()
        val players = if (body.all) {
            api.store.players.players(api.store.campaignId).filter { !it.revoked }.map { it.id }
        } else {
            body.playerIds
        }
        if (body.itemIds.isEmpty() || players.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Choose entries and players."))
            return@post
        }
        api.store.catalog.unlockScriptora(body.itemIds, players)
        api.hub.emitAll("reference.changed", "scriptora")
        call.respond(OkResponse())
    }

    post("/api/gm/scriptora/revoke") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<RevokeUnlockBody>()
        api.store.catalog.revokeScriptora(body.itemId, body.playerId)
        api.hub.emitAll("reference.changed", "scriptora")
        call.respond(OkResponse())
    }

    // ---------- books ----------

    get("/api/gm/books") {
        if (!call.requireGm(api)) return@get
        val players = api.store.players.players(api.store.campaignId).filter { !it.revoked }
        val allMarks = api.store.catalog.studyMarksForCampaign(api.store.campaignId)
        call.respond(api.store.catalog.booksAll(api.store.campaignId).map { row ->
            val item = AppJson.decodeFromString(BookItem.serializer(), row.dataJson)
            val plan = StudyPlan.of(item)
            val marksByPlayer = allMarks.filter { it.itemId == row.id }.groupBy { it.playerId }
            BookDto(
                id = row.id,
                title = item.title,
                author = item.author,
                skills = item.skills,
                volumes = item.volumes,
                studyYield = item.studyYield,
                setBonus = item.setBonus,
                unlocked = false,
                unlockedPlayerIds = api.store.catalog.unlockedPlayerIds(row.id),
                trackable = plan != null,
                studyVolumes = plan?.toDtos().orEmpty(),
                studyCap = plan?.cap ?: 0,
                studyByPlayer = if (plan == null) {
                    emptyList()
                } else {
                    players.map { player ->
                        val modes = marksByPlayer[player.id].orEmpty()
                            .filter { mark -> plan.volumes.any { it.index == mark.volume } }
                            .associate { it.volume to it.mode }
                        BookStudyDto(
                            playerId = player.id,
                            realName = player.realName,
                            read = modes.size,
                            awarded = plan.awardedBy(modes),
                        )
                    }
                },
            )
        })
    }

    post("/api/gm/books/unlock") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<UnlockBody>()
        val players = if (body.all) {
            api.store.players.players(api.store.campaignId).filter { !it.revoked }.map { it.id }
        } else {
            body.playerIds
        }
        if (body.itemIds.isEmpty() || players.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Choose entries and players."))
            return@post
        }
        api.store.catalog.unlockBooks(body.itemIds, players)
        api.hub.emitAll("reference.changed", "books")
        call.respond(OkResponse())
    }

    post("/api/gm/books/revoke") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<RevokeUnlockBody>()
        api.store.catalog.revokeBooks(body.itemId, body.playerId)
        api.hub.emitAll("reference.changed", "books")
        call.respond(OkResponse())
    }

    // ---------- bestiary ----------

    get("/api/gm/bestiary") {
        if (!call.requireGm(api)) return@get
        call.respond(api.store.catalog.bestiaryAll(api.store.campaignId).map { row ->
            val entry = AppJson.decodeFromString(BestiaryRow.serializer(), row.dataJson)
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
                incomplete = entry.incomplete,
                visible = row.visible,
            )
        })
    }

    post("/api/gm/bestiary/{id}/visible") {
        if (!call.requireGm(api)) return@post
        val itemId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad entry id"))
        val body = call.receive<VisibilityBody>()
        api.store.catalog.setBestiaryVisible(itemId, body.visible)
        api.hub.emitAll("reference.changed", "bestiary")
        call.respond(OkResponse())
    }

    // ---------- towns, shops, locations ----------

    get("/api/gm/towns") {
        if (!call.requireGm(api)) return@get
        call.respond(api.store.catalog.towns(api.store.campaignId).map { town ->
            TownDto(
                id = town.id,
                name = town.name,
                visited = town.visited,
                shops = api.store.catalog.shops(town.id).map { shop ->
                    ShopDto(
                        id = shop.id,
                        name = shop.name,
                        keeper = shop.keeper,
                        category = shop.category,
                        hidden = shop.hidden,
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

    post("/api/gm/towns/{id}/visited") {
        if (!call.requireGm(api)) return@post
        val townId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad town id"))
        val body = call.receive<ToggleBody>()
        api.store.catalog.setTownVisited(townId, body.value)
        api.hub.emitAll("shops.changed", "shops")
        call.respond(OkResponse())
    }

    post("/api/gm/shops/{id}/hidden") {
        if (!call.requireGm(api)) return@post
        val shopId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad shop id"))
        val body = call.receive<HiddenBody>()
        api.store.catalog.setShopHidden(shopId, body.hidden)
        api.hub.emitAll("shops.changed", "shops")
        call.respond(OkResponse())
    }

    post("/api/gm/items/{id}/availability") {
        if (!call.requireGm(api)) return@post
        val itemId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad item id"))
        val body = call.receive<AvailabilityBody>()
        api.store.catalog.setItemAvailability(itemId, body.text.take(200))
        api.hub.emitAll("shops.changed", "shops")
        call.respond(OkResponse())
    }

    post("/api/gm/characters/{id}/location") {
        if (!call.requireGm(api)) return@post
        val characterId = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Bad character id"))
        val body = call.receive<LocationBody>()
        api.store.players.setCharacterLocation(characterId, body.townId)
        api.hub.emitAll("shops.changed", "shops", "me")
        call.respond(OkResponse())
    }

    post("/api/gm/party/location") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<LocationBody>()
        api.store.players.players(api.store.campaignId).filter { !it.revoked }.forEach { player ->
            api.store.players.activeCharacter(player.id)?.let { character ->
                api.store.players.setCharacterLocation(character.id, body.townId)
            }
        }
        api.hub.emitAll("shops.changed", "shops", "me")
        call.respond(OkResponse())
    }

    // ---------- races ----------

    post("/api/gm/races") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<RaceBody>()
        val name = body.name.trim().take(40)
        if (name.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Race name cannot be empty."))
            return@post
        }
        if (api.store.players.races(api.store.campaignId).size >= 12) {
            call.respond(HttpStatusCode.BadRequest, ApiError("The race list is capped at 12."))
            return@post
        }
        api.store.players.addRace(api.store.campaignId, name)
        api.hub.emitAll("races.changed", "races")
        call.respond(OkResponse())
    }

    delete("/api/gm/races/{id}") {
        if (!call.requireGm(api)) return@delete
        val raceId = call.parameters["id"]?.toLongOrNull()
            ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiError("Bad race id"))
        api.store.players.removeRace(api.store.campaignId, raceId)
        api.hub.emitAll("races.changed", "races")
        call.respond(OkResponse())
    }

    // ---------- theme ----------

    post("/api/gm/theme") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<ThemeDto>()
        val theme = ThemeDto(
            bg = body.bg.takeIf { DEBUG_COLORS.matches(it) } ?: "#1b1b1b",
            text = body.text.takeIf { DEBUG_COLORS.matches(it) } ?: "#f2f2f2",
            accent = body.accent.takeIf { DEBUG_COLORS.matches(it) } ?: "#c9a227",
            font = body.font.takeIf { it in SAFE_FONTS } ?: "Georgia, serif",
            fontSize = body.fontSize.takeIf { it in SAFE_SIZES } ?: "16px",
        )
        api.store.players.setTheme(api.store.campaignId, AppJson.encodeToString(ThemeDto.serializer(), theme))
        api.hub.emitAll("theme.changed", "theme")
        call.respond(theme)
    }

    // ---------- dice ----------

    get("/api/gm/dice/rolls") {
        if (!call.requireGm(api)) return@get
        call.respond(api.recentRolls())
    }

    post("/api/gm/dice/roll") {
        if (!call.requireGm(api)) return@post
        val body = call.receive<DiceRequest>()
        val spec = Dice.parse("${body.count}d${body.sides}${if (body.modifier >= 0) "+" else ""}${body.modifier}")
        if (spec == null) {
            call.respond(HttpStatusCode.BadRequest, ApiError("Dice must be 1-20 of d4, d6, d8, d10, d20 or d100."))
            return@post
        }
        val (results, total) = Dice.roll(spec)
        api.store.dice.record(api.session().id, null, null, spec.label, results, total)
        // A GM roll is private: only GM consoles hear about it, and the player read route
        // leaves it out, so it never reaches a phone.
        api.hub.emitGm("dice.changed", "dice")
        call.respond(api.recentRolls())
    }

    // ---------- CSV imports ----------

    post("/api/gm/import/preview") {
        if (!call.requireGm(api)) return@post
        val kind = call.request.queryParameters["kind"].orEmpty()
        val bytes = call.receive<ByteArray>()
        val decoded = Csv.decode(bytes)
        val rows = Csv.parse(decoded.text)
        val preview = buildPreview(api, kind, decoded.encoding, rows)
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Unknown import kind: $kind"))
        call.respond(preview)
    }

    post("/api/gm/import/commit") {
        if (!call.requireGm(api)) return@post
        val kind = call.request.queryParameters["kind"].orEmpty()
        val bytes = call.receive<ByteArray>()
        val rows = Csv.parse(Csv.decode(bytes).text)
        val result = commitImport(api, kind, rows)
            ?: return@post call.respond(HttpStatusCode.BadRequest, ApiError("Unknown import kind: $kind"))
        api.hub.emitAll("reference.changed", "scriptora", "books", "bestiary", "shops")
        call.respond(result)
    }

    // ---------- backup ----------

    post("/api/gm/session/save") {
        if (!call.requireGm(api)) return@post
        call.respond(OkResponse(message = "Saved to ${backupBefore(api, "session")}"))
    }

    // ---------- starting over ----------

    // Archiving keeps the party for the next chapter: only the shared session output goes,
    // and a new join code is minted. A backup is written first, before anything is deleted.
    post("/api/gm/archive") {
        if (!call.requireGm(api)) return@post
        val backup = backupBefore(api, "before-archive")
        val archived = api.store.archiveSession()
        // The session changed, so devices drop their offline copy and re-join with the new code.
        api.hub.emit("table.reset")
        api.hub.emitGm("host.changed", "host")
        call.respond(
            OkResponse(
                message = "Archived: ${archived.messages} messages, ${archived.notes} notes, ${archived.rolls} rolls. " +
                    "Players, characters and their journals carry over. A new join code is ready. " +
                    "Backup: $backup",
            ),
        )
    }

    // Clearing the table and purging kicked players are deliberately two buttons. Clearing
    // ends the session and sends everyone back to the join screen; purging only removes the
    // players the GM already kicked. Both write a backup first, before anything is deleted.
    post("/api/gm/reset") {
        if (!call.requireGm(api)) return@post
        val backup = backupBefore(api, "before-clear")
        val cleared = api.store.clearTable()
        // The players went with the table, so their devices return to the join screen and
        // drop the copy they could still read offline. The GM console stays signed in.
        api.hub.emit("table.reset")
        api.hub.emitGm("host.changed", "host")
        call.respond(
            OkResponse(
                message = "Table cleared: ${cleared.players} players, ${cleared.messages} messages, " +
                    "${cleared.notes} notes, ${cleared.rolls} rolls. A new join code is ready. " +
                    "Backup: $backup",
            ),
        )
    }

    post("/api/gm/players/purge-revoked") {
        if (!call.requireGm(api)) return@post
        val names = api.store.revokedPlayerNames()
        if (names.isEmpty()) {
            return@post call.respond(HttpStatusCode.Conflict, ApiError("No kicked players to purge."))
        }
        val backup = backupBefore(api, "before-purge")
        api.store.purgeRevokedPlayers()
        api.hub.emitGm("players.changed", "players")
        val who = names.joinToString(", ")
        val what = if (names.size == 1) "kicked player" else "kicked players"
        call.respond(OkResponse(message = "Purged ${names.size} $what: $who. Backup: $backup"))
    }
}

/** Copies the campaign file next to its siblings, and says where it went. */
private fun backupBefore(api: Api, tag: String): String {
    val campaignName = api.store.players.campaign(api.store.campaignId).name
    val slug = campaignName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "campaign" }
    val stamp = Instant.now().toString().replace(":", "-").substringBefore('.')
    val target = api.config.dataDir.resolve("sessions").resolve("$slug-$stamp-$tag.db")
    Files.createDirectories(target.parent)
    api.store.backupTo(target)
    return target.toString()
}

// ---------- gm payloads ----------

fun gmState(api: Api): GmState {
    val connected = api.hub.connectedPlayerIds()
    val session = api.session()
    val applied = api.store.conditions.appliedByPlayer(api.store.campaignId)
    val players = api.store.players.players(api.store.campaignId).map { player ->
        val character = api.store.players.activeCharacter(player.id)
        PlayerSummary(
            id = player.id,
            realName = player.realName,
            character = api.characterDto(character),
            retiredCharacters = api.store.players.charactersForPlayer(player.id)
                .filter { it.status != "active" }
                .map { CharacterDto(it.id, it.name, it.race, it.status) },
            partyMuted = player.partyMuted,
            revoked = player.revoked,
            connected = player.id in connected,
            townId = character?.let { api.store.players.locationOf(it.id) },
            devices = api.store.players.devicesForPlayer(player.id).map { device ->
                DeviceSummary(
                    id = device.id,
                    label = device.label,
                    createdAt = device.createdAt,
                    lastSeenAt = device.lastSeenAt,
                    revoked = device.revoked,
                )
            },
            conditionIds = applied[player.id].orEmpty(),
        )
    }

    val pending = api.store.players.pendingRequests(api.store.campaignId).map { request ->
        PendingRequest(
            id = request.id,
            kind = request.kind,
            realName = request.realName,
            characterName = request.characterName,
            race = request.race,
            createdAt = request.createdAt,
            playerId = request.playerId,
        )
    }

    return GmState(
        host = HostInfo(
            url = api.url(),
            ip = api.ip,
            port = api.config.port,
            joinCode = session.joinCode,
            campaignName = api.store.players.campaign(api.store.campaignId).name,
            sessionName = session.name,
            sessionStartedAt = session.startedAt,
            qrUrl = "/api/qr.png",
            stoppable = api.onStopHosting != null,
            certificateFingerprint = api.certificateFingerprint,
        ),
        players = players,
        pending = pending,
        partyChatPaused = session.partyChatPaused,
        theme = api.theme(),
        races = api.store.players.races(api.store.campaignId).map { RaceDto(it.id, it.name) },
        conditions = api.store.conditions.conditions(api.store.campaignId)
            .map { ConditionDto(it.id, it.kind, it.name) },
    )
}

private fun com.tablecompanion.db.NoteRow.toDto(api: Api) = NoteDto(
    id = id,
    title = title,
    body = body,
    visibility = visibility,
    pinned = pinned,
    recipientIds = api.store.notes.recipients(id),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun buildPreview(api: Api, kind: String, encoding: String, rows: List<List<String>>): ImportPreview? {
    val columns = rows.firstOrNull().orEmpty().map { it.trim() }
    return when (kind) {
        "scriptora" -> {
            val parsed = Importers.scriptora(rows)
            ImportPreview(
                kind = kind,
                encoding = encoding,
                columns = parsed.columns,
                rows = parsed.items.take(10).map { listOf(it.reference, it.cost, it.limits, it.effect) },
                warnings = parsed.warnings,
                totalRows = parsed.items.size,
            )
        }
        "books" -> {
            val parsed = Importers.books(rows)
            ImportPreview(
                kind = kind,
                encoding = encoding,
                columns = parsed.columns,
                rows = parsed.items.take(10).map { listOf(it.title, it.author, it.skills, it.volumes) },
                warnings = parsed.warnings,
                totalRows = parsed.items.size,
            )
        }
        "shops" -> {
            val parsed = Importers.shops(rows)
            val flat = parsed.items.flatMap { town ->
                town.shops.flatMap { shop -> shop.items.map { listOf(town.name, shop.name, it.name, it.costText, it.availability) } }
            }
            ImportPreview(
                kind = kind,
                encoding = encoding,
                columns = parsed.columns,
                rows = flat.take(10),
                warnings = parsed.warnings,
                totalRows = flat.size,
            )
        }
        "bestiary" -> {
            val parsed = Importers.bestiary(rows)
            ImportPreview(
                kind = kind,
                encoding = encoding,
                columns = parsed.columns,
                rows = parsed.items.take(10).map {
                    listOf(
                        it.group, it.name, it.tier, it.level?.toString() ?: "",
                        it.hp?.toString() ?: "", it.ac?.toString() ?: "",
                        governingTrait(it.traits, it.group),
                    )
                },
                warnings = parsed.warnings,
                totalRows = parsed.items.size,
            )
        }
        else -> null
    }
}

private fun commitImport(api: Api, kind: String, rows: List<List<String>>): ImportResult? = when (kind) {
    "scriptora" -> {
        val parsed = Importers.scriptora(rows)
        api.store.catalog.replaceScriptora(api.store.campaignId, parsed.items)
        ImportResult(kind, parsed.items.size, parsed.skipped, parsed.warnings)
    }
    "books" -> {
        val parsed = Importers.books(rows)
        api.store.catalog.replaceBooks(api.store.campaignId, parsed.items)
        ImportResult(kind, parsed.items.size, parsed.skipped, parsed.warnings)
    }
    "shops" -> {
        val parsed = Importers.shops(rows)
        api.store.catalog.replaceTowns(api.store.campaignId, parsed.items)
        ImportResult(kind, parsed.items.sumOf { town -> town.shops.sumOf { it.items.size } }, parsed.skipped, parsed.warnings)
    }
    "bestiary" -> {
        val parsed = Importers.bestiary(rows)
        api.store.catalog.replaceBestiary(api.store.campaignId, parsed.items)
        ImportResult(kind, parsed.items.size, parsed.skipped, parsed.warnings)
    }
    else -> null
}

@Suppress("unused")
private fun pathOf(value: String): Path = Path.of(value)
