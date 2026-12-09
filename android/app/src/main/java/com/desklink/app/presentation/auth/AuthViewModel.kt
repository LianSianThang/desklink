package com.desklink.app.presentation.auth

import android.util.Patterns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.desklink.app.AppContainer
import com.desklink.app.core.network.ApiClient
import com.desklink.app.core.network.ApiException
import com.desklink.app.domain.model.AuthResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthMode { SIGN_IN, CREATE }

data class AuthUiState(
    val mode: AuthMode = AuthMode.SIGN_IN,
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val serverUrl: String = ApiClient.DEFAULT_BASE_URL,
    val serverExpanded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val serverError: String? = null
) {
    val isCreating: Boolean get() = mode == AuthMode.CREATE
}

sealed interface AuthEvent {
    data class Success(val result: AuthResult, val created: Boolean) : AuthEvent
}

class AuthViewModel(private val container: AppContainer) : ViewModel() {

    private val preferences = container.preferences
    private val authRepository = container.authRepository

    private val _state = MutableStateFlow(
        AuthUiState(serverUrl = preferences.serverUrl)
    )
    val state = _state.asStateFlow()

    private val _events = MutableSharedFlow<AuthEvent>(extraBufferCapacity = 1)
    val events = _events.asSharedFlow()

    fun setName(value: String) = _state.update { it.copy(name = value.take(60)) }

    fun setEmail(value: String) = _state.update {
        it.copy(email = value.trimStart().take(120), emailError = null, error = null)
    }

    fun setPassword(value: String) = _state.update {
        it.copy(password = value.take(128), passwordError = null, error = null)
    }

    fun setServerUrl(value: String) = _state.update {
        it.copy(serverUrl = value.take(200), serverError = null, error = null)
    }

    fun toggleServer() = _state.update { it.copy(serverExpanded = !it.serverExpanded) }

    fun switchMode() {
        _state.update {
            it.copy(
                mode = if (it.mode == AuthMode.SIGN_IN) AuthMode.CREATE else AuthMode.SIGN_IN,
                error = null,
                emailError = null,
                passwordError = null,
                serverError = null
            )
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun submit() {
        val current = _state.value
        if (current.loading) return

        val email = current.email.trim()
        val password = current.password
        var emailError: String? = null
        var passwordError: String? = null
        var serverError: String? = null

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            emailError = "Enter a valid email address."
        }
        if (password.length < 8) {
            passwordError = "Use at least 8 characters."
        } else if (password.length > 128) {
            passwordError = "Passwords are limited to 128 characters."
        }
        val server = ApiClient.normalizeBaseUrl(current.serverUrl)
        if (server == null) {
            serverError = "Enter a valid HTTP or HTTPS address."
        }

        if (emailError != null || passwordError != null || serverError != null) {
            _state.update {
                it.copy(emailError = emailError, passwordError = passwordError, serverError = serverError)
            }
            return
        }

        _state.update {
            it.copy(
                loading = true,
                error = null,
                emailError = null,
                passwordError = null,
                serverError = null
            )
        }

        viewModelScope.launch {
            try {
                container.api.setBaseUrl(server!!)
                val created = current.mode == AuthMode.CREATE
                val result = if (created) {
                    authRepository.register(
                        email = email,
                        password = password,
                        name = current.name.trim().ifBlank { null }
                    )
                } else {
                    authRepository.login(email, password)
                }
                preferences.serverUrl = server
                _state.update { it.copy(loading = false) }
                _events.emit(AuthEvent.Success(result, created))
            } catch (error: ApiException) {
                val message = when (error.code) {
                    "INVALID_CREDENTIALS" -> "That email and password don't match an account."
                    "EMAIL_TAKEN" -> "An account with that email already exists. Sign in instead."
                    "NETWORK_ERROR" -> "Can't reach this relay. Check the address, Wi-Fi, and that the server is running."
                    else -> error.message
                }
                _state.update { it.copy(loading = false, error = message) }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        error = error.message ?: "Something went wrong. Try again."
                    )
                }
            }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    AuthViewModel(container) as T
            }
    }
}
