package com.desklink.app.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.desklink.app.AppContainer
import com.desklink.app.core.network.ApiException
import com.desklink.app.domain.model.Account
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SessionState {
    data object Loading : SessionState
    data class SignedOut(val message: String? = null) : SessionState
    data class SignedIn(val account: Account) : SessionState
}

class AppViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val preferences = container.preferences
    private val authRepository = container.authRepository

    private val _session = MutableStateFlow<SessionState>(SessionState.Loading)
    val session = _session.asStateFlow()

    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toasts = _toasts.asSharedFlow()

    init {
        bootstrap()
    }

    fun bootstrap() {
        _session.value = SessionState.Loading
        viewModelScope.launch {
            val token = preferences.accountToken()
            if (token.isNullOrBlank()) {
                _session.value = SessionState.SignedOut()
                return@launch
            }
            try {
                val result = authRepository.me(token)
                preferences.saveAccount(token, result.account)
                _session.value = SessionState.SignedIn(result.account)
            } catch (error: ApiException) {
                if (error.isAuthFailure) {
                    clearLocalAuth()
                    _session.value = SessionState.SignedOut("Your account session expired. Sign in again.")
                } else {
                    // Offline bootstrap: trust the cached identity so the device
                    // list can explain the connection problem instead of making
                    // the user sign in while the relay is unreachable.
                    val cached = preferences.account()
                    if (cached != null) {
                        _session.value = SessionState.SignedIn(cached)
                    } else {
                        _session.value = SessionState.SignedOut(error.message)
                    }
                }
            }
        }
    }

    fun onAuthenticated(token: String, account: Account) {
        preferences.saveAccount(token, account)
        _session.value = SessionState.SignedIn(account)
    }

    fun onAuthFailure(message: String) {
        clearLocalAuth()
        _session.value = SessionState.SignedOut(message)
    }

    fun signOut() {
        val token = preferences.accountToken()
        clearLocalAuth()
        _session.value = SessionState.SignedOut("Signed out.")
        if (token != null) {
            viewModelScope.launch {
                runCatching { authRepository.logout(token) }
            }
        }
    }

    fun showToast(message: String) {
        _toasts.tryEmit(message)
    }

    private fun clearLocalAuth() {
        container.sessionCoordinator.finish()
        preferences.clearSession()
        preferences.clearAccount()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    AppViewModel(container) as T
            }
    }
}
