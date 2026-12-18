package com.tablecompanion.db

import com.tablecompanion.AppJson
import com.tablecompanion.csv.BestiaryRow
import com.tablecompanion.csv.ImportedTown
import com.tablecompanion.csv.ScriptoraItem
import kotlinx.serialization.json.Json

class CatalogStore(private val db: Db) {

    private val json: Json = AppJson

    // ---------- scriptora ----------

    fun scriptoraAll(campaignId: Long): List<ReferenceRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM reference_items WHERE campaign_id = ? AND category = 'scriptora' ORDER BY sort_order, id",
            campaignId,
        ) { row ->
            ReferenceRow(row.getLong("id"), row.getString("name"), row.getString("data_json"), row.bool("visible_to_all"))
        }
    }

    fun scriptoraForPlayer(campaignId: Long, playerId: Long): List<ReferenceRow> = db.read { connection ->
        connection.query(
            """SELECT r.* FROM reference_items r
               JOIN scriptora_unlocks u ON u.reference_item_id = r.id
               WHERE r.campaign_id = ? AND r.category = 'scriptora' AND u.player_id = ?
               ORDER BY r.sort_order, r.id""",
            campaignId,
            playerId,
        ) { row ->
            ReferenceRow(row.getLong("id"), row.getString("name"), row.getString("data_json"), true)
        }
    }

    /** Re-imports scriptora, keeping ids (and therefore unlocks) where the reference is unchanged. */
    fun replaceScriptora(campaignId: Long, items: List<ScriptoraItem>) = db.tx { connection ->
        val existing: Map<String, Long> = connection.query(
            "SELECT id, name FROM reference_items WHERE campaign_id = ? AND category = 'scriptora'",
            campaignId,
        ) { it.getString("name") to it.getLong("id") }.toMap()

        val kept = mutableSetOf<Long>()
        items.forEachIndexed { index, item ->
            val payload = json.encodeToString(ScriptoraItem.serializer(), item)
            val existingId = existing[item.reference]
            if (existingId != null) {
                connection.update(
                    "UPDATE reference_items SET data_json = ?, sort_order = ? WHERE id = ?",
                    payload,
                    index,
                    existingId,
                )
                kept += existingId
            } else {
                kept += connection.insert(
                    """INSERT INTO reference_items(campaign_id, category, name, sort_order, data_json, visible_to_all)
                       VALUES(?, 'scriptora', ?, ?, ?, 0)""",
                    campaignId,
                    item.reference,
                    index,
                    payload,
                )
            }
        }
        existing.values.filterNot { it in kept }.forEach { staleId ->
            connection.update("DELETE FROM reference_items WHERE id = ?", staleId)
        }
        Unit
    }

    fun unlockScriptora(itemIds: List<Long>, playerIds: List<Long>) = db.tx { connection ->
        itemIds.distinct().forEach { itemId ->
            playerIds.distinct().forEach { playerId ->
                connection.update(
                    "INSERT OR IGNORE INTO scriptora_unlocks(player_id, reference_item_id, unlocked_at) VALUES(?,?,?)",
                    playerId,
                    itemId,
                    now(),
                )
            }
        }
        Unit
    }

    fun revokeScriptora(itemId: Long, playerId: Long) = db.read { connection ->
        connection.update(
            "DELETE FROM scriptora_unlocks WHERE reference_item_id = ? AND player_id = ?",
            itemId,
            playerId,
        )
    }

    fun unlockedPlayerIds(itemId: Long): List<Long> = db.read { connection ->
        connection.query("SELECT player_id FROM scriptora_unlocks WHERE reference_item_id = ?", itemId) {
            it.getLong("player_id")
        }
    }

    // ---------- books ----------

    fun booksAll(campaignId: Long): List<ReferenceRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM reference_items WHERE campaign_id = ? AND category = 'books' ORDER BY sort_order, id",
            campaignId,
        ) { row ->
            ReferenceRow(row.getLong("id"), row.getString("name"), row.getString("data_json"), row.bool("visible_to_all"))
        }
    }

    fun booksForPlayer(campaignId: Long, playerId: Long): List<ReferenceRow> = db.read { connection ->
        connection.query(
            """SELECT r.* FROM reference_items r
               JOIN scriptora_unlocks u ON u.reference_item_id = r.id
               WHERE r.campaign_id = ? AND r.category = 'books' AND u.player_id = ?
               ORDER BY r.sort_order, r.id""",
            campaignId,
            playerId,
        ) { row ->
            ReferenceRow(row.getLong("id"), row.getString("name"), row.getString("data_json"), true)
        }
    }

    /** Re-imports books, keeping ids (and therefore unlocks) where the title is unchanged. */
    fun replaceBooks(campaignId: Long, items: List<com.tablecompanion.csv.BookItem>) = db.tx { connection ->
        val existing: Map<String, Long> = connection.query(
            "SELECT id, name FROM reference_items WHERE campaign_id = ? AND category = 'books'",
            campaignId,
        ) { it.getString("name") to it.getLong("id") }.toMap()

        val kept = mutableSetOf<Long>()
        items.forEachIndexed { index, item ->
            val payload = json.encodeToString(com.tablecompanion.csv.BookItem.serializer(), item)
            val existingId = existing[item.title]
            if (existingId != null) {
                connection.update(
                    "UPDATE reference_items SET data_json = ?, sort_order = ? WHERE id = ?",
                    payload,
                    index,
                    existingId,
                )
                kept += existingId
            } else {
                kept += connection.insert(
                    """INSERT INTO reference_items(campaign_id, category, name, sort_order, data_json, visible_to_all)
                       VALUES(?, 'books', ?, ?, ?, 0)""",
                    campaignId,
                    item.title,
                    index,
                    payload,
                )
            }
        }
        existing.values.filterNot { it in kept }.forEach { staleId ->
            connection.update("DELETE FROM reference_items WHERE id = ?", staleId)
        }
        Unit
    }

    fun unlockBooks(itemIds: List<Long>, playerIds: List<Long>) = db.tx { connection ->
        itemIds.distinct().forEach { itemId ->
            playerIds.distinct().forEach { playerId ->
                connection.update(
                    "INSERT OR IGNORE INTO scriptora_unlocks(player_id, reference_item_id, unlocked_at) VALUES(?,?,?)",
                    playerId,
                    itemId,
                    now(),
                )
            }
        }
        Unit
    }

    fun revokeBooks(itemId: Long, playerId: Long) = db.read { connection ->
        connection.update(
            "DELETE FROM scriptora_unlocks WHERE reference_item_id = ? AND player_id = ?",
            itemId,
            playerId,
        )
    }

    // ---------- book study ----------

    /** The volumes of one book that [playerId] has read, oldest volume first. */
    fun studyMarksFor(playerId: Long, itemId: Long): List<BookStudyRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM book_study WHERE player_id = ? AND reference_item_id = ? ORDER BY volume",
            playerId,
            itemId,
        ) { row ->
            BookStudyRow(
                row.getLong("player_id"),
                row.getLong("reference_item_id"),
                row.getInt("volume"),
                row.getString("mode"),
                row.getString("read_at"),
            )
        }
    }

    /** Every study mark in the campaign, so the GM console can show each player's progress. */
    fun studyMarksForCampaign(campaignId: Long): List<BookStudyRow> = db.read { connection ->
        connection.query(
            """SELECT s.* FROM book_study s
               JOIN players p ON p.id = s.player_id
               WHERE p.campaign_id = ?
               ORDER BY s.reference_item_id, s.player_id, s.volume""",
            campaignId,
        ) { row ->
            BookStudyRow(
                row.getLong("player_id"),
                row.getLong("reference_item_id"),
                row.getInt("volume"),
                row.getString("mode"),
                row.getString("read_at"),
            )
        }
    }

    /**
     * Records that [playerId] read one volume of a book, or clears the mark when [mode] is
     * null. The primary key holds one row per volume, so reading a volume again replaces its
     * mode instead of adding another award.
     */
    fun setBookStudy(playerId: Long, itemId: Long, volume: Int, mode: String?) = db.tx { connection ->
        if (mode == null) {
            connection.update(
                "DELETE FROM book_study WHERE player_id = ? AND reference_item_id = ? AND volume = ?",
                playerId,
                itemId,
                volume,
            )
        } else {
            connection.update(
                """INSERT OR REPLACE INTO book_study(player_id, reference_item_id, volume, mode, read_at)
                   VALUES(?,?,?,?,?)""",
                playerId,
                itemId,
                volume,
                mode,
                now(),
            )
        }
        Unit
    }

    // ---------- bestiary ----------

    fun bestiaryAll(campaignId: Long): List<ReferenceRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM reference_items WHERE campaign_id = ? AND category = 'bestiary' ORDER BY sort_order, id",
            campaignId,
        ) { row ->
            ReferenceRow(row.getLong("id"), row.getString("name"), row.getString("data_json"), row.bool("visible_to_all"))
        }
    }

    fun bestiaryVisible(campaignId: Long): List<ReferenceRow> = db.read { connection ->
        connection.query(
            """SELECT * FROM reference_items
               WHERE campaign_id = ? AND category = 'bestiary' AND visible_to_all = 1
               ORDER BY sort_order, id""",
            campaignId,
        ) { row ->
            ReferenceRow(row.getLong("id"), row.getString("name"), row.getString("data_json"), true)
        }
    }

    fun replaceBestiary(campaignId: Long, rows: List<BestiaryRow>) = db.tx { connection ->
        val existing: Map<String, Long> = connection.query(
            "SELECT id, name FROM reference_items WHERE campaign_id = ? AND category = 'bestiary'",
            campaignId,
        ) { it.getString("name") to it.getLong("id") }.toMap()

        val kept = mutableSetOf<Long>()
        rows.forEachIndexed { index, entry ->
            val key = bestiaryKey(entry)
            val payload = json.encodeToString(BestiaryRow.serializer(), entry)
            val existingId = existing[key]
            if (existingId != null) {
                connection.update(
                    "UPDATE reference_items SET data_json = ?, sort_order = ? WHERE id = ?",
                    payload,
                    index,
                    existingId,
                )
                kept += existingId
            } else {
                kept += connection.insert(
                    """INSERT INTO reference_items(campaign_id, category, name, sort_order, data_json, visible_to_all)
                       VALUES(?, 'bestiary', ?, ?, ?, 0)""",
                    campaignId,
                    key,
                    index,
                    payload,
                )
            }
        }
        existing.values.filterNot { it in kept }.forEach { staleId ->
            connection.update("DELETE FROM reference_items WHERE id = ?", staleId)
        }
        Unit
    }

    fun setBestiaryVisible(itemId: Long, visible: Boolean) = db.read { connection ->
        connection.update("UPDATE reference_items SET visible_to_all = ? WHERE id = ?", if (visible) 1 else 0, itemId)
    }

    private fun bestiaryKey(entry: BestiaryRow) = "${entry.group}|${entry.name}|${entry.tier}"

    // ---------- towns and shops ----------

    fun towns(campaignId: Long): List<TownRow> = db.read { connection ->
        connection.query(
            "SELECT * FROM towns WHERE campaign_id = ? ORDER BY sort_order, id",
            campaignId,
        ) { row -> TownRow(row.getLong("id"), row.getString("name"), row.bool("visited")) }
    }

    fun visitedTowns(campaignId: Long): List<TownRow> = towns(campaignId).filter { it.visited }

    fun shops(townId: Long): List<ShopRow> = db.read { connection ->
        connection.query("SELECT * FROM shops WHERE town_id = ? ORDER BY sort_order, id", townId) { row ->
            ShopRow(
                row.getLong("id"),
                row.getString("name"),
                row.getString("keeper"),
                row.getString("category"),
                row.bool("hidden"),
            )
        }
    }

    fun items(shopId: Long): List<ShopItemRow> = db.read { connection ->
        connection.query("SELECT * FROM shop_items WHERE shop_id = ? ORDER BY sort_order, id", shopId) { row ->
            ShopItemRow(
                row.getLong("id"),
                row.getString("name"),
                row.getString("description"),
                row.getString("cost_text"),
                row.getInt("price_cc").takeIf { !row.wasNull() },
                row.getString("availability"),
            )
        }
    }

    fun setTownVisited(townId: Long, visited: Boolean) = db.read { connection ->
        connection.update("UPDATE towns SET visited = ? WHERE id = ?", if (visited) 1 else 0, townId)
    }

    fun setShopHidden(shopId: Long, hidden: Boolean) = db.read { connection ->
        connection.update("UPDATE shops SET hidden = ? WHERE id = ?", if (hidden) 1 else 0, shopId)
    }

    fun setItemAvailability(itemId: Long, availability: String) = db.read { connection ->
        connection.update("UPDATE shop_items SET availability = ? WHERE id = ?", availability, itemId)
    }

    /** Re-imports the shop table, keeping town visited flags, shop hidden flags and stock notes. */
    fun replaceTowns(campaignId: Long, towns: List<ImportedTown>) = db.tx { connection ->
        val existingTowns: Map<String, Long> = connection.query(
            "SELECT id, name FROM towns WHERE campaign_id = ?",
            campaignId,
        ) { it.getString("name") to it.getLong("id") }.toMap()

        val keptTowns = mutableSetOf<Long>()
        towns.forEachIndexed { townIndex, town ->
            val townId = existingTowns[town.name] ?: connection.insert(
                "INSERT INTO towns(campaign_id, name, visited, sort_order) VALUES(?,?,0,?)",
                campaignId,
                town.name,
                townIndex,
            )
            keptTowns += townId

            val existingShops: Map<String, Long> = connection.query(
                "SELECT id, name FROM shops WHERE town_id = ?",
                townId,
            ) { it.getString("name") to it.getLong("id") }.toMap()
            val keptShops = mutableSetOf<Long>()

            town.shops.forEachIndexed { shopIndex, shop ->
                val shopId = existingShops[shop.name] ?: connection.insert(
                    "INSERT INTO shops(town_id, name, keeper, category, hidden, sort_order) VALUES(?,?,?,?,0,?)",
                    townId,
                    shop.name,
                    shop.keeper,
                    shop.category,
                    shopIndex,
                )
                keptShops += shopId
                connection.update(
                    "UPDATE shops SET keeper = ?, category = ?, sort_order = ? WHERE id = ?",
                    shop.keeper,
                    shop.category,
                    shopIndex,
                    shopId,
                )

                val existingItems: Map<String, Long> = connection.query(
                    "SELECT id, name FROM shop_items WHERE shop_id = ?",
                    shopId,
                ) { it.getString("name") to it.getLong("id") }.toMap()
                val keptItems = mutableSetOf<Long>()

                shop.items.forEachIndexed { itemIndex, item ->
                    val existingId = existingItems[item.name]
                    if (existingId != null) {
                        connection.update(
                            """UPDATE shop_items SET description = ?, cost_text = ?, price_cc = ?, sort_order = ?
                               WHERE id = ?""",
                            item.description,
                            item.costText,
                            item.priceCc,
                            itemIndex,
                            existingId,
                        )
                        keptItems += existingId
                    } else {
                        keptItems += connection.insert(
                            """INSERT INTO shop_items(shop_id, name, description, cost_text, price_cc, availability, sort_order)
                               VALUES(?,?,?,?,?,?,?)""",
                            shopId,
                            item.name,
                            item.description,
                            item.costText,
                            item.priceCc,
                            item.availability,
                            itemIndex,
                        )
                    }
                }
                existingItems.values.filterNot { it in keptItems }.forEach { staleId ->
                    connection.update("DELETE FROM shop_items WHERE id = ?", staleId)
                }
            }
            existingShops.values.filterNot { it in keptShops }.forEach { staleId ->
                connection.update("DELETE FROM shops WHERE id = ?", staleId)
            }
        }
        existingTowns.values.filterNot { it in keptTowns }.forEach { staleId ->
            connection.update("DELETE FROM towns WHERE id = ?", staleId)
        }
        Unit
    }
}
