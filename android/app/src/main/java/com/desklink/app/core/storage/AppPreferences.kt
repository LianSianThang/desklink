package com.desklink.app.core.storage

import android.content.Context
import android.os.Build
import com.desklink.app.core.network.ApiClient
import com.desklink.app.domain.model.Account
import com.desklink.app.domain.model.SessionGrant
import com.desklink.app.domain.model.SessionStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class StoredSession(
    val sessionId: String,
    val token: String,
    val deviceId: String,
    val agentName: String,
    val address: String,
    val formattedAddress: String,
    val status: String,
    val expiresAt: Long? = null
)

class AppPreferences(context: Context, private val json: Json) {
    private val prefs = context.getSharedPreferences("desklink.prefs.v1", Context.MODE_PRIVATE)
    private val secure = SecureStore(context)

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER, null)?.takeIf { it.isNotBlank() }
            ?: ApiClient.DEFAULT_BASE_URL
        set(value) {
            prefs.edit().putString(KEY_SERVER, value).apply()
        }

    var quality: String
        get() = prefs.getString(KEY_QUALITY, null) ?: "balanced"
        set(value) {
            prefs.edit().putString(KEY_QUALITY, value).apply()
        }

    var clientName: String
        get() = prefs.getString(KEY_CLIENT_NAME, null)
            ?: "Android ${Build.MODEL}".take(40).ifBlank { "Android device" }
        set(value) {
            prefs.edit().putString(KEY_CLIENT_NAME, value.trim().take(40)).apply()
        }

    var hasSeenGestureTip: Boolean
        get() = prefs.getBoolean(KEY_GESTURE_TIP, false)
        set(value) {
            prefs.edit().putBoolean(KEY_GESTURE_TIP, value).apply()
        }

    fun saveAccount(token: String, account: Account) {
        secure.putString(KEY_ACCOUNT_TOKEN, token)
        secure.putString(KEY_ACCOUNT_ID, account.id)
        secure.putString(KEY_ACCOUNT_EMAIL, account.email)
        secure.putString(KEY_ACCOUNT_NAME, account.name.orEmpty())
    }

    fun accountToken(): String? = secure.getString(KEY_ACCOUNT_TOKEN)

    fun account(): Account? {
        val token = accountToken() ?: return null
        if (token.isBlank()) return null
        val email = secure.getString(KEY_ACCOUNT_EMAIL).orEmpty()
        val id = secure.getString(KEY_ACCOUNT_ID).orEmpty()
        if (id.isBlank() || email.isBlank()) return null
        return Account(
            id = id,
            email = email,
            name = secure.getString(KEY_ACCOUNT_NAME)?.takeIf { it.isNotBlank() }
        )
    }

    fun clearAccount() {
        secure.remove(KEY_ACCOUNT_TOKEN)
        secure.remove(KEY_ACCOUNT_ID)
        secure.remove(KEY_ACCOUNT_EMAIL)
        secure.remove(KEY_ACCOUNT_NAME)
    }

    fun saveSession(grant: SessionGrant) {
        val stored = StoredSession(
            sessionId = grant.sessionId,
            token = grant.token,
            deviceId = grant.deviceId,
            agentName = grant.agentName,
            address = grant.address,
            formattedAddress = grant.formattedAddress,
            status = grant.status.name.lowercase(),
            expiresAt = grant.expiresAt
        )
        secure.putString(KEY_SESSION, json.encodeToString(StoredSession.serializer(), stored))
    }

    fun session(): SessionGrant? {
        val raw = secure.getString(KEY_SESSION) ?: return null
        return runCatching {
            val stored = json.decodeFromString(StoredSession.serializer(), raw)
            SessionGrant(
                sessionId = stored.sessionId,
                token = stored.token,
                deviceId = stored.deviceId,
                agentName = stored.agentName,
                address = stored.address,
                formattedAddress = stored.formattedAddress,
                status = SessionStatus.fromWire(stored.status),
                expiresAt = stored.expiresAt
            )
        }.getOrNull()
    }

    fun clearSession() {
        secure.remove(KEY_SESSION)
    }

    fun clearAll() {
        prefs.edit().clear().apply()
        secure.clearAll()
    }

    private companion object {
        const val KEY_SERVER = "serverUrl"
        const val KEY_QUALITY = "quality"
        const val KEY_CLIENT_NAME = "clientName"
        const val KEY_GESTURE_TIP = "gestureTipSeen"
        const val KEY_ACCOUNT_TOKEN = "account.token"
        const val KEY_ACCOUNT_ID = "account.id"
        const val KEY_ACCOUNT_EMAIL = "account.email"
        const val KEY_ACCOUNT_NAME = "account.name"
        const val KEY_SESSION = "session.grant"
    }
}
