package com.desklink.app.presentation.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.desklink.app.AppContainer
import com.desklink.app.core.network.ApiException
import com.desklink.app.domain.model.Account
import com.desklink.app.domain.model.Device
import com.desklink.app.domain.model.SessionStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant

data class DevicesUiState(
    val account: Account? = null,
    val devices: List<Device> = emptyList(),
    val clientName: String = "",
    val serverUrl: String = "",
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val connectingDeviceId: String? = null
) {
    val onlineCount: Int get() = devices.count { it.online }
}

sealed interface DevicesEvent {
    data object OpenSession : DevicesEvent
    data class AuthExpired(val message: String) : DevicesEvent
    data class Message(val text: String) : DevicesEvent
}

class DevicesViewModel(private val container: AppContainer) : ViewModel() {

    private val preferences = container.preferences
    private val repository = container.deviceRepository
    private val sessionRepository = container.sessionRepository

    private val _state = MutableStateFlow(
        DevicesUiState(
            account = preferences.account(),
            clientName = preferences.clientName,
            serverUrl = preferences.serverUrl
        )
    )
    val state = _state.asStateFlow()

    private val _events = Channel<DevicesEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var restored = false

    init {
        refresh(showSpinner = true)
        viewModelScope.launch { restoreSession() }
        viewModelScope.launch {
            while (isActive) {
                delay(15_000)
                if (_state.value.connectingDeviceId == null) refresh(showSpinner = false)
            }
        }
    }

    fun refresh(showSpinner: Boolean = false) {
        val token = preferences.accountToken() ?: run {
            _events.trySend(DevicesEvent.AuthExpired("Sign in to load your devices."))
            return
        }
        if (_state.value.refreshing) return

        _state.update {
            it.copy(
                loading = showSpinner && it.devices.isEmpty(),
                refreshing = true,
                account = it.account ?: preferences.account()
            )
        }

        viewModelScope.launch {
            try {
                val devices = repository.devices(token)
                _state.update {
                    it.copy(
                        devices = devices,
                        loading = false,
                        refreshing = false,
                        error = null,
                        account = it.account ?: preferences.account()
                    )
                }
            } catch (error: ApiException) {
                if (error.isAuthFailure) {
                    _events.trySend(DevicesEvent.AuthExpired("Your account session expired. Sign in again."))
                    return@launch
                }
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        error = error.message
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        error = error.message ?: "Could not load your devices."
                    )
                }
            }
        }
    }

    fun connect(device: Device) {
        if (_state.value.connectingDeviceId != null) return
        val token = preferences.accountToken()
        if (token.isNullOrBlank()) {
            _events.trySend(DevicesEvent.AuthExpired("Sign in to connect to your PC."))
            return
        }
        if (!device.online) {
            _events.trySend(DevicesEvent.Message("${device.name} is offline. Start DeskLink on the PC."))
            return
        }

        _state.update { it.copy(connectingDeviceId = device.id, error = null) }
        viewModelScope.launch {
            try {
                val grant = repository.createSession(
                    accountToken = token,
                    deviceId = device.id,
                    clientName = preferences.clientName
                )
                container.sessionCoordinator.begin(grant)
                preferences.saveSession(grant)
                _state.update { it.copy(connectingDeviceId = null) }
                _events.send(DevicesEvent.OpenSession)
            } catch (error: ApiException) {
                if (error.isAuthFailure) {
                    _events.send(DevicesEvent.AuthExpired("Your account session expired. Sign in again."))
                    return@launch
                }
                val message = if (error.code == "AGENT_OFFLINE") {
                    "${device.name} is offline. Start DeskLink on the PC."
                } else {
                    error.message
                }
                _state.update { it.copy(connectingDeviceId = null) }
                _events.send(DevicesEvent.Message(message))
            } catch (error: Exception) {
                _state.update { it.copy(connectingDeviceId = null) }
                _events.send(DevicesEvent.Message(error.message ?: "Could not start the session."))
            }
        }
    }

    fun setClientName(value: String) {
        _state.update { it.copy(clientName = value.take(40)) }
        if (value.isNotBlank()) preferences.clientName = value
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private suspend fun restoreSession() {
        if (restored) return
        restored = true
        val saved = preferences.session() ?: return
        val expiresAt = saved.expiresAt
        if (expiresAt != null && expiresAt < Instant.now().toEpochMilli() - 30_000) {
            preferences.clearSession()
            return
        }
        try {
            val info = sessionRepository.getSession(saved)
            if (info.status == SessionStatus.ACTIVE || info.status == SessionStatus.PENDING) {
                val grant = saved.copy(
                    status = info.status,
                    agentName = info.agentName ?: saved.agentName
                )
                container.sessionCoordinator.begin(grant)
                // Let the device list paint first, then resume in place.
                delay(280)
                _events.send(DevicesEvent.OpenSession)
            } else {
                preferences.clearSession()
            }
        } catch (error: ApiException) {
            if (error.status == 404 || error.isAuthFailure) {
                preferences.clearSession()
            }
        } catch (_: Exception) {
            // Keep the grant for the next attempt; the relay may simply be down.
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DevicesViewModel(container) as T
            }
    }
}
