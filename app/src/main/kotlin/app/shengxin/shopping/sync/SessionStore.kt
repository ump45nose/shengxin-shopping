package app.shengxin.shopping.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val DEFAULT_SERVER_URL = "http://100.100.246.29:18330"

data class UserInfo(
    val id: String,
    val account: String,
    val nickname: String,
)

data class FamilyMember(
    val userId: String,
    val nickname: String,
)

data class FamilyInfo(
    val id: String,
    val name: String,
    val members: List<FamilyMember>,
)

data class InviteInfo(
    val code: String,
    val expiresAt: Long,
)

data class InvitePreview(
    val familyName: String,
    val ownerNickname: String,
    val memberCount: Int,
)

data class AuthSession(
    val token: String,
    val user: UserInfo,
    val family: FamilyInfo?,
    val cachedInvite: InviteInfo? = null,
    val reauthRequired: Boolean = false,
    val sessionEpoch: String? = null,
) {
    val hasValidToken: Boolean
        get() = !reauthRequired && token.isNotBlank()

    // 禁止 token 意外出现在日志或错误堆栈中
    override fun toString(): String =
        "AuthSession(token=***, user=${user.account}, family=${family?.id}, reauthRequired=$reauthRequired)"
}

interface SessionStore {
    val serverUrl: StateFlow<String>
    val session: StateFlow<AuthSession?>

    fun setServerUrl(url: String)
    fun saveSession(session: AuthSession)
    fun updateFamily(family: FamilyInfo?)
    fun updateCachedInvite(invite: InviteInfo?)
    fun markSessionExpired()
    fun clearSession()
}

class InMemorySessionStore(
    initialServerUrl: String = DEFAULT_SERVER_URL,
    initialSession: AuthSession? = null,
) : SessionStore {
    private val _serverUrl = MutableStateFlow(initialServerUrl)
    override val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _session = MutableStateFlow(initialSession)
    override val session: StateFlow<AuthSession?> = _session.asStateFlow()

    override fun setServerUrl(url: String) {
        _serverUrl.value = url
    }

    override fun saveSession(session: AuthSession) {
        _session.value = session
    }

    override fun updateFamily(family: FamilyInfo?) {
        _session.value = _session.value?.copy(family = family)
    }

    override fun updateCachedInvite(invite: InviteInfo?) {
        _session.value = _session.value?.copy(cachedInvite = invite)
    }

    override fun markSessionExpired() {
        val current = _session.value ?: return
        if (current.reauthRequired && current.token.isEmpty()) return
        _session.value = current.copy(token = "", reauthRequired = true)
    }

    override fun clearSession() {
        _session.value = null
    }
}

class EncryptedSessionStore(context: Context) : SessionStore {
    private val appContext = context.applicationContext
    private val gson = Gson()
    private val prefs: SharedPreferences = openEncryptedPrefs(appContext)

    private val _serverUrl = MutableStateFlow(
        prefs.getString(KEY_SERVER_URL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER_URL
    )
    override val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _session = MutableStateFlow(readSession())
    override val session: StateFlow<AuthSession?> = _session.asStateFlow()

    override fun setServerUrl(url: String) {
        prefs.edit().putString(KEY_SERVER_URL, url).apply()
        _serverUrl.value = url
    }

    override fun saveSession(session: AuthSession) {
        prefs.edit().putString(KEY_SESSION_JSON, gson.toJson(session)).apply()
        _session.value = session
    }

    override fun updateFamily(family: FamilyInfo?) {
        val current = _session.value ?: return
        saveSession(current.copy(family = family))
    }

    override fun updateCachedInvite(invite: InviteInfo?) {
        val current = _session.value ?: return
        saveSession(current.copy(cachedInvite = invite))
    }

    override fun markSessionExpired() {
        val current = _session.value ?: return
        if (current.reauthRequired && current.token.isEmpty()) return
        saveSession(current.copy(token = "", reauthRequired = true))
    }

    override fun clearSession() {
        prefs.edit().remove(KEY_SESSION_JSON).apply()
        _session.value = null
    }

    private fun readSession(): AuthSession? {
        val raw = prefs.getString(KEY_SESSION_JSON, null) ?: return null
        return runCatching { gson.fromJson(raw, AuthSession::class.java) }
            .getOrNull()
            ?.takeIf { it.user.id.isNotBlank() && (it.token.isNotBlank() || it.reauthRequired) }
    }

    companion object {
        private const val PREFS_NAME = "shengxin_secure_session"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_SESSION_JSON = "session_json"

        private fun openEncryptedPrefs(context: Context): SharedPreferences {
            return try {
                createEncryptedPrefs(context)
            } catch (_: Exception) {
                // Keystore 密钥失效（如恢复备份后）时清空失效密文并重建，避免启动崩溃
                context.deleteSharedPreferences(PREFS_NAME)
                createEncryptedPrefs(context)
            }
        }

        private fun createEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }
}
