package com.livetranslate.mobile.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.livetranslate.mobile.domain.model.AppError
import com.livetranslate.mobile.network.ApiResult
import com.livetranslate.mobile.network.BillingAndSyncApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Google Play Billing Library v7 manager verifying receipts server-side before acknowledging. */
@Singleton
class BillingManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val billingApi: BillingAndSyncApi,
    ) : PurchasesUpdatedListener {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val _uiState = MutableStateFlow(BillingUiState())
        val uiState: StateFlow<BillingUiState> = _uiState.asStateFlow()

        private var billingClient: BillingClient? = null
        private var proProductDetails: ProductDetails? = null

        fun connect() {
            if (billingClient?.isReady == true) {
                queryProProduct()
                return
            }
            val pending = PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()
            val client = BillingClient.newBuilder(context).setListener(this).enablePendingPurchases(pending).build()
            billingClient = client
            client.startConnection(
                object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                            _uiState.update { it.copy(connected = true, errorMessage = null) }
                            queryProProduct()
                        } else {
                            _uiState.update { it.copy(connected = false, errorMessage = result.debugMessage) }
                        }
                    }

                    override fun onBillingServiceDisconnected() {
                        _uiState.update { it.copy(connected = false) }
                    }
                },
            )
        }

        fun launchProPurchase(activity: Activity) {
            val client = billingClient?.takeIf { it.isReady }
            val details = proProductDetails
            val offerToken = details?.subscriptionOfferDetails?.firstOrNull()?.offerToken
            if (client == null || details == null || offerToken == null) {
                _uiState.update { it.copy(errorMessage = "Google Play product not ready. Please retry.") }
                connect()
                return
            }
            val productParams =
                BillingFlowParams.ProductDetailsParams
                    .newBuilder()
                    .setProductDetails(details)
                    .setOfferToken(offerToken)
                    .build()
            val flowParams = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(productParams)).build()
            client.launchBillingFlow(activity, flowParams)
        }

        fun restorePurchases() {
            val client = billingClient ?: return
            if (!client.isReady) {
                connect()
                return
            }
            _uiState.update { it.copy(busy = true, errorMessage = null, statusMessage = null) }
            val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
            client.queryPurchasesAsync(params) { result, purchases ->
                if (result.responseCode != BillingClient.BillingResponseCode.OK || purchases.isEmpty()) {
                    _uiState.update { it.copy(busy = false, statusMessage = "No active Google Play subscriptions.") }
                } else {
                    purchases.forEach { handleVerifiedPurchase(it) }
                }
            }
        }

        override fun onPurchasesUpdated(
            result: BillingResult,
            purchases: MutableList<Purchase>?,
        ) {
            when (result.responseCode) {
                BillingClient.BillingResponseCode.OK -> purchases?.forEach { handleVerifiedPurchase(it) }
                BillingClient.BillingResponseCode.USER_CANCELED ->
                    _uiState.update { it.copy(busy = false, statusMessage = "Purchase canceled.") }

                else -> {
                    val err = result.debugMessage.ifBlank { "Billing error." }
                    _uiState.update { it.copy(busy = false, errorMessage = err) }
                }
            }
        }

        internal suspend fun verifyPurchaseTokenOnServer(
            productId: String,
            purchaseToken: String,
        ): Boolean {
            _uiState.update { it.copy(busy = true, errorMessage = null, statusMessage = null) }
            return when (val res = billingApi.verifyGooglePurchase(productId, purchaseToken)) {
                is ApiResult.Success -> {
                    val mins = res.data.remainingSeconds / 60
                    _uiState.update {
                        it.copy(
                            busy = false,
                            activeTier = res.data.subscriptionTier,
                            remainingSeconds = res.data.remainingSeconds,
                            statusMessage = "Pro activated! Remaining balance: $mins min.",
                        )
                    }
                    true
                }

                is ApiResult.Failure -> {
                    val msg = (res.error as? AppError.ServerError)?.message ?: "Unable to verify purchase."
                    _uiState.update { it.copy(busy = false, errorMessage = msg) }
                    false
                }
            }
        }

        private fun handleVerifiedPurchase(purchase: Purchase) {
            if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
            val productId = purchase.products.firstOrNull() ?: PRO_PRODUCT_ID
            scope.launch {
                val ok = verifyPurchaseTokenOnServer(productId, purchase.purchaseToken)
                if (ok && !purchase.isAcknowledged) {
                    val ack = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
                    billingClient?.acknowledgePurchase(ack) { }
                }
            }
        }

        private fun queryProProduct() {
            val product =
                QueryProductDetailsParams.Product
                    .newBuilder()
                    .setProductId(PRO_PRODUCT_ID)
                    .setProductType(BillingClient.ProductType.SUBS)
                    .build()
            val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
            billingClient?.queryProductDetailsAsync(params) { result, detailsList ->
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    val first = detailsList.firstOrNull()
                    proProductDetails = first
                    first?.extractMonthlyPrice()?.let { p ->
                        _uiState.update { it.copy(formattedPrice = "$p / mo") }
                    }
                }
            }
        }

        companion object {
            const val PRO_PRODUCT_ID: String = "livetranslate_pro_monthly"
        }
    }
