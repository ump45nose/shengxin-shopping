package app.shengxin.server

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.Instant
import java.time.ZoneOffset

// 单实例家庭服务。所有读写和备份串行，合并判断、分配序号和落库在同一事务内。
internal class Database(private val path: Path) : AutoCloseable {
    private val connection: Connection

    init {
        Files.createDirectories(path.parent)
        connection = DriverManager.getConnection("jdbc:sqlite:$path")
        connection.createStatement().use {
            it.execute("PRAGMA foreign_keys=ON")
            it.execute("PRAGMA journal_mode=WAL")
        }
        transaction {
            // 独立的限次表不改同步库版本，方便回滚到只认识 v1 的服务。
            update("""CREATE TABLE IF NOT EXISTS lookup_quota (
                family_id TEXT PRIMARY KEY REFERENCES families(id), day TEXT NOT NULL, used INTEGER NOT NULL
            )""")
            val version = rows("PRAGMA user_version") { it.getInt(1) }.single()
            check(version <= migrations.size) { "数据库版本高于服务版本" }
            migrations.drop(version).forEachIndexed { index, statements ->
                statements.forEach { update(it) }
                update("PRAGMA user_version=${version + index + 1}")
            }
        }
    }

    @Synchronized
    fun <T> transaction(block: Connection.() -> T): T {
        connection.autoCommit = false
        try {
            val value = connection.block()
            connection.commit()
            return value
        } catch (e: Throwable) {
            connection.rollback()
            throw e
        } finally {
            connection.autoCommit = true
        }
    }

    @Synchronized
    fun backup(now: Long) {
        val dir = Files.createDirectories(path.resolveSibling("backups"))
        val date = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate()
        val target = dir.resolve("shengxin-$date.db")
        if (!Files.exists(target)) {
            val temporary = dir.resolve("shengxin-$date.tmp")
            Files.deleteIfExists(temporary)
            connection.update("VACUUM INTO ?", temporary.toString())
            Files.move(temporary, target)
        }
        Files.newDirectoryStream(dir, "shengxin-????-??-??.db").use { backups ->
            backups.sortedDescending().drop(7).forEach(Files::delete)
        }
    }

    @Synchronized
    override fun close() = connection.close()
}

private val migrations = listOf(
    listOf(
        """CREATE TABLE users (
            id TEXT PRIMARY KEY, account TEXT NOT NULL UNIQUE, nickname TEXT NOT NULL,
            password_hash TEXT NOT NULL, failures INTEGER NOT NULL DEFAULT 0,
            locked_until INTEGER NOT NULL DEFAULT 0, family_id TEXT REFERENCES families(id)
        )""",
        "CREATE INDEX members ON users(family_id)",
        """CREATE TABLE sessions (
            hash TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id), expires_at INTEGER NOT NULL
        )""",
        """CREATE TABLE families (
            id TEXT PRIMARY KEY, name TEXT NOT NULL, owner_id TEXT NOT NULL REFERENCES users(id),
            seq INTEGER NOT NULL DEFAULT 0
        )""",
        """CREATE TABLE invites (
            code TEXT PRIMARY KEY, family_id TEXT NOT NULL REFERENCES families(id),
            expires_at INTEGER NOT NULL, revoked INTEGER NOT NULL DEFAULT 0
        )""",
        """CREATE TABLE records (
            family_id TEXT NOT NULL REFERENCES families(id), kind TEXT NOT NULL, id TEXT NOT NULL,
            modified INTEGER NOT NULL, deleted INTEGER NOT NULL, data TEXT NOT NULL,
            seq INTEGER NOT NULL, updated_by TEXT NOT NULL,
            PRIMARY KEY (family_id, kind, id), UNIQUE (family_id, seq)
        )""",
    ),
)

private fun Connection.prepare(sql: String, args: Array<out Any?>): PreparedStatement =
    prepareStatement(sql).apply { args.forEachIndexed { index, arg -> setObject(index + 1, arg) } }

internal fun Connection.update(sql: String, vararg args: Any?): Int =
    prepare(sql, args).use { it.executeUpdate() }

internal fun <T> Connection.rows(sql: String, vararg args: Any?, read: (ResultSet) -> T): List<T> =
    prepare(sql, args).use { statement ->
        statement.executeQuery().use { result ->
            buildList { while (result.next()) add(read(result)) }
        }
    }
