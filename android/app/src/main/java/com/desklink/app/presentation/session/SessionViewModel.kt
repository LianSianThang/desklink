package com.desklink.app.presentation.session

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.desklink.app.AppContainer
import com.desklink.app.core.network.ApiClient
import com.desklink.app.core.network.ApiException
import com.desklink.app.core.network.FrameParser
import com.desklink.app.core.network.SessionSocket
import com.desklink.app.domain.model.DisplayInfo
import com.desklink.app.domain.model.QualityPreset
import com.desklink.app.domain.model.RemoteApp
import com.desklink.app.domain.model.SessionGrant
import com.desklink.app.domain.model.SessionStatus
import com.desklink.app.domain.model.StreamStats
import com.desklink.app.domain.model.SystemAction
import com.desklink.app.domain.model.VirtualKeys
import com.desklink.app.domain.model.formatAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Instant
import kotlin.math.roundToInt

enum class SessionPhase { CONNECTING, PENDING, ACTIVE, RECONNECTING, ENDED }

data class SessionUiState(
    val grant: SessionGrant,
    val phase: SessionPhase = SessionPhase.CONNECTING,
    val deviceName: String = grant.agentName,
    val addressLabel: String = grant.formattedAddress,
    val detailLine: String = "Starting secure session…",
    val frame: ImageBitmap? = null,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val cursor: Offset? = null,
    val stats: StreamStats = StreamStats(),
    val apps: List<RemoteApp> = emptyList(),
    val displays: List<DisplayInfo> = emptyList(),
    val monitorIndex: Int = 0,
    val quality: QualityPreset = QualityPreset.BALANCED,
    val appsLoading: Boolean = false,
    val launchingAppId: String? = null,
    val pendingExpiresAt: Long? = null,
    val now: Long = System.currentTimeMillis(),
    val activeModifiers: Set<Int> = emptySet(),
    val endedTitle: String? = null,
    val endedBody: String? = null,
    val showGestureTip: Boolean = false
) {
    val pendingRemainingMs: Long
        get() = ((pendingExpiresAt ?: 0L) - now).coerceAtLeast(0L)
}

sealed interface SessionEvent {
    data class Toast(val message: String) : SessionEvent
    data class Exit(val message: String?) : SessionEvent
    data class AuthExpired(val message: String) : SessionEvent
    data object AppsSheetClose : SessionEvent
}

class SessionViewModel(private val container: AppContainer) : ViewModel() {

    private val preferences = container.preferences
    private val sessionRepository = container.sessionRepository

    private val initialGrant: SessionGrant? = container.sessionCoordinator.grant

    private val _state = MutableStateFlow(
        SessionUiState(
            grant = initialGrant ?: SessionGrant("", "", "", "DeskLink PC", "", "", SessionStatus.ENDED, null),
            deviceName = initialGrant?.agentName ?: "DeskLink PC",
            addressLabel = initialGrant?.formattedAddress ?: "",
            quality = QualityPreset.fromKey(preferences.quality),
            phase = when (initialGrant?.status) {
                SessionStatus.PENDING -> SessionPhase.PENDING
                else -> SessionPhase.CONNECTING
            },
            pendingExpiresAt = initialGrant?.expiresAt,
            showGestureTip = !preferences.hasSeenGestureTip
        )
    )
    val state = _state.asStateFlow()

    private val _events = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private val frameChannel = Channel<ByteArray>(Channel.CONFLATED)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var socket: SessionSocket? = null
    private var pendingWatcher: Job? = null
    private var pendingTicker: Job? = null
    private var exitMessage: String? = null
    private var exited = false
    private var lastInputErrorAt = 0L

    init {
        if (initialGrant == null) {
            _state.update {
                it.copy(
                    phase = SessionPhase.ENDED,
                    endedTitle = "Session unavailable",
                    endedBody = "This session grant is no longer in memory. Return to your devices and connect again."
                )
            }
        } else {
            startFramePipeline()
            if (initialGrant.status == SessionStatus.PENDING) {
                startPendingTicker()
                startPendingWatcher()
            }
            openSocket()
        }
    }

    /* ------------------------------------------------------------------ */
    /* Streaming                                                           */
    /* ------------------------------------------------------------------ */

    private fun startFramePipeline() {
        viewModelScope.launch(Dispatchers.Default) {
            for (bytes in frameChannel) {
                val parsed = FrameParser.parse(bytes) ?: continue
                val image = FrameParser.decode(bytes, parsed) ?: continue
                val cursor = if (parsed.cursorX != null && parsed.cursorY != null) {
                    Offset(
                        parsed.cursorX!!.coerceIn(0f, 1f),
                        parsed.cursorY!!.coerceIn(0f, 1f)
                    )
                } else {
                    null
                }
                _state.update { current ->
                    current.copy(
                        frame = image,
                        frameWidth = image.width,
                        frameHeight = image.height,
                        cursor = cursor ?: current.cursor,
                        stats = StreamStats(
                            width = if (current.stats.width > 0) current.stats.width else parsed.width,
                            height = if (current.stats.height > 0) current.stats.height else parsed.height,
                            fps = if (parsed.fps > 0) parsed.fps else current.stats.fps,
                            kbps = current.stats.kbps
                        ),
                        phase = when (current.phase) {
                            SessionPhase.CONNECTING,
                            SessionPhase.RECONNECTING -> SessionPhase.ACTIVE
                            else -> current.phase
                        },
                        detailLine = if (current.phase == SessionPhase.PENDING) {
                            current.detailLine
                        } else {
                            "Live session"
                        }
                    )
                }
            }
        }
    }

    private fun openSocket() {
        val grant = initialGrant ?: return
        val url = ApiClient.webSocketUrl(preferences.serverUrl)
        if (url == null) {
            finish(
                title = "Can't open the session",
                body = "The relay address is invalid. Check it on the sign-in screen.",
                message = "The relay address is invalid."
            )
            return
        }

        val created = SessionSocket(
            url = url,
            sessionId = grant.sessionId,
            token = grant.token,
            listener = object : SessionSocket.Listener {
                override fun onReady(message: JsonObject) {
                    viewModelScope.launch { handleReady(message) }
                }

                override fun onMessage(message: JsonObject) {
                    viewModelScope.launch { handleServerMessage(message) }
                }

                override fun onFrame(bytes: ByteArray) {
                    frameChannel.trySend(bytes)
                }

                override fun onDisconnected() {
                    viewModelScope.launch { handleDisconnected() }
                }

                override fun onTerminal(reason: String) {
                    viewModelScope.launch {
                        finish(
                            title = "Connection closed",
                            body = reason.ifBlank { "The relay closed the session connection." },
                            message = reason.ifBlank { "The session connection was closed." }
                        )
                    }
                }

                override fun onSessionEnd(status: String, message: JsonObject) {
                    viewModelScope.launch { handleSessionEnd(status, message) }
                }
            }
        )
        socket = created
        created.connect()
    }

    private fun handleReady(message: JsonObject) {
        val session = message["session"]?.asObject()
        val agent = message["agent"]?.asObject()
        val status = session?.string("status")

        val deviceName = agent?.string("name")
            ?.takeIf { it.isNotBlank() }
            ?: _state.value.deviceName
        val displays = parseDisplays(agent)
        val apps = parseApps(agent)
        val address = agent?.string("address") ?: _state.value.grant.address

        _state.update {
            it.copy(
                deviceName = deviceName,
                addressLabel = formatAddress(address),
                displays = displays,
                apps = apps,
                monitorIndex = it.monitorIndex.coerceIn(0, (displays.size - 1).coerceAtLeast(0))
            )
        }

        val updatedGrant = _state.value.grant.copy(
            status = SessionStatus.fromWire(status),
            agentName = deviceName
        )
        container.sessionCoordinator.begin(updatedGrant)
        preferences.saveSession(updatedGrant)
        _state.update { it.copy(grant = updatedGrant) }

        when (status) {
            "active" -> activate()
            "pending" -> {
                enterPending()
                startPendingWatcher()
            }
            "ended", "denied" -> finish(
                title = if (status == "denied") "Connection declined" else "Session ended",
                body = session?.string("reason") ?: "The remote session has ended.",
                message = session?.string("reason") ?: "The remote session ended."
            )
        }
    }

    private fun handleServerMessage(message: JsonObject) {
        when (message.string("type")) {
            "session-state" -> {
                when (message.string("status")) {
                    "active" -> activate()
                    "pending" -> {
                        enterPending()
                        startPendingWatcher()
                    }
                }
            }

            "stats" -> {
                val current = _state.value.stats
                _state.update {
                    it.copy(
                        stats = current.copy(
                            width = message.int("width")?.takeIf { value -> value > 0 } ?: current.width,
                            height = message.int("height")?.takeIf { value -> value > 0 } ?: current.height,
                            fps = message.double("fps")?.takeIf { value -> value > 0 } ?: current.fps,
                            kbps = message.double("kbps") ?: current.kbps
                        )
                    )
                }
            }

            "notice", "error" -> {
                val text = message.string("message") ?: return
                toast(text, force = message.string("type") == "error")
            }

            "input-error" -> {
                val now = System.currentTimeMillis()
                if (now - lastInputErrorAt > 2500) {
                    lastInputErrorAt = now
                    toast(message.string("message") ?: "The PC rejected an input event.", force = true)
                }
            }

            "apps" -> {
                val apps = parseApps(message)
                if (apps.isNotEmpty()) _state.update { it.copy(apps = apps) }
            }

            "displays" -> {
                val displays = parseDisplays(message)
                if (displays.isNotEmpty()) _state.update { it.copy(displays = displays) }
            }
        }
    }

    private fun activate() {
        pendingWatcher?.cancel()
        pendingWatcher = null
        val current = _state.value
        if (current.phase != SessionPhase.ACTIVE) {
            _state.update {
                it.copy(
                    phase = SessionPhase.ACTIVE,
                    detailLine = if (it.frame == null) "Establishing video…" else "Live session"
                )
            }
        }
        if (current.phase != SessionPhase.ACTIVE) {
            applyQuality()
        }
    }

    private fun enterPending() {
        _state.update {
            it.copy(
                phase = SessionPhase.PENDING,
                detailLine = "Waiting for approval on the PC…",
                pendingExpiresAt = it.pendingExpiresAt ?: (System.currentTimeMillis() + 60_000)
            )
        }
        startPendingTicker()
    }

    private fun handleDisconnected() {
        val current = _state.value
        if (current.phase == SessionPhase.ENDED) return
        if (current.phase == SessionPhase.PENDING) {
            _state.update { it.copy(detailLine = "Reconnecting to the relay…") }
            return
        }
        _state.update {
            it.copy(
                phase = SessionPhase.RECONNECTING,
                detailLine = "Connection lost. Reconnecting…"
            )
        }
    }

    private fun handleSessionEnd(status: String, message: JsonObject) {
        val reason = message["session"]?.asObject()?.string("reason")
            ?: message.string("reason")
        val denied = status == "denied"
        finish(
            title = if (denied) "Connection declined" else "Session ended",
            body = reason ?: if (denied) {
                "The PC declined this connection request."
            } else {
                "The remote session ended."
            },
            message = reason ?: if (denied) "The PC declined the connection." else "The remote session ended."
        )
    }

    /* ------------------------------------------------------------------ */
    /* Approval polling                                                    */
    /* ------------------------------------------------------------------ */

    private fun startPendingTicker() {
        if (pendingTicker?.isActive == true) return
        pendingTicker = viewModelScope.launch {
            while (isActive) {
                delay(1000)
                val current = _state.value
                if (current.phase != SessionPhase.PENDING) break
                val now = System.currentTimeMillis()
                _state.update { it.copy(now = now) }
                val expires = current.pendingExpiresAt
                if (expires != null && now > expires + 2000) {
                    finish(
                        title = "Approval expired",
                        body = "The PC didn't answer the request in time. Try connecting again.",
                        message = "Connection request expired."
                    )
                    break
                }
            }
        }
    }

    private fun startPendingWatcher() {
        if (pendingWatcher?.isActive == true) return
        pendingWatcher = viewModelScope.launch {
            while (isActive && _state.value.phase == SessionPhase.PENDING) {
                delay(4000)
                if (_state.value.phase != SessionPhase.PENDING) break
                try {
                    val info = sessionRepository.getSession(_state.value.grant)
                    when (info.status) {
                        SessionStatus.ACTIVE -> {
                            val grant = _state.value.grant.copy(
                                status = SessionStatus.ACTIVE,
                                agentName = info.agentName ?: _state.value.deviceName
                            )
                            container.sessionCoordinator.begin(grant)
                            preferences.saveSession(grant)
                            _state.update { it.copy(grant = grant) }
                            activate()
                        }
                        SessionStatus.PENDING -> Unit
                        else -> finish(
                            title = if (info.status == SessionStatus.DENIED) "Connection declined" else "Session ended",
                            body = info.reason ?: "The connection request is no longer active.",
                            message = info.reason ?: "The connection request is no longer active."
                        )
                    }
                } catch (error: ApiException) {
                    if (error.isAuthFailure) {
                        authExpired("Your account session expired. Sign in again.")
                        break
                    }
                } catch (_: Exception) {
                    // Keep waiting; the WebSocket may still deliver approval.
                }
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /* Controls                                                            */
    /* ------------------------------------------------------------------ */

    fun setQuality(preset: QualityPreset) {
        preferences.quality = preset.key
        _state.update { it.copy(quality = preset) }
        applyQuality()
    }

    private fun applyQuality() {
        val preset = _state.value.quality
        socket?.sendControl(
            buildJsonObject {
                put("action", "quality")
                put("fps", preset.fps)
                put("width", preset.width)
                put("quality", preset.quality)
            }
        )
    }

    fun setMonitor(index: Int) {
        val displays = _state.value.displays
        if (index !in displays.indices) return
        _state.update { it.copy(monitorIndex = index) }
        socket?.sendControl(
            buildJsonObject {
                put("action", "monitor")
                put("index", index)
            }
        )
    }

    fun loadApps() {
        if (_state.value.phase != SessionPhase.ACTIVE || _state.value.appsLoading) return
        _state.update { it.copy(appsLoading = true) }
        viewModelScope.launch {
            try {
                val apps = sessionRepository.apps(_state.value.grant)
                _state.update { it.copy(apps = apps, appsLoading = false) }
            } catch (error: ApiException) {
                if (error.isAuthFailure) {
                    authExpired("Your account session expired. Sign in again.")
                } else {
                    toast(error.message, force = true)
                }
                _state.update { it.copy(appsLoading = false) }
            } catch (error: Exception) {
                toast(error.message ?: "Could not load the app list.", force = true)
                _state.update { it.copy(appsLoading = false) }
            }
        }
    }

    fun launchApp(app: RemoteApp) {
        if (_state.value.launchingAppId != null) return
        _state.update { it.copy(launchingAppId = app.id) }
        viewModelScope.launch {
            try {
                sessionRepository.launchApp(_state.value.grant, app.id)
                _events.emit(SessionEvent.Toast("Opening ${app.name} on the PC…"))
                _events.emit(SessionEvent.AppsSheetClose)
            } catch (error: ApiException) {
                if (error.isAuthFailure) {
                    authExpired("Your account session expired. Sign in again.")
                } else {
                    _events.emit(SessionEvent.Toast(error.message))
                }
            } catch (error: Exception) {
                _events.emit(SessionEvent.Toast(error.message ?: "Could not open ${app.name}."))
            } finally {
                _state.update { it.copy(launchingAppId = null) }
            }
        }
    }

    fun performSystem(action: SystemAction) {
        viewModelScope.launch {
            try {
                sessionRepository.sendSystem(_state.value.grant, action)
                val message = when (action) {
                    SystemAction.LOCK -> "Locking Windows…"
                    SystemAction.SLEEP -> "Putting the PC to sleep…"
                    SystemAction.RESTART -> "Restart scheduled in 30 seconds."
                    SystemAction.SHUTDOWN -> "Shutdown scheduled in 30 seconds."
                    SystemAction.LOGOFF -> "Signing out of Windows…"
                    SystemAction.CANCEL_SHUTDOWN -> "Pending shutdown or restart cancelled."
                }
                _events.emit(SessionEvent.Toast(message))
            } catch (error: ApiException) {
                if (error.isAuthFailure) {
                    authExpired("Your account session expired. Sign in again.")
                } else {
                    _events.emit(SessionEvent.Toast(error.message))
                }
            } catch (error: Exception) {
                _events.emit(SessionEvent.Toast(error.message ?: "The power command failed."))
            }
        }
    }

    fun toggleModifier(vk: Int) {
        _state.update {
            val modifiers = it.activeModifiers.toMutableSet()
            if (!modifiers.add(vk)) modifiers.remove(vk)
            it.copy(activeModifiers = modifiers)
        }
    }

    fun clearModifiers() = _state.update { it.copy(activeModifiers = emptySet()) }

    fun pressKey(vk: Int) {
        val modifiers = _state.value.activeModifiers.toList().sorted()
        if (modifiers.isEmpty()) {
            sendInput(
                buildJsonObject {
                    put("type", "key.press")
                    put("vk", vk)
                }
            )
        } else {
            sendInput(
                buildJsonObject {
                    put("type", "hotkey")
                    putJsonArray("vks") {
                        modifiers.forEach { add(JsonPrimitive(it)) }
                        add(JsonPrimitive(vk))
                    }
                }
            )
            clearModifiers()
        }
    }

    fun sendText(text: String) {
        if (text.isEmpty()) return
        text.chunked(4000).forEach { chunk ->
            sendInput(
                buildJsonObject {
                    put("type", "text")
                    put("text", chunk)
                }
            )
        }
    }

    fun backspace(times: Int = 1) {
        repeat(times.coerceIn(1, 200)) {
            sendInput(
                buildJsonObject {
                    put("type", "key.press")
                    put("vk", VirtualKeys.BACKSPACE)
                }
            )
        }
    }

    fun tap(x: Float, y: Float, button: String = "left") {
        sendInput(
            buildJsonObject {
                put("type", "mouse.click")
                put("x", normalized(x))
                put("y", normalized(y))
                put("button", button)
            }
        )
    }

    fun mouseMove(x: Float, y: Float) {
        sendInput(
            buildJsonObject {
                put("type", "mouse.move")
                put("x", normalized(x))
                put("y", normalized(y))
            }
        )
    }

    fun mouseDown(x: Float, y: Float, button: String = "left") {
        sendInput(
            buildJsonObject {
                put("type", "mouse.down")
                put("x", normalized(x))
                put("y", normalized(y))
                put("button", button)
            }
        )
    }

    fun mouseUp(x: Float, y: Float, button: String = "left") {
        sendInput(
            buildJsonObject {
                put("type", "mouse.up")
                put("x", normalized(x))
                put("y", normalized(y))
                put("button", button)
            }
        )
    }

    fun scroll(x: Float, y: Float, delta: Int, horizontal: Boolean = false) {
        if (delta == 0) return
        sendInput(
            buildJsonObject {
                put("type", "mouse.scroll")
                put("x", normalized(x))
                put("y", normalized(y))
                put("delta", delta.coerceIn(-10, 10))
                put("horizontal", horizontal)
            }
        )
    }

    fun releaseAllKeys() {
        socket?.sendControl(buildJsonObject { put("action", "release-all") })
        clearModifiers()
        toast("Released all keys and mouse buttons.", force = true)
    }

    fun dismissGestureTip() {
        if (!_state.value.showGestureTip) return
        preferences.hasSeenGestureTip = true
        _state.update { it.copy(showGestureTip = false) }
    }

    fun requestExit() {
        if (_state.value.phase == SessionPhase.ENDED) {
            exitToDevices()
        } else {
            disconnectNow()
        }
    }

    fun disconnectNow() {
        val grant = _state.value.grant
        val message = "Disconnected from ${_state.value.deviceName}."
        endLocal(message)
        _state.update {
            it.copy(
                phase = SessionPhase.ENDED,
                endedTitle = "Session ended",
                endedBody = message,
                showGestureTip = false
            )
        }
        cleanupScope.launch {
            runCatching { container.deviceRepository.endSession(grant) }
        }
        exitToDevices()
    }

    fun exitToDevices() {
        if (exited) return
        exited = true
        _events.tryEmit(SessionEvent.Exit(exitMessage))
    }

    private fun finish(title: String, body: String, message: String?) {
        if (_state.value.phase == SessionPhase.ENDED) return
        endLocal(message)
        _state.update {
            it.copy(
                phase = SessionPhase.ENDED,
                endedTitle = title,
                endedBody = body,
                detailLine = "Session ended",
                showGestureTip = false
            )
        }
    }

    private fun endLocal(message: String?) {
        exitMessage = message
        socket?.close()
        socket = null
        pendingWatcher?.cancel()
        pendingWatcher = null
        pendingTicker?.cancel()
        pendingTicker = null
        preferences.clearSession()
        container.sessionCoordinator.finish(message)
    }

    private fun authExpired(message: String) {
        endLocal(message)
        _state.update {
            it.copy(
                phase = SessionPhase.ENDED,
                endedTitle = "Account session expired",
                endedBody = message,
                showGestureTip = false
            )
        }
        _events.tryEmit(SessionEvent.AuthExpired(message))
    }

    private fun toast(message: String, force: Boolean = false) {
        _events.tryEmit(SessionEvent.Toast(message))
    }

    private fun sendInput(input: JsonObject) {
        if (_state.value.phase != SessionPhase.ACTIVE) return
        socket?.sendInput(input)
    }

    private fun normalized(value: Float): Float =
        (value.coerceIn(0f, 1f) * 10_000f).roundToInt() / 10_000f

    /* ------------------------------------------------------------------ */
    /* Parsing helpers                                                     */
    /* ------------------------------------------------------------------ */

    private fun parseApps(container: JsonObject?): List<RemoteApp> {
        val array = container?.get("apps") as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.string("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            RemoteApp(
                id = id,
                name = obj.string("name") ?: id,
                category = obj.string("category") ?: "Apps"
            )
        }
    }

    private fun parseDisplays(container: JsonObject?): List<DisplayInfo> {
        val array = container?.get("displays") as? JsonArray ?: return emptyList()
        return array.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            DisplayInfo(
                index = obj.int("index") ?: index,
                width = obj.int("width") ?: 0,
                height = obj.int("height") ?: 0,
                primary = obj.boolean("primary") ?: false,
                label = obj.string("label") ?: "Display ${index + 1}"
            )
        }
    }

    private fun JsonElement.asObject(): JsonObject? = this as? JsonObject

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

    private fun JsonObject.boolean(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    override fun onCleared() {
        super.onCleared()
        if (_state.value.phase != SessionPhase.ENDED) {
            endLocal("Disconnected from ${_state.value.deviceName}.")
        }
        socket?.close()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SessionViewModel(container) as T
            }
    }
}
