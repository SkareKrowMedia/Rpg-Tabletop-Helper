package com.tablecompanion.db

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Statement
import java.sql.Types

/**
 * One row of a result set, independent of the driver underneath. As with JDBC, a
 * text column is typed non-null and possibly-null columns are checked with [wasNull].
 */
interface Row {
    fun getString(column: String): String

    /** Text from a column that may be NULL, such as a name coming from a LEFT JOIN. */
    fun getStringOrNull(column: String): String?
    fun getLong(column: String): Long
    fun getInt(column: String): Int
    fun getDouble(column: String): Double
    fun wasNull(): Boolean
}

fun Row.bool(column: String): Boolean = getInt(column) != 0

/** A connection-scoped SQL session - the only database surface the stores are allowed to use. */
interface SqlSession {
    fun <T> query(sql: String, vararg args: Any?, map: (Row) -> T): List<T>
    fun update(sql: String, vararg args: Any?): Int
    fun insert(sql: String, vararg args: Any?): Long
}

/**
 * The campaign database. The desktop host uses [JdbcDb] over sqlite-jdbc; the Android host
 * supplies its own implementation backed by android.database.sqlite. Schema, read/transaction
 * semantics and backup behaviour live here so both platforms stay identical.
 */
abstract class Db(protected val path: Path) {

    abstract fun <T> read(block: (SqlSession) -> T): T

    abstract fun <T> tx(block: (SqlSession) -> T): T

    /** Copies the whole campaign database to a single backup file (master notes section 14). */
    abstract fun backupTo(target: Path)

    protected fun migrate(session: SqlSession) {
        SCHEMA.forEach { sql -> session.update(sql) }
        // Journals became a shelf of volumes after the first release; older note rows adopt a volume on first read.
        addColumn(session, "player_notes", "volume_id", "INTEGER")
    }

    private fun addColumn(session: SqlSession, table: String, column: String, type: String) {
        val existing = session.query("PRAGMA table_info($table)") { it.getString("name") }
        if (column !in existing) session.update("ALTER TABLE $table ADD COLUMN $column $type")
    }

    private companion object {
        val SCHEMA = listOf(
            """CREATE TABLE IF NOT EXISTS campaigns(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                created_at TEXT NOT NULL,
                theme_json TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS app_meta(
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS sessions(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                started_at TEXT NOT NULL,
                ended_at TEXT,
                join_code TEXT NOT NULL,
                party_chat_paused INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS players(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                real_name TEXT NOT NULL,
                first_joined_at TEXT NOT NULL,
                last_seen_at TEXT NOT NULL,
                revoked INTEGER NOT NULL DEFAULT 0,
                party_muted INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS player_devices(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                token_hash TEXT NOT NULL UNIQUE,
                label TEXT NOT NULL,
                created_at TEXT NOT NULL,
                last_seen_at TEXT NOT NULL,
                revoked INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS characters(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                race TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'active',
                created_at TEXT NOT NULL,
                retired_at TEXT,
                death_note TEXT
            )""",
            """CREATE TABLE IF NOT EXISTS join_requests(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                kind TEXT NOT NULL,
                player_id INTEGER REFERENCES players(id) ON DELETE CASCADE,
                real_name TEXT NOT NULL,
                character_name TEXT NOT NULL,
                race TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'pending',
                created_at TEXT NOT NULL,
                poll_token_hash TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS messages(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id INTEGER NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                sender_player_id INTEGER REFERENCES players(id) ON DELETE SET NULL,
                sender_character_id INTEGER REFERENCES characters(id) ON DELETE SET NULL,
                audience TEXT NOT NULL,
                kind TEXT,
                body TEXT NOT NULL,
                created_at TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS message_recipients(
                message_id INTEGER NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                PRIMARY KEY(message_id, player_id)
            )""",
            """CREATE TABLE IF NOT EXISTS message_reads(
                message_id INTEGER NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                read_at TEXT NOT NULL,
                PRIMARY KEY(message_id, player_id)
            )""",
            """CREATE TABLE IF NOT EXISTS notes(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                session_id INTEGER NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                visibility TEXT NOT NULL DEFAULT 'all',
                pinned INTEGER NOT NULL DEFAULT 0,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS note_visibility(
                note_id INTEGER NOT NULL REFERENCES notes(id) ON DELETE CASCADE,
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                PRIMARY KEY(note_id, player_id)
            )""",
            // A journey is a campaign goal the GM posts for the table. Its parts are the smaller
            // steps the GM ticks off as the party finishes them.
            """CREATE TABLE IF NOT EXISTS journeys(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                title TEXT NOT NULL,
                goal TEXT NOT NULL DEFAULT '',
                reward TEXT NOT NULL DEFAULT '',
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS journey_parts(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                journey_id INTEGER NOT NULL REFERENCES journeys(id) ON DELETE CASCADE,
                text TEXT NOT NULL,
                done INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0,
                done_at TEXT,
                created_at TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS player_notes(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                character_id INTEGER REFERENCES characters(id) ON DELETE SET NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                revision INTEGER NOT NULL DEFAULT 1,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS journal_volumes(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                campaign_id INTEGER,
                campaign_name TEXT NOT NULL,
                character_name TEXT NOT NULL DEFAULT '',
                number INTEGER NOT NULL DEFAULT 1,
                opened_at TEXT NOT NULL,
                closed_at TEXT,
                imported INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS races(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0,
                active INTEGER NOT NULL DEFAULT 1
            )""",
            """CREATE TABLE IF NOT EXISTS reference_items(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                category TEXT NOT NULL,
                name TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0,
                data_json TEXT NOT NULL,
                visible_to_all INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS scriptora_unlocks(
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                reference_item_id INTEGER NOT NULL REFERENCES reference_items(id) ON DELETE CASCADE,
                unlocked_at TEXT NOT NULL,
                PRIMARY KEY(player_id, reference_item_id)
            )""",
            // One row per volume a player has read. The key makes a volume count once, so the
            // book's skill point cap cannot be passed by reading it again.
            """CREATE TABLE IF NOT EXISTS book_study(
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                reference_item_id INTEGER NOT NULL REFERENCES reference_items(id) ON DELETE CASCADE,
                volume INTEGER NOT NULL,
                mode TEXT NOT NULL,
                read_at TEXT NOT NULL,
                PRIMARY KEY(player_id, reference_item_id, volume)
            )""",
            """CREATE TABLE IF NOT EXISTS towns(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                visited INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS shops(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                town_id INTEGER NOT NULL REFERENCES towns(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                keeper TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '',
                hidden INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS shop_items(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                shop_id INTEGER NOT NULL REFERENCES shops(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                cost_text TEXT NOT NULL DEFAULT '',
                price_cc INTEGER,
                availability TEXT NOT NULL DEFAULT '',
                sort_order INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS character_location(
                character_id INTEGER PRIMARY KEY REFERENCES characters(id) ON DELETE CASCADE,
                town_id INTEGER NOT NULL REFERENCES towns(id) ON DELETE CASCADE
            )""",
            """CREATE TABLE IF NOT EXISTS conditions(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                campaign_id INTEGER NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
                kind TEXT NOT NULL,
                name TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS player_conditions(
                player_id INTEGER NOT NULL REFERENCES players(id) ON DELETE CASCADE,
                condition_id INTEGER NOT NULL REFERENCES conditions(id) ON DELETE CASCADE,
                applied_at TEXT NOT NULL,
                PRIMARY KEY(player_id, condition_id)
            )""",
            """CREATE TABLE IF NOT EXISTS dice_rolls(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id INTEGER NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                player_id INTEGER REFERENCES players(id) ON DELETE SET NULL,
                character_id INTEGER REFERENCES characters(id) ON DELETE SET NULL,
                dice_spec TEXT NOT NULL,
                results_json TEXT NOT NULL,
                total INTEGER NOT NULL,
                created_at TEXT NOT NULL
            )""",
            "CREATE INDEX IF NOT EXISTS idx_town_shops ON shops(town_id)",
            "CREATE INDEX IF NOT EXISTS idx_shop_items ON shop_items(shop_id)",
            "CREATE INDEX IF NOT EXISTS idx_messages_session ON messages(session_id)",
            "CREATE INDEX IF NOT EXISTS idx_journey_parts ON journey_parts(journey_id)",
            "CREATE INDEX IF NOT EXISTS idx_characters_player ON characters(player_id)",
        )
    }
}

/** Desktop implementation: one sqlite-jdbc connection per read or transaction. */
class JdbcDb(path: Path) : Db(path) {

    private val url: String = "jdbc:sqlite:${path.toAbsolutePath()}"

    init {
        path.toAbsolutePath().parent?.let { Files.createDirectories(it) }
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA journal_mode=WAL")
            }
        }
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
            migrate(JdbcSession(connection))
        }
    }

    private fun connect(): Connection = DriverManager.getConnection(url).also { connection ->
        connection.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
    }

    override fun <T> read(block: (SqlSession) -> T): T = connect().use { connection ->
        block(JdbcSession(connection))
    }

    override fun <T> tx(block: (SqlSession) -> T): T = connect().use { connection ->
        connection.autoCommit = false
        try {
            val result = block(JdbcSession(connection))
            connection.commit()
            result
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        }
    }

    override fun backupTo(target: Path) {
        target.toAbsolutePath().parent?.let { Files.createDirectories(it) }
        Files.deleteIfExists(target)
        connect().use { connection ->
            connection.prepareStatement("VACUUM INTO ?").use { statement ->
                statement.setString(1, target.toAbsolutePath().toString())
                statement.executeUpdate()
            }
        }
    }
}

class JdbcSession(private val connection: Connection) : SqlSession {

    override fun <T> query(sql: String, vararg args: Any?, map: (Row) -> T): List<T> =
        connection.prepareStatement(sql).use { statement ->
            statement.bind(args)
            statement.executeQuery().use { rows ->
                buildList { while (rows.next()) add(map(JdbcRow(rows))) }
            }
        }

    override fun update(sql: String, vararg args: Any?): Int =
        connection.prepareStatement(sql).use { statement ->
            statement.bind(args)
            statement.executeUpdate()
        }

    override fun insert(sql: String, vararg args: Any?): Long =
        connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS).use { statement ->
            statement.bind(args)
            statement.executeUpdate()
            statement.generatedKeys.use { keys -> if (keys.next()) keys.getLong(1) else -1L }
        }
}

private class JdbcRow(private val rows: ResultSet) : Row {
    override fun getString(column: String): String = rows.getString(column)
    override fun getStringOrNull(column: String): String? = rows.getString(column)
    override fun getLong(column: String): Long = rows.getLong(column)
    override fun getInt(column: String): Int = rows.getInt(column)
    override fun getDouble(column: String): Double = rows.getDouble(column)
    override fun wasNull(): Boolean = rows.wasNull()
}

private fun PreparedStatement.bind(args: Array<out Any?>) {
    args.forEachIndexed { index, value ->
        val position = index + 1
        if (value == null) setNull(position, Types.NULL) else setObject(position, value)
    }
}
