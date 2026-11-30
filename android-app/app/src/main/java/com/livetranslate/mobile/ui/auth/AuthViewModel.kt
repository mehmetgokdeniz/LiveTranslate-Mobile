package com.livetranslate.mobile.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livetranslate.mobile.data.local.TokenStorage
import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.domain.model.AppError
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.network.ApiResult
import com.livetranslate.mobile.network.GatewayApi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthUiState(
    val loading: Boolean = false,
    val errorMessage: String? = null,
    val authenticated: Boolean = false,
)

@HiltViewModel
class AuthViewModel
    @Inject
    constructor(
        private val gatewayApi: GatewayApi,
        private val tokenStorage: TokenStorage,
        private val prefsGateway: UserPrefsGateway,
    ) : ViewModel() {
        private val _state = MutableStateFlow(AuthUiState())
        val state: StateFlow<AuthUiState> = _state.asStateFlow()

        fun loginWithEmail(
            email: String,
            password: String,
        ) {
            if (email.isBlank() || password.isBlank()) {
                _state.update { it.copy(errorMessage = "Enter both email and password.") }
                return
            }
            viewModelScope.launch {
                _state.update { it.copy(loading = true, errorMessage = null) }
                handleAuthResult(gatewayApi.login(email.trim(), password))
            }
        }

        fun registerWithEmail(
            email: String,
            password: String,
            displayName: String,
        ) {
            if (email.isBlank() || password.length < 10 || displayName.isBlank()) {
                _state.update {
                    it.copy(errorMessage = "Display name, valid email, and >= 10-char password are required.")
                }
                return
            }
            viewModelScope.launch {
                _state.update { it.copy(loading = true, errorMessage = null) }
                handleAuthResult(gatewayApi.register(email.trim(), password, displayName.trim()))
            }
        }

        fun signInWithGoogleIdToken(googleIdToken: String) {
            viewModelScope.launch {
                _state.update { it.copy(loading = true, errorMessage = null) }
                handleAuthResult(gatewayApi.googleSignIn(googleIdToken))
            }
        }

        fun switchToSelfHosted(onDone: () -> Unit) {
            viewModelScope.launch {
                prefsGateway.setConnectionMode(ConnectionMode.SELF_HOSTED)
                onDone()
            }
        }

        private fun handleAuthResult(result: ApiResult<com.livetranslate.mobile.network.AuthTokensDto>) {
            when (result) {
                is ApiResult.Success -> {
                    tokenStorage.saveCloudTokens(result.data.accessToken, result.data.refreshToken)
                    _state.update { it.copy(loading = false, authenticated = true, errorMessage = null) }
                }

                is ApiResult.Failure -> {
                    val msg =
                        when (val err = result.error) {
                            is AppError.ServerError -> err.message
                            AppError.NetworkUnavailable -> "Network unavailable. Check your internet connection."
                            else -> "Authentication failed. Please try again."
                        }
                    _state.update { it.copy(loading = false, errorMessage = msg) }
                }
            }
        }
    }
