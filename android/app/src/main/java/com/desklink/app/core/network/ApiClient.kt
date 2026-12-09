package com.desklink.app.core.network

import com.desklink.app.core.network.dto.AccountDto
import com.desklink.app.core.network.dto.AppsResponse
import com.desklink.app.core.network.dto.AuthResponse
import com.desklink.app.core.network.dto.DeviceDto
import com.desklink.app.core.network.dto.DevicesResponse
import com.desklink.app.core.network.dto.ErrorBody
import com.desklink.app.core.network.dto.SessionCreatedDto
import com.desklink.app.core.network.dto.SessionResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thin, typed gateway to the DeskLink relay. Every call maps transport failures
 * and relay error envelopes onto [ApiException] so the presentation layer never
 * has to deal with HTTP details.
 */
class ApiClient(
    private val json: Json,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {
    @Volatile
    var baseUrl: String = DEFAULT_BASE_URL

    fun setBaseUrl(raw: String): String? {
        val normalized = normalizeBaseUrl(raw) ?: return null
        baseUrl = normalized
        return normalized
    }

    suspend fun info(): JsonObject = request("GET", "/api/info").asObject()

    suspend fun register(email: String, password: String, name: String?): AuthResponse {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
            if (!name.isNullOrBlank()) put("name", name)
        }
        return decode(request("POST", "/api/auth/register", body = body))
    }

    suspend fun login(email: String, password: String): AuthResponse {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        return decode(request("POST", "/api/auth/login", body = body))
    }

    suspend fun me(token: String): AuthResponse = decode(request("GET", "/api/auth/me", token = token))

    suspend fun logout(token: String) {
        request("POST", "/api/auth/logout", token = token, body = buildJsonObject { })
    }

    suspend fun devices(token: String): List<DeviceDto> =
        decode<DevicesResponse>(request("GET", "/api/devices", token = token)).devices

    suspend fun createSession(token: String, deviceId: String, clientName: String): SessionCreatedDto {
        val body = buildJsonObject {
            put("deviceId", deviceId)
            put("clientName", clientName)
        }
        return decode(request("POST", "/api/sessions", token = token, body = body))
    }

    suspend fun getSession(sessionId: String, token: String): SessionResponse =
        decode(request("GET", "/api/sessions/$sessionId", token = token))

    suspend fun endSession(sessionId: String, token: String) {
        request("DELETE", "/api/sessions/$sessionId", token = token)
    }

    suspend fun apps(sessionId: String, token: String): List<com.desklink.app.core.network.dto.AppDto> =
        decode<AppsResponse>(request("GET", "/api/sessions/$sessionId/apps", token = token)).apps

    suspend fun launchApp(sessionId: String, token: String, appId: String) {
        val body = buildJsonObject { put("appId", appId) }
        request("POST", "/api/sessions/$sessionId/apps/launch", token = token, body = body)
    }

    suspend fun sendSystem(sessionId: String, token: String, action: String, delaySeconds: Int?) {
        val body = buildJsonObject {
            put("action", action)
            put("confirm", true)
            if (delaySeconds != null) put("delaySeconds", delaySeconds)
        }
        request("POST", "/api/sessions/$sessionId/system", token = token, body = body)
    }

    suspend fun sendInput(sessionId: String, token: String, input: JsonObject) {
        request("POST", "/api/sessions/$sessionId/input", token = token, body = input)
    }

    /* ------------------------------------------------------------------ */
    /* Transport                                                           */
    /* ------------------------------------------------------------------ */

    private suspend fun request(
        method: String,
        path: String,
        token: String? = null,
        body: JsonElement? = null
    ): JsonElement = withContext(Dispatchers.IO) {
        val url = (baseUrl + path).toHttpUrlOrNull()
            ?: throw ApiException(0, "BAD_SERVER_URL", "The server address is not valid.")

        val builder = Request.Builder().url(url).header("Accept", "application/json")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")

        val requestBody = body?.toString()?.toRequestBody(JSON_MEDIA)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(requestBody ?: EMPTY_BODY)
            "PATCH" -> builder.patch(requestBody ?: EMPTY_BODY)
            "DELETE" -> builder.delete()
            else -> throw IllegalArgumentException("Unsupported method $method")
        }

        val response = try {
            http.newCall(builder.build()).await()
        } catch (error: IOException) {
            throw ApiException(
                0,
                "NETWORK_ERROR",
                "Cannot reach the DeskLink server. Check the address and your connection."
            )
        }

        response.use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val detail = runCatching { json.decodeFromString<ErrorBody>(text) }.getOrNull()?.error
                throw ApiException(
                    status = res.code,
                    code = detail?.code ?: "REQUEST_FAILED",
                    message = detail?.message ?: fallbackMessage(res.code)
                )
            }
            if (text.isBlank()) return@withContext JsonObject(emptyMap())
            runCatching { json.parseToJsonElement(text) }.getOrElse {
                throw ApiException(502, "BAD_RESPONSE", "The server returned an unreadable response.")
            }
        }
    }

    private inline fun <reified T> decode(element: JsonElement): T {
        return try {
            json.decodeFromString<T>(element.toString())
        } catch (error: Exception) {
            throw ApiException(502, "BAD_RESPONSE", "The server returned an unexpected response.")
        }
    }

    private fun JsonElement.asObject(): JsonObject =
        this as? JsonObject ?: throw ApiException(502, "BAD_RESPONSE", "The server returned an unexpected response.")

    private fun fallbackMessage(status: Int): String = when (status) {
        401 -> "Your account session is no longer valid. Sign in again."
        403 -> "Your account does not have access to this resource."
        404 -> "That resource no longer exists."
        409 -> "The session is not in a state that allows that action."
        429 -> "Too many attempts. Wait a moment and try again."
        503 -> "The PC is offline. Start DeskLink on it and try again."
        in 500..599 -> "The DeskLink server hit an unexpected error."
        else -> "The request failed with HTTP $status."
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://10.0.2.2:8080"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_BODY = "{}".toRequestBody(JSON_MEDIA)

        fun normalizeBaseUrl(raw: String): String? {
            var value = raw.trim().trimEnd('/')
            if (value.isEmpty()) return null
            if (!value.startsWith("http://") && !value.startsWith("https://")) {
                value = "http://$value"
            }
            val url = value.toHttpUrlOrNull() ?: return null
            if (url.host.isBlank()) return null
            return url.toString().trimEnd('/')
        }

        fun webSocketUrl(baseUrl: String): String? {
            val url = baseUrl.toHttpUrlOrNull() ?: return null
            val scheme = if (url.isHttps) "wss" else "ws"
            val basePath = url.encodedPath.trimEnd('/')
            val path = if (basePath.isEmpty()) "/ws/client" else "$basePath/ws/client"
            // HttpUrl only understands http/https, so keep an HTTP form for
            // host/port parsing and swap the scheme on the resulting string.
            val httpForm = url.newBuilder()
                .scheme("http")
                .encodedPath(path)
                .query(null)
                .fragment(null)
                .build()
            return httpForm.toString().replaceFirst("http://", "$scheme://")
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response) else response.close()
        }
    })
}
