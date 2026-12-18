package com.tablecompanion.csv

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
data class ScriptoraItem(
    val reference: String,
    val text: String,
    val cost: String,
    val limits: String,
    val effect: String,
)

@Serializable
data class BookItem(
    val title: String,
    val author: String = "",
    val skills: String = "",
    val volumes: String = "",
    val studyYield: String = "",
    val setBonus: String = "",
)

@Serializable
data class ImportedShopItem(
    val name: String,
    val description: String,
    val costText: String,
    val priceCc: Int? = null,
    val availability: String,
)

@Serializable
data class ImportedShop(
    val name: String,
    val keeper: String,
    val category: String,
    val items: List<ImportedShopItem>,
)

@Serializable
data class ImportedTown(
    val name: String,
    val shops: List<ImportedShop>,
)

@Serializable
data class BestiaryRow(
    val group: String,
    val name: String,
    val tier: String,
    val exp: String = "",
    val level: Int? = null,
    val hp: Int? = null,
    val ac: Int? = null,
    val primaryAttack: String = "",
    val traits: Map<String, Int> = emptyMap(),
    val notes: String = "",
    val incomplete: Boolean = false,
)

data class Parsed<T>(
    val items: List<T>,
    val columns: List<String>,
    val warnings: List<String> = emptyList(),
    val skipped: Int = 0,
)

/**
 * Importers for the three reference CSVs described in section 11 of the master notes.
 * Each importer returns its rows plus warnings; nothing is written to the database here.
 */
object Importers {

    val TRAITS = listOf(
        "Indifference", "Grief", "Impatience", "Wrath", "Harshness", "Malice",
        "Distrust", "Pride", "Indulgence", "Worldliness", "Immorality", "Deceit",
    )

    private val PRICE = Regex("""(\d+(?:[.,]\d+)?)\s*(GC|SC|CC)\b""", RegexOption.IGNORE_CASE)
    private val SECTION_ROW = Regex("""^\d+\.\s*(.+)$""")

    fun scriptora(rows: List<List<String>>): Parsed<ScriptoraItem> {
        if (rows.size < 2) return Parsed(emptyList(), emptyList(), listOf("The file has no data rows."), 0)
        val header = rows.first()
        val reference = column(header, "reference")
        val text = column(header, "body of text", "body", "text")
        val cost = column(header, "cost")
        val limits = column(header, "limits")
        val effect = column(header, "effect")

        val missing = listOfNotNull(
            "reference".takeIf { reference < 0 },
            "body of text".takeIf { text < 0 },
            "cost".takeIf { cost < 0 },
            "limits".takeIf { limits < 0 },
            "effect".takeIf { effect < 0 },
        )
        if (missing.isNotEmpty()) {
            return Parsed(emptyList(), header, listOf("Missing expected columns: ${missing.joinToString()}"), rows.size - 1)
        }

        val warnings = mutableListOf<String>()
        var skipped = 0
        val seen = mutableSetOf<String>()
        val items = rows.drop(1).mapNotNull { row ->
            val ref = row.getOrNull(reference)?.trim().orEmpty()
            if (ref.isEmpty()) {
                skipped++
                return@mapNotNull null
            }
            if (!seen.add(ref.lowercase())) warnings += "Duplicate scripture reference: $ref (imported anyway)."
            ScriptoraItem(
                reference = ref,
                text = row.getOrNull(text)?.trim().orEmpty(),
                cost = row.getOrNull(cost)?.trim().orEmpty(),
                limits = row.getOrNull(limits)?.trim().orEmpty(),
                effect = row.getOrNull(effect)?.trim().orEmpty(),
            )
        }
        return Parsed(items, header.map { it.trim() }, warnings, skipped)
    }

    fun books(rows: List<List<String>>): Parsed<BookItem> {
        if (rows.size < 2) return Parsed(emptyList(), emptyList(), listOf("The file has no data rows."), 0)
        val header = rows.first()
        val titleCol = column(header, "title")
        val authorCol = column(header, "author")
        val skillsCol = column(header, "category/skills affected", "category", "skills")
        val volumesCol = column(header, "volume breakdown", "volumes")
        val yieldCol = column(header, "study yield & pacing", "study yield", "pacing")
        val bonusCol = column(header, "special set bonus & description", "set bonus", "description")

        if (titleCol < 0) {
            return Parsed(emptyList(), header, listOf("Missing expected column: Title"), rows.size - 1)
        }

        val warnings = mutableListOf<String>()
        var skipped = 0
        val seen = mutableSetOf<String>()
        val items = rows.drop(1).mapNotNull { row ->
            val title = row.getOrNull(titleCol)?.trim().orEmpty()
            if (title.isEmpty()) {
                skipped++
                return@mapNotNull null
            }
            if (!seen.add(title.lowercase())) warnings += "Duplicate book title: $title (imported anyway)."
            BookItem(
                title = title,
                author = row.getOrNull(authorCol)?.trim().orEmpty(),
                skills = row.getOrNull(skillsCol)?.trim().orEmpty(),
                volumes = row.getOrNull(volumesCol)?.trim().orEmpty(),
                studyYield = row.getOrNull(yieldCol)?.trim().orEmpty(),
                setBonus = row.getOrNull(bonusCol)?.trim().orEmpty(),
            )
        }
        items.forEach { item ->
            if (com.tablecompanion.books.StudyPlan.of(item) == null) {
                warnings += "Book '$item.title': volume breakdown or study yield could not be read; study tracking is off for it."
            }
        }
        return Parsed(items, header.map { it.trim() }, warnings, skipped)
    }

    fun shops(rows: List<List<String>>): Parsed<ImportedTown> {
        if (rows.size < 2) return Parsed(emptyList(), emptyList(), listOf("The file has no data rows."), 0)
        val header = rows.first()
        val settlement = column(header, "settlement")
        val shopName = column(header, "shop name")
        val keeper = column(header, "shopkeeper / faction", "shopkeeper", "faction")
        val category = column(header, "category")
        val itemName = column(header, "item name")
        val itemDescription = column(header, "item description / stats", "item description", "stats")
        val cost = column(header, "cost (gc/sc/cc)", "cost")
        val availability = column(header, "availability / restock", "availability", "restock")

        val missing = listOfNotNull(
            "Settlement".takeIf { settlement < 0 },
            "Shop Name".takeIf { shopName < 0 },
            "Item Name".takeIf { itemName < 0 },
        )
        if (missing.isNotEmpty()) {
            return Parsed(emptyList(), header, listOf("Missing expected columns: ${missing.joinToString()}"), rows.size - 1)
        }

        val warnings = mutableListOf<String>()
        var skipped = 0
        val towns = linkedMapOf<String, MutableList<ImportedShop>>()
        val shopsByName = mutableMapOf<Pair<String, String>, MutableList<ImportedShopItem>>()

        rows.drop(1).forEach { row ->
            val town = row.getOrNull(settlement)?.trim().orEmpty()
            val shop = row.getOrNull(shopName)?.trim().orEmpty()
            val item = row.getOrNull(itemName)?.trim().orEmpty()
            if (town.isEmpty() || shop.isEmpty() || item.isEmpty()) {
                skipped++
                return@forEach
            }

            val costText = row.getOrNull(cost)?.trim().orEmpty()
            val (priceCc, priceWarnings) = priceCc(costText)
            warnings += priceWarnings.map { "$item: $it" }

            val key = town to shop
            val items = shopsByName.getOrPut(key) {
                val shopRow = ImportedShop(
                    name = shop,
                    keeper = row.getOrNull(keeper)?.trim().orEmpty(),
                    category = row.getOrNull(category)?.trim().orEmpty(),
                    items = emptyList(),
                )
                towns.getOrPut(town) { mutableListOf() }.add(shopRowToHolder(shopRow))
                mutableListOf()
            }
            items += ImportedShopItem(
                name = item,
                description = row.getOrNull(itemDescription)?.trim().orEmpty(),
                costText = costText,
                priceCc = priceCc,
                availability = row.getOrNull(availability)?.trim().orEmpty(),
            )
        }

        // Re-attach the collected items to their shop placeholders.
        val townsOut = towns.map { (townName, shopHolders) ->
            ImportedTown(
                name = townName,
                shops = shopHolders.map { holder ->
                    ImportedShop(
                        name = holder.name,
                        keeper = holder.keeper,
                        category = holder.category,
                        items = shopsByName[townName to holder.name].orEmpty(),
                    )
                },
            )
        }

        return Parsed(townsOut, header.map { it.trim() }, warnings.distinct(), skipped)
    }

    /**
     * The bestiary CSV is a spreadsheet printout: title rows, section rows, blank
     * continuation names, mixed tier labels and many stubs. This flattens it to the
     * template in section 11.3 and reports what it had to guess.
     */
    fun bestiary(rows: List<List<String>>): Parsed<BestiaryRow> {
        if (rows.isEmpty()) return Parsed(emptyList(), emptyList(), listOf("The file is empty."), 0)

        val headerIndex = rows.indexOfFirst { row ->
            normalized(row.joinToString(" ")).contains("monstername") ||
                (row.any { normalized(it).contains("tier") } && row.any { normalized(it).contains("attack") })
        }
        if (headerIndex < 0) {
            return Parsed(emptyList(), emptyList(), listOf("Could not find the bestiary header row."), 0)
        }

        val header = rows[headerIndex]
        val nameCol = column(header, "trait / monster name", "monster name", "name")
        val tierCol = column(header, "tier")
        val expCol = column(header, "exp granted", "exp")
        val levelCol = column(header, "lvl", "level")
        val hpCol = column(header, "hp")
        val acCol = column(header, "ac")
        val attackCol = column(header, "primary attack / weapon", "primary attack", "attack")
        val traitColumns = TRAITS.map { it to column(header, it) }.filter { it.second >= 0 }

        val warnings = mutableListOf<String>()
        var skipped = 0
        var group = "Unsorted"
        var lastTierName = ""
        val items = mutableListOf<BestiaryRow>()

        rows.drop(headerIndex + 1).forEach { row ->
            val first = row.getOrNull(nameCol)?.trim().orEmpty()

            val section = SECTION_ROW.find(first)
            if (section != null && row.drop(1).all { it.isBlank() }) {
                group = section.groupValues[1].trim()
                return@forEach
            }
            if (normalized(first) == "darkenemies" && row.drop(1).all { it.isBlank() }) {
                group = "Dark enemies"
                return@forEach
            }

            val name = if (first.isEmpty()) lastTierName else first
            val tier = row.getOrNull(tierCol)?.trim().orEmpty()
            val level = intOrNull(row.getOrNull(levelCol))
            val hp = intOrNull(row.getOrNull(hpCol))
            val ac = intOrNull(row.getOrNull(acCol))
            val attack = row.getOrNull(attackCol)?.trim().orEmpty()
            val exp = row.getOrNull(expCol)?.trim().orEmpty()

            if (name.isBlank()) {
                skipped++
                return@forEach
            }
            lastTierName = name

            // Rows that only carry trait values are spacer rows in the printout.
            if (tier.isEmpty() && level == null && hp == null && attack.isEmpty() && exp.isEmpty()) {
                skipped++
                return@forEach
            }

            val traits = TRAITS.associateWith { trait ->
                val col = traitColumns.firstOrNull { it.first == trait }?.second ?: -1
                if (col >= 0) intOrNull(row.getOrNull(col)) ?: 8 else 8
            }

            val incomplete = level == null || hp == null
            items += BestiaryRow(
                group = group,
                name = name,
                tier = tier,
                exp = exp,
                level = level,
                hp = hp,
                ac = ac,
                primaryAttack = attack,
                traits = traits,
                incomplete = incomplete,
            )
        }

        if (items.any { it.tier.isEmpty() }) warnings += "Some rows have no tier label; they were imported as written."
        warnings += "${items.count { it.incomplete }} rows are stubs (missing level/HP)."
        return Parsed(items, header.map { it.trim() }, warnings, skipped)
    }

    fun priceCc(text: String): Pair<Int?, List<String>> {
        val matches = PRICE.findAll(text).toList()
        if (matches.isEmpty()) return null to emptyList()

        fun toCc(match: MatchResult): Int {
            val value = match.groupValues[1].replace(',', '.').toDouble()
            val unit = match.groupValues[2].uppercase()
            val multiplier = when (unit) {
                "GC" -> 100
                "SC" -> 10
                else -> 1
            }
            return (value * multiplier).roundToInt()
        }

        val cc = toCc(matches.first())
        val warnings = mutableListOf<String>()
        if (matches.size > 1) {
            val parenthetical = toCc(matches[1])
            if (parenthetical != cc) {
                warnings += "Price \"$text\" does not match its parenthetical value."
            }
        }
        return cc to warnings
    }

    // ---------- helpers ----------

    private fun shopRowToHolder(shop: ImportedShop) = shop

    private fun normalized(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() }

    private fun column(header: List<String>, vararg candidates: String): Int {
        val normalizedHeader = header.map { normalized(it) }
        candidates.forEach { candidate ->
            val index = normalizedHeader.indexOf(normalized(candidate))
            if (index >= 0) return index
        }
        candidates.forEach { candidate ->
            val index = normalizedHeader.indexOfFirst { it.contains(normalized(candidate)) }
            if (index >= 0) return index
        }
        return -1
    }

    private fun intOrNull(value: String?): Int? =
        value?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.toInt()
}
