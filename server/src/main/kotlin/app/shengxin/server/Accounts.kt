package app.shengxin.server

import at.favre.lib.crypto.bcrypt.BCrypt
import at.favre.lib.crypto.bcrypt.LongPasswordStrategies
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.ResultSet
import java.time.Duration
import java.util.Base64
import java.util.UUID

@Serializable internal data class Registration(val account: String, val password: String, val nickname: String)
@Serializable internal data class Login(val account: String, val password: String)
@Serializable internal data class User(val id: String, val account: String, val nickname: String)
@Serializable internal data class Member(val userId: String, val nickname: String)
@Serializable internal data class Family(val id: String, val name: String, val members: List<Member>)
@Serializable internal data class Me(val user: User, val family: Family?)
@Serializable internal data class Session(val token: String, val user: User, val family: Family?)
@Serializable internal data class FamilyName(val name: String)
@Serializable internal data class FamilyResponse(val family: Family)
@Serializable internal data class Join(val code: String)
@Serializable internal data class Invite(val code: String, val expiresAt: Long)
@Serializable internal data class Preview(val familyName: String, val ownerNickname: String, val memberCount: Int)

internal data class Identity(val user: User, val familyId: String?) {
    fun requireFamily() = familyId ?: throw ApiError(403, "not_in_family", "请先创建或加入家庭")
}

private val random = SecureRandom()
private val encoder = Base64.getUrlEncoder().withoutPadding()
private val bcryptVersion = BCrypt.Version.VERSION_2B
private val longPasswords = LongPasswordStrategies.hashSha512(bcryptVersion)
private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
private val accountPattern = Regex("[a-z0-9_]{3,32}")
private fun String.characters() = codePointCount(0, length)
private fun ResultSet.identity() = Identity(
    User(getString("id"), getString("account"), getString("nickname")), getString("family_id")
)

internal fun tokenHash(token: String): String =
    encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))

internal fun Connection.authorize(hash: String, now: Long): Identity =
    rows(
        """SELECT u.id, u.account, u.nickname, u.family_id FROM sessions s
           JOIN users u ON u.id=s.user_id WHERE s.hash=? AND s.expires_at>?""",
        hash, now,
    ) { it.identity() }.singleOrNull() ?: throw unauthorized()

internal fun Connection.family(id: String): Family {
    val name = rows("SELECT name FROM families WHERE id=?", id) { it.getString(1) }.single()
    val members = rows("SELECT id,nickname FROM users WHERE family_id=? ORDER BY rowid", id) {
        Member(it.getString(1), it.getString(2))
    }
    return Family(id, name, members)
}

private fun Connection.newSession(identity: Identity, now: Long): Session {
    val token = encoder.encodeToString(ByteArray(32).also(random::nextBytes))
    update("DELETE FROM sessions WHERE expires_at<=?", now)
    update("INSERT INTO sessions VALUES (?,?,?)", tokenHash(token), identity.user.id, now + Duration.ofDays(90).toMillis())
    return Session(token, identity.user, identity.familyId?.let { family(it) })
}

internal fun Database.register(input: Registration, now: Long): Session {
    val nickname = input.nickname.trim()
    if (!input.account.matches(accountPattern) || input.password.characters() < 8 || nickname.characters() !in 1..16) {
        invalid()
    }
    val hash = BCrypt.with(bcryptVersion, longPasswords).hashToString(10, input.password.toCharArray())
    val user = User(UUID.randomUUID().toString(), input.account, nickname)
    return transaction {
        val count = update(
            "INSERT INTO users(id,account,nickname,password_hash) VALUES (?,?,?,?) ON CONFLICT(account) DO NOTHING",
            user.id, user.account, user.nickname, hash,
        )
        if (count == 0) throw ApiError(409, "account_taken", "账号已注册")
        newSession(Identity(user, null), now)
    }
}

private fun locked(millis: Long) = ApiError(423, "locked", "登录失败次数过多，请稍后再试", (millis + 999) / 1000)
private fun badCredentials() = ApiError(401, "bad_credentials", "账号或密码错误")

internal fun Database.login(input: Login, now: Long): Session = transaction {
    // 失败计数也要提交，事务结束后再向调用方抛出登录错误。
    val account = rows("SELECT * FROM users WHERE account=?", input.account) {
        val remaining = it.getLong("locked_until") - now
        if (remaining > 0) throw locked(remaining)
        Triple(it.identity(), it.getString("password_hash"), it.getInt("failures"))
    }.singleOrNull() ?: throw badCredentials()
    val (identity, hash, failures) = account
    if (!BCrypt.verifyer(bcryptVersion, longPasswords).verify(input.password.toCharArray(), hash).verified) {
        val lock = failures >= 4
        val duration = Duration.ofMinutes(5).toMillis()
        update(
            "UPDATE users SET failures=?, locked_until=? WHERE id=?",
            if (lock) 0 else failures + 1, if (lock) now + duration else 0, identity.user.id,
        )
        Result.failure(if (lock) locked(duration) else badCredentials())
    } else {
        update("UPDATE users SET failures=0, locked_until=0 WHERE id=?", identity.user.id)
        Result.success(newSession(identity, now))
    }
}.getOrThrow()

private fun Identity.requireUnassigned() {
    if (familyId != null) throw ApiError(409, "already_in_family", "已加入家庭")
}

internal fun Connection.createFamily(identity: Identity, name: String): FamilyResponse {
    identity.requireUnassigned()
    if (name.isBlank()) invalid()
    val id = UUID.randomUUID().toString()
    update("INSERT INTO families(id,name,owner_id) VALUES (?,?,?)", id, name.trim(), identity.user.id)
    return assign(identity, id)
}

private fun Connection.assign(identity: Identity, familyId: String): FamilyResponse {
    update("UPDATE users SET family_id=? WHERE id=?", familyId, identity.user.id)
    return FamilyResponse(family(familyId))
}

internal fun Connection.invite(familyId: String, now: Long): Invite {
    val expires = now + Duration.ofHours(48).toMillis()
    while (true) {
        val code = buildString { repeat(6) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
        if (update(
                "INSERT INTO invites(code,family_id,expires_at) VALUES (?,?,?) ON CONFLICT(code) DO NOTHING",
                code, familyId, expires
            ) == 1
        ) return Invite(code, expires)
    }
}

private fun Connection.lookup(code: String, now: Long): String =
    rows("SELECT family_id FROM invites WHERE code=? AND expires_at>? AND revoked=0", code.uppercase(), now) {
        it.getString(1)
    }.singleOrNull() ?: throw ApiError(404, "invite_invalid", "邀请码无效或已过期")

internal fun Connection.preview(code: String, now: Long): Preview =
    rows(
        """SELECT f.name,u.nickname,(SELECT count(*) FROM users WHERE family_id=f.id)
           FROM families f JOIN users u ON u.id=f.owner_id WHERE f.id=?""",
        lookup(code, now),
    ) { Preview(it.getString(1), it.getString(2), it.getInt(3)) }.single()

internal fun Connection.join(identity: Identity, code: String, now: Long): FamilyResponse {
    identity.requireUnassigned()
    return assign(identity, lookup(code, now))
}
