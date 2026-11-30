package io.github.serogee.hive.server.demo

import io.github.serogee.hive.core.model.AccountId
import io.github.serogee.hive.server.AccountData
import io.github.serogee.hive.server.deleteAccountRows
import io.github.serogee.hive.server.sync.JdbcSyncStore
import io.github.serogee.hive.server.sync.SyncDatabase
import io.github.serogee.hive.server.sync.SyncStore
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The demo server's SQLite file. Data survives restarts until [DemoSeed.reset] runs.
 *
 * One connection serves all requests, one at a time. That is enough for a classroom demo.
 */
class DemoDatabase private constructor(private val connection: Connection) : AutoCloseable {
    private val mutex = Mutex()

    suspend fun <T> read(block: (Connection) -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) { block(connection) }
    }

    /** Runs [block] in one transaction. */
    suspend fun <T> write(block: (Connection) -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) { transaction(block) }
    }

    fun <T> transaction(block: (Connection) -> T): T {
        connection.autoCommit = false
        try {
            return block(connection).also { connection.commit() }
        } catch (e: Throwable) {
            connection.rollback()
            throw e
        } finally {
            connection.autoCommit = true
        }
    }

    fun isEmpty(): Boolean = connection.createStatement().use { statement ->
        statement.executeQuery("SELECT COUNT(*) FROM accounts").use { it.next() && it.getInt(1) == 0 }
    }

    fun dropAll() = connection.createStatement().use { statement ->
        listOf("sync_sequence", "sync_accounts", "sync_records", "sync_stacks", "attempts", "submissions", "participants", "rooms", "sessions", "accounts").forEach {
            statement.executeUpdate("DROP TABLE IF EXISTS $it")
        }
    }

    fun createSchema() = connection.createStatement().use { statement ->
        SCHEMA.forEach(statement::executeUpdate)
        statement.executeUpdate("PRAGMA user_version = $SCHEMA_VERSION")
    }

    private fun schemaVersion(): Int = connection.createStatement().use { statement ->
        statement.executeQuery("PRAGMA user_version").use { if (it.next()) it.getInt(1) else 0 }
    }

    /** Account data that phones sync. One connection writes at a time, which also orders the changes. */
    fun syncStore(): SyncStore = JdbcSyncStore(
        object : SyncDatabase {
            override val tables = ""

            override suspend fun <T> read(block: (Connection) -> T): T = this@DemoDatabase.read(block)

            override suspend fun <T> writeForAccount(accountId: AccountId, block: (Connection) -> T): T = write(block)

            override fun nextChange(connection: Connection): Long = connection.createStatement().use { statement ->
                statement.executeUpdate("UPDATE sync_sequence SET value = value + 1")
                statement.executeQuery("SELECT value FROM sync_sequence").use { it.next(); it.getLong(1) }
            }
        },
    )

    /** Deletes a demo account, its sign-ins, and what it synced, in one transaction. */
    fun accountData(): AccountData = AccountData { accountId ->
        write { deleteAccountRows(it, "", accountId, extraTables = listOf("sessions")) }
    }

    override fun close() = connection.close()

    companion object {
        fun open(path: Path): DemoDatabase {
            path.toAbsolutePath().parent?.let(Files::createDirectories)
            val connection = DriverManager.getConnection("jdbc:sqlite:$path")
            connection.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
            return DemoDatabase(connection).also { db ->
                // Demo data is disposable. An older layout is replaced, and startup seeds it again.
                if (db.schemaVersion() != SCHEMA_VERSION) db.dropAll()
                db.createSchema()
            }
        }

        const val SCHEMA_VERSION = 10

        private val SCHEMA = listOf(
            """
            CREATE TABLE IF NOT EXISTS accounts (
                id TEXT PRIMARY KEY,
                username TEXT NOT NULL UNIQUE,
                password_hash TEXT NOT NULL,
                display_name TEXT NOT NULL,
                avatar_json TEXT
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS sessions (
                token_hash TEXT PRIMARY KEY,
                account_id TEXT NOT NULL REFERENCES accounts(id),
                created_at INTEGER NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS rooms (
                id TEXT PRIMARY KEY,
                code TEXT NOT NULL UNIQUE,
                title TEXT NOT NULL,
                host_name TEXT NOT NULL,
                host_account_id TEXT REFERENCES accounts(id),
                mode TEXT NOT NULL,
                admission TEXT NOT NULL,
                status TEXT NOT NULL,
                stack_json TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                deadline_at INTEGER,
                revision INTEGER NOT NULL,
                reveal_policy TEXT NOT NULL,
                question_index INTEGER,
                question_open INTEGER NOT NULL,
                question_opened_at INTEGER,
                speed_scoring INTEGER NOT NULL,
                time_tiebreak INTEGER NOT NULL,
                shuffle_questions INTEGER NOT NULL DEFAULT 0,
                shuffle_choices INTEGER NOT NULL DEFAULT 0,
                max_players INTEGER,
                host_avatar_json TEXT,
                show_leaderboard_between_questions INTEGER NOT NULL DEFAULT 1
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS participants (
                id TEXT PRIMARY KEY,
                room_id TEXT NOT NULL REFERENCES rooms(id),
                display_name TEXT NOT NULL,
                role TEXT NOT NULL,
                account_id TEXT REFERENCES accounts(id),
                token_hash TEXT NOT NULL,
                joined_at INTEGER NOT NULL,
                left_at INTEGER,
                avatar_json TEXT
            )
            """,
            "CREATE INDEX IF NOT EXISTS participants_by_room ON participants(room_id)",
            """
            CREATE TABLE IF NOT EXISTS submissions (
                id TEXT PRIMARY KEY,
                room_id TEXT NOT NULL REFERENCES rooms(id),
                participant_id TEXT NOT NULL REFERENCES participants(id),
                question_id TEXT NOT NULL,
                answer_json TEXT NOT NULL,
                correct INTEGER NOT NULL,
                points INTEGER NOT NULL,
                idempotency_key TEXT NOT NULL,
                accepted_at INTEGER NOT NULL,
                response_millis INTEGER,
                speed_bonus_tenths INTEGER NOT NULL,
                UNIQUE (participant_id, question_id),
                UNIQUE (participant_id, idempotency_key)
            )
            """,
            "CREATE INDEX IF NOT EXISTS submissions_by_room ON submissions(room_id)",
            """
            CREATE TABLE IF NOT EXISTS attempts (
                room_id TEXT NOT NULL REFERENCES rooms(id),
                participant_id TEXT NOT NULL REFERENCES participants(id),
                question_index INTEGER NOT NULL,
                opened_at INTEGER NOT NULL,
                finished INTEGER NOT NULL,
                PRIMARY KEY (room_id, participant_id)
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS sync_stacks (
                account_id TEXT NOT NULL REFERENCES accounts(id),
                stack_id TEXT NOT NULL,
                version INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted INTEGER NOT NULL,
                document TEXT,
                change_seq INTEGER NOT NULL,
                PRIMARY KEY (account_id, stack_id)
            )
            """,
            "CREATE INDEX IF NOT EXISTS sync_stacks_by_change ON sync_stacks(account_id, change_seq)",
            """
            CREATE TABLE IF NOT EXISTS sync_records (
                account_id TEXT NOT NULL REFERENCES accounts(id),
                kind TEXT NOT NULL,
                id TEXT NOT NULL,
                happened_at INTEGER NOT NULL,
                data TEXT NOT NULL,
                change_seq INTEGER NOT NULL,
                PRIMARY KEY (account_id, kind, id)
            )
            """,
            "CREATE INDEX IF NOT EXISTS sync_records_by_change ON sync_records(account_id, change_seq)",
            "CREATE TABLE IF NOT EXISTS sync_accounts (account_id TEXT PRIMARY KEY REFERENCES accounts(id), generation INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS sync_sequence (value INTEGER NOT NULL)",
            "INSERT INTO sync_sequence (value) SELECT 0 WHERE NOT EXISTS (SELECT 1 FROM sync_sequence)",
        ).map { it.trimIndent() }
    }
}
