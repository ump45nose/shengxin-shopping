package app.shengxin.server

import app.shengxin.core.EvidenceStatus
import app.shengxin.core.isValidVerifiedEvidence
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.sql.Connection
import java.time.Instant
import java.time.LocalDate

@Serializable internal data class Change(
    val table: String,
    val id: String,
    val clientModifiedAt: Long,
    val deleted: Boolean,
    val data: JsonObject,
)

@Serializable internal data class Record(
    val table: String,
    val id: String,
    val clientModifiedAt: Long,
    val deleted: Boolean,
    val data: JsonObject,
    val serverSeq: Long,
    val updatedBy: String,
)

@Serializable internal data class Push(val changes: List<Change>)
@Serializable internal data class Applied(
    val table: String,
    val id: String,
    val applied: Boolean,
    val serverSeq: Long,
    val error: String? = null,
)
@Serializable internal data class Results(val results: List<Applied>)
@Serializable internal data class Pull(val changes: List<Record>, val nextSince: Long, val hasMore: Boolean)

private val tables = setOf("items", "products", "quotes", "evidence", "purchases")
private data class Previous(val modified: Long, val seq: Long, val data: String, val deleted: Boolean)

private fun JsonObject.str(key: String): String? {
    val el = this[key] ?: return null
    if (el is JsonNull || el !is JsonPrimitive || !el.isString) return null
    return el.content
}

private fun JsonObject.instant(key: String): Instant? {
    val el = this[key] ?: return null
    if (el is JsonNull || el !is JsonPrimitive) return null
    return if (el.isString) {
        val text = el.content.trim()
        text.toLongOrNull()?.let(Instant::ofEpochMilli)
            ?: runCatching { Instant.parse(text) }.getOrNull()
    } else {
        el.longOrNull?.let(Instant::ofEpochMilli)
    }
}

private fun isValidEvidenceChange(deleted: Boolean, data: JsonObject): Boolean {
    if (deleted) return true
    if (data.str("status") != EvidenceStatus.VERIFIED.name) return true
    val checkedOn = data.str("checkedOn")?.trim()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    return isValidVerifiedEvidence(
        number = data.str("number"),
        excerpt = data.str("excerpt"),
        sourceLink = data.str("sourceLink"),
        officialOpenedAt = data.instant("officialOpenedAt"),
        checkedBy = data.str("checkedBy"),
        checkedOn = checkedOn,
    )
}

internal fun Connection.push(identity: Identity, changes: List<Change>): Pair<Results, Long?> {
    val family = identity.requireFamily()
    if (changes.size > 200 || changes.any { it.table !in tables || it.id.isBlank() }) invalid()
    var lastSeq: Long? = null
    val results = changes.map { change ->
        val (table, id, modified, deleted, data) = change
        val old = rows(
            "SELECT modified,seq,data,deleted FROM records WHERE family_id=? AND kind=? AND id=?", family, table, id
        ) { Previous(it.getLong(1), it.getLong(2), it.getString(3), it.getBoolean(4)) }.singleOrNull()
        if (table == "evidence" && !isValidEvidenceChange(deleted, data)) {
            return@map Applied(table, id, false, old?.seq ?: 0L, "invalid_evidence")
        }
        if (old != null) {
            if (modified < old.modified) return@map Applied(table, id, false, old.seq)
            // 同一毫秒也可能有多次编辑，JSON 对象的字段顺序不影响内容。
            if (modified == old.modified && deleted == old.deleted && data == Json.parseToJsonElement(old.data)) {
                return@map Applied(table, id, true, old.seq)
            }
        }
        val seq = rows("UPDATE families SET seq=seq+1 WHERE id=? RETURNING seq", family) {
            it.getLong(1)
        }.single()
        val payload = if (table == "purchases" && old != null) old.data else data.toString()
        update(
            """INSERT INTO records(family_id,kind,id,modified,deleted,data,seq,updated_by) VALUES (?,?,?,?,?,?,?,?)
               ON CONFLICT(family_id,kind,id) DO UPDATE SET modified=excluded.modified, deleted=excluded.deleted,
               data=excluded.data, seq=excluded.seq, updated_by=excluded.updated_by""",
            family, table, id, modified, deleted, payload, seq, identity.user.nickname,
        )
        lastSeq = seq
        Applied(table, id, true, seq)
    }
    return Results(results) to lastSeq
}

internal fun Connection.pull(family: String, since: Long, limit: Int): Pull {
    if (since < 0 || limit !in 1..500) invalid()
    val page = rows(
        """SELECT kind,id,modified,deleted,data,seq,updated_by FROM records
           WHERE family_id=? AND seq>? ORDER BY seq LIMIT ?""", family, since, limit + 1
    ) {
        Record(
            it.getString(1), it.getString(2), it.getLong(3), it.getBoolean(4),
            Json.parseToJsonElement(it.getString(5)).jsonObject, it.getLong(6), it.getString(7),
        )
    }
    val changes = page.take(limit)
    return Pull(changes, changes.lastOrNull()?.serverSeq ?: since, page.size > limit)
}

// 通知只用于唤醒拉取。慢连接保留一个待发序号，不积压业务数据。
internal class Subscribers {
    private val families = mutableMapOf<String, MutableSet<Channel<Long>>>()

    @Synchronized
    fun subscribe(family: String): Channel<Long> = Channel<Long>(Channel.CONFLATED).also {
        families.getOrPut(family) { mutableSetOf() }.add(it)
    }

    @Synchronized
    fun unsubscribe(family: String, channel: Channel<Long>) {
        families[family]?.let {
            it.remove(channel)
            if (it.isEmpty()) families.remove(family)
        }
        channel.close()
    }

    @Synchronized
    fun changed(family: String, seq: Long) {
        families[family]?.forEach { it.trySend(seq) }
    }
}
