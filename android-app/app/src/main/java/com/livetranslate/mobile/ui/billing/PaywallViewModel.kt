package com.livetranslate.mobile.ui.billing

import android.app.Activity
import androidx.lifecycle.ViewModel
import com.livetranslate.mobile.billing.BillingManager
import com.livetranslate.mobile.billing.BillingUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class PaywallViewModel
    @Inject
    constructor(
        private val billingManager: BillingManager,
    ) : ViewModel() {
        val uiState: StateFlow<BillingUiState> = billingManager.uiState

        fun ensureConnected() = billingManager.connect()

        fun startUpgrade(activity: Activity) = billingManager.launchProPurchase(activity)

        fun restorePurchases() = billingManager.restorePurchases()
    }
