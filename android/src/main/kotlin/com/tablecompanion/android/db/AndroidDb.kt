package com.tablecompanion.android.db

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import com.tablecompanion.db.Db
import com.tablecompanion.db.Row
import com.tablecompanion.db.SqlSession
import java.io.File
import java.nio.file.Path

/**
 * The campaign database on Android. Same schema and same read/transaction contract as the
 * desktop's JdbcDb; only the driver underneath differs.
 */
class AndroidDb(private val file: File) : Db(file.toPath()) {

    private val database: SQLiteDatabase = SQLiteDatabase.openOrCreateDatabase(file, null)

    init {
        file.parentFile?.mkdirs()
        // Pragmas that answer with a row must be read, not executed, on Android.
        database.rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
        database.rawQuery("PRAGMA foreign_keys=ON", null).use { it.moveToFirst() }
        migrate(AndroidSession(database))
    }

    override fun <T> read(block: (SqlSession) -> T): T = block(AndroidSession(database))

    override fun <T> tx(block: (SqlSession) -> T): T {
        database.beginTransaction()
        try {
            val result = block(AndroidSession(database))
            database.setTransactionSuccessful()
            return result
        } finally {
            database.endTransaction()
        }
    }

    override fun backupTo(target: Path) {
        val targetFile = target.toFile()
        targetFile.parentFile?.mkdirs()
        if (targetFile.exists()) targetFile.delete()
        // Fold the write-ahead log back into the database file, then copy that one file.
        database.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { it.moveToFirst() }
        file.copyTo(targetFile, overwrite = true)
    }
}

private class AndroidSession(private val database: SQLiteDatabase) : SqlSession {

    override fun <T> query(sql: String, vararg args: Any?, map: (Row) -> T): List<T> {
        // rawQuery only binds text; SQLite applies the column's affinity when comparing.
        val bound = args.map { it?.toString() }.toTypedArray()
        return database.rawQuery(sql, bound).use { cursor ->
            val rows = mutableListOf<T>()
            while (cursor.moveToNext()) rows += map(CursorRow(cursor))
            rows
        }
    }

    override fun update(sql: String, vararg args: Any?): Int {
        // execSQL would report no row count, and the stores read it: a device token is
        // only rotated when this says the row it replaced was the one expected.
        val statement = database.compileStatement(sql)
        try {
            statement.bind(args)
            return statement.executeUpdateDelete()
        } finally {
            statement.close()
        }
    }

    override fun insert(sql: String, vararg args: Any?): Long {
        val statement = database.compileStatement(sql)
        try {
            statement.bind(args)
            return statement.executeInsert()
        } finally {
            statement.close()
        }
    }

    private fun SQLiteStatement.bind(args: Array<out Any?>) {
        args.forEachIndexed { index, value ->
            val position = index + 1
            when (value) {
                null -> bindNull(position)
                is String -> bindString(position, value)
                is Long -> bindLong(position, value)
                is Int -> bindLong(position, value.toLong())
                is Boolean -> bindLong(position, if (value) 1 else 0)
                is Double -> bindDouble(position, value)
                else -> bindString(position, value.toString())
            }
        }
    }
}

private class CursorRow(private val cursor: Cursor) : Row {

    private var lastIndex = -1

    private fun index(column: String): Int = cursor.getColumnIndexOrThrow(column).also { lastIndex = it }

    override fun getString(column: String): String = cursor.getString(index(column))

    override fun getStringOrNull(column: String): String? {
        val position = index(column)
        return if (cursor.isNull(position)) null else cursor.getString(position)
    }

    override fun getLong(column: String): Long = cursor.getLong(index(column))

    override fun getInt(column: String): Int = cursor.getInt(index(column))

    override fun getDouble(column: String): Double = cursor.getDouble(index(column))

    override fun wasNull(): Boolean = lastIndex >= 0 && cursor.isNull(lastIndex)
}
