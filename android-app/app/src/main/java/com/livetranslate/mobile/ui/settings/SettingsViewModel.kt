package com.livetranslate.mobile.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livetranslate.mobile.data.local.TokenStorage
import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.local.UserPrefsSnapshot
import com.livetranslate.mobile.domain.model.AppError
import com.livetranslate.mobile.domain.model.SubscriptionTier
import com.livetranslate.mobile.domain.policy.CustomServerUrlValidator
import com.livetranslate.mobile.domain.policy.UrlValidationResult
import com.livetranslate.mobile.network.ApiResult
import com.livetranslate.mobile.network.GatewayApi
import com.livetranslate.mobile.network.HealthProbeResult
import com.livetranslate.mobile.network.QuotaLedgerEntryDto
import com.livetranslate.mobile.sync.CloudSyncWorker
import com.livetranslate.mobile.ui.overlay.OverlayStateStore
import com.livetranslate.mobile.ui.overlay.OverlayStyleConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SelfHostedProbeUiState(
    val testing: Boolean = false,
    val probeResult: HealthProbeResult? = null,
    val errorMessage: String? = null,
    val savedSuccess: Boolean = false,
)

data class QuotaLedgerUiState(
    val loading: Boolean = false,
    val entries: List<QuotaLedgerEntryDto> = emptyList(),
    val errorMessage: String? = null,
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val prefsGateway: UserPrefsGateway,
        private val tokenStorage: TokenStorage,
        private val gatewayApi: GatewayApi,
        private val overlayStore: OverlayStateStore,
    ) : ViewModel() {
        val prefs: StateFlow<UserPrefsSnapshot> =
            prefsGateway.prefsFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), UserPrefsSnapshot())

        private val _probeState = MutableStateFlow(SelfHostedProbeUiState())
        val probeState: StateFlow<SelfHostedProbeUiState> = _probeState.asStateFlow()

        private val _ledgerState = MutableStateFlow(QuotaLedgerUiState())
        val ledgerState: StateFlow<QuotaLedgerUiState> = _ledgerState.asStateFlow()

        fun currentSelfHostedApiKey(): String = tokenStorage.getSelfHostedApiKey().orEmpty()

        fun clearSelfHostedUrl() {
            viewModelScope.launch {
                prefsGateway.setSelfHostedConfig("", allowPrivateCleartext = true)
                _probeState.value = SelfHostedProbeUiState()
            }
        }

        fun saveGeminiKeyAndUseFirebase(apiKey: String) {
            viewModelScope.launch {
                prefsGateway.setSelfHostedConfig("", allowPrivateCleartext = true)
                tokenStorage.saveSelfHostedApiKey(apiKey.trim())
                _probeState.value = SelfHostedProbeUiState(savedSuccess = true)
            }
        }

        fun saveAndTestSelfHosted(
            rawUrl: String,
            apiKey: String,
            allowPrivateCleartext: Boolean,
        ) {
            when (val validated = CustomServerUrlValidator.validate(rawUrl, allowPrivateCleartext)) {
                is UrlValidationResult.Invalid -> {
                    _probeState.value = SelfHostedProbeUiState(errorMessage = validated.reason)
                }

                is UrlValidationResult.Valid -> {
                    viewModelScope.launch {
                        prefsGateway.setSelfHostedConfig(validated.streamWsUrl, allowPrivateCleartext)
                        tokenStorage.saveSelfHostedApiKey(apiKey)
                        _probeState.value = SelfHostedProbeUiState(testing = true, savedSuccess = true)
                        when (val res = gatewayApi.probeHealth(validated.healthHttpUrl)) {
                            is ApiResult.Success ->
                                _probeState.value =
                                    SelfHostedProbeUiState(probeResult = res.data, savedSuccess = true)

                            is ApiResult.Failure -> {
                                val msg =
                                    if (res.error is AppError.ServerError) {
                                        res.error.message
                                    } else {
                                        "Could not connect to your custom server. Check URL, port, and firewall."
                                    }
                                _probeState.value = SelfHostedProbeUiState(errorMessage = msg, savedSuccess = true)
                            }
                        }
                    }
                }
            }
        }

        fun updateOverlayStyle(style: OverlayStyleConfig) {
            overlayStore.updateStyle { style }
            viewModelScope.launch { prefsGateway.updateOverlayStyle(style) }
        }

        fun loadQuotaLedger() {
            viewModelScope.launch {
                _ledgerState.update { it.copy(loading = true, errorMessage = null) }
                when (val res = gatewayApi.getQuotaLedger()) {
                    is ApiResult.Success ->
                        _ledgerState.value = QuotaLedgerUiState(entries = res.data.items)

                    is ApiResult.Failure ->
                        _ledgerState.value =
                            QuotaLedgerUiState(errorMessage = "Unable to load quota ledger right now.")
                }
            }
        }

        fun signOut(onDone: () -> Unit) {
            viewModelScope.launch {
                gatewayApi.logout()
                onDone()
            }
        }

        fun deleteAccount(onDone: () -> Unit) {
            viewModelScope.launch {
                if (gatewayApi.deleteAccount() is ApiResult.Success) {
                    onDone()
                }
            }
        }

        fun markOnboardingComplete() {
            viewModelScope.launch { prefsGateway.setOnboardingCompleted(true) }
        }

        fun setCloudSyncEnabled(
            context: Context,
            enabled: Boolean,
        ) {
            viewModelScope.launch {
                when (val res = gatewayApi.updatePreferences(cloudSyncEnabled = enabled)) {
                    is ApiResult.Success -> {
                        prefsGateway.setCloudSyncEnabled(res.data.cloudSyncEnabled)
                        if (res.data.cloudSyncEnabled && res.data.subscriptionTier == SubscriptionTier.PRO) {
                            CloudSyncWorker.enqueueImmediate(context, SubscriptionTier.PRO)
                        }
                    }

                    is ApiResult.Failure -> Unit
                }
            }
        }
    }
