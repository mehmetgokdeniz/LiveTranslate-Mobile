package com.livetranslate.mobile.billing

import com.android.billingclient.api.ProductDetails
import com.livetranslate.mobile.domain.model.SubscriptionTier

data class BillingUiState(
    val connected: Boolean = false,
    val formattedPrice: String = "$9.99 / mo",
    val busy: Boolean = false,
    val activeTier: SubscriptionTier = SubscriptionTier.FREE,
    val remainingSeconds: Long? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

internal fun ProductDetails.extractMonthlyPrice(): String? =
    subscriptionOfferDetails
        ?.firstOrNull()
        ?.pricingPhases
        ?.pricingPhaseList
        ?.firstOrNull()
        ?.formattedPrice
