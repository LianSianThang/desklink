package com.desklink.app.core.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

/**
 * The client side of the relay's `/ws/client` protocol. Reconnect, keepalive,
 * authentication timeout and terminal close codes mirror the browser client so
 * both clients behave identically against the same relay.
 */
class SessionSocket(
    private val url: String,
    private val sessionId: String,
    private val token: String,
    private val listener: Listener
) {
    interface Listener {
        fun onReady(message: JsonObject)
        fun onMessage(message: JsonObject)
        fun onFrame(bytes: ByteArray)
        fun onDisconnected()
        fun onTerminal(reason: String)
        fun onSessionEnd(status: String, message: JsonObject)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var ready = false
    @Volatile private var closed = false
    @Volatile private var terminal = false
    private var attempt = 0
    private var authTimeout: Job? = null
    private var pingJob: Job? = null
    private var reconnectJob: Job? = null

    fun connect() {
        synchronized(this) {
            if (closed || terminal) return
            if (socket != null) return

            val request = Request.Builder().url(url).build()
            val current = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (socket !== webSocket) return
                    attempt = 0
                    sendRaw(
                        buildJsonObject {
                            put("type", "auth")
                            put("sessionId", sessionId)
                            put("token", token)
                            put("protocol", 1)
                        }
                    )
                    authTimeout?.cancel()
                    authTimeout = scope.launch {
                        delay(12_000)
                        if (!ready) webSocket.close(4001, "Authentication timeout")
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (socket !== webSocket) return
                    val message = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                    handleMessage(webSocket, message)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (socket !== webSocket) return
                    if (ready) listener.onFrame(bytes.toByteArray())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    handleClosed(webSocket, code, reason)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    handleClosed(webSocket, 0, t.message ?: "connection failed")
                }
            })
            socket = current
            ready = false
        }
    }

    private fun handleMessage(webSocket: WebSocket, message: JsonObject) {
        val type = message["type"]?.jsonPrimitive?.content ?: return
        when {
            !ready && type == "auth.ok" -> {
                ready = true
                authTimeout?.cancel()
                authTimeout = null
                startPing()
                listener.onReady(message)
            }

            !ready && type == "auth.error" -> {
                terminal = true
                val text = message["message"]?.jsonPrimitive?.content
                    ?: "The session connection was rejected."
                listener.onTerminal(text)
                authTimeout?.cancel()
            }

            ready -> {
                if (type == "session-state") {
                    val status = message["status"]?.jsonPrimitive?.content
                    if (status == "ended" || status == "denied") {
                        terminal = true
                        listener.onSessionEnd(status, message)
                        return
                    }
                }
                listener.onMessage(message)
            }
        }
    }

    private fun startPing() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive) {
                delay(20_000)
                sendRaw(buildJsonObject {
                    put("type", "ping")
                    put("t", System.currentTimeMillis())
                })
            }
        }
    }

    fun send(payload: JsonObject): Boolean {
        if (!ready) return false
        return sendRaw(payload)
    }

    fun sendInput(input: JsonObject): Boolean = send(
        buildJsonObject {
            put("type", "input")
            put("input", input)
        }
    )

    fun sendControl(control: JsonObject): Boolean = send(
        buildJsonObject {
            put("type", "control")
            put("control", control)
        }
    )

    private fun sendRaw(payload: JsonObject): Boolean {
        val current = socket ?: return false
        return runCatching { current.send(payload.toString()) }.getOrDefault(false)
    }

    private fun handleClosed(webSocket: WebSocket, code: Int, reason: String) {
        synchronized(this) {
            if (socket !== webSocket) return
            socket = null
            val wasReady = ready
            ready = false
            authTimeout?.cancel()
            pingJob?.cancel()
            authTimeout = null
            pingJob = null

            if (closed) return

            if (terminal || code == 4000 || code == 4003 || code == 4004) {
                terminal = true
                if (code == 4004 || reason.isNotBlank()) {
                    listener.onTerminal(reason.ifBlank { "The session connection was closed." })
                }
                return
            }

            if (wasReady) listener.onDisconnected()
            scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        if (closed || terminal || reconnectJob != null) return
        attempt += 1
        val wait = minOf(8_000L, 400L * (1 shl minOf(attempt, 4)))
        reconnectJob = scope.launch {
            delay(wait)
            reconnectJob = null
            connect()
        }
    }

    fun close() {
        synchronized(this) {
            closed = true
            ready = false
            authTimeout?.cancel()
            pingJob?.cancel()
            reconnectJob?.cancel()
            authTimeout = null
            pingJob = null
            reconnectJob = null
            val current = socket
            socket = null
            runCatching { current?.close(1000, "Client disconnected") }
        }
    }
}
