package com.tablecompanion.seed

import com.tablecompanion.csv.Csv
import com.tablecompanion.csv.Importers
import com.tablecompanion.db.Store

/**
 * The three CSVs that ship inside the APK, seeded once on first launch (master notes
 * 11.4). The seeded version is recorded in the campaign file, so a restart never
 * duplicates rows and a later curated import is not silently overwritten by an app update.
 * The GM replaces this data deliberately through Setup → Import, or by bumping [VERSION]
 * and using "Reload bundled data".
 */
object SampleData {

    const val VERSION = 2

    private const val SCRIPTORA = "scriptora.csv"
    private const val SHOPS = "shops.csv"
    private const val BESTIARY = "bestiary.csv"
    private const val BOOKS = "books.csv"

    data class Result(
        val seeded: Boolean,
        val scriptora: Int = 0,
        val shopItems: Int = 0,
        val bestiary: Int = 0,
        val books: Int = 0,
        val warnings: Int = 0,
    )

    fun seed(store: Store, read: (String) -> ByteArray?): Result {
        val recorded = store.meta("seed_version")?.toIntOrNull() ?: 0
        if (recorded >= VERSION) return Result(false)
        return import(store, read)
    }

    /** The GM's "Reload bundled data": the same import, version check deliberately skipped. */
    fun reload(store: Store, read: (String) -> ByteArray?): Result = import(store, read)

    private fun import(store: Store, read: (String) -> ByteArray?): Result {
        val scriptoraBytes = read(SCRIPTORA) ?: return Result(false)
        val shopsBytes = read(SHOPS) ?: return Result(false)
        val bestiaryBytes = read(BESTIARY) ?: return Result(false)
        val booksBytes = read(BOOKS)

        val scriptora = Importers.scriptora(Csv.parse(Csv.decode(scriptoraBytes).text))
        val shops = Importers.shops(Csv.parse(Csv.decode(shopsBytes).text))
        val bestiary = Importers.bestiary(Csv.parse(Csv.decode(bestiaryBytes).text))
        val books = booksBytes?.let { Importers.books(Csv.parse(Csv.decode(it).text)) }

        store.catalog.replaceScriptora(store.campaignId, scriptora.items)
        store.catalog.replaceTowns(store.campaignId, shops.items)
        store.catalog.replaceBestiary(store.campaignId, bestiary.items)
        books?.let { store.catalog.replaceBooks(store.campaignId, it.items) }
        store.setMeta("seed_version", VERSION.toString())

        return Result(
            seeded = true,
            scriptora = scriptora.items.size,
            shopItems = shops.items.sumOf { town -> town.shops.sumOf { shop -> shop.items.size } },
            bestiary = bestiary.items.size,
            books = books?.items?.size ?: 0,
            warnings = scriptora.warnings.size + shops.warnings.size + bestiary.warnings.size + (books?.warnings?.size ?: 0),
        )
    }
}
