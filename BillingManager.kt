package com.truesafety.app.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SubscriptionState(
    val isPremiumActive: Boolean = false,
    val activeProductId: String? = null,
    val billingAvailable: Boolean = false,
    val statusMessage: String = "Checking Google Play Billing..."
)

class BillingManager(context: Context) : PurchasesUpdatedListener {

    companion object {
        const val SKU_MONTHLY = "truesafety_premium_monthly"
        const val SKU_ANNUAL = "truesafety_premium_annual"
    }

    private val _state = MutableStateFlow(SubscriptionState())
    val state: StateFlow<SubscriptionState> = _state

    private var productDetailsMap = mapOf<String, ProductDetails>()

    private val billingClient: BillingClient = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases()
        .build()

    fun connectAndQuery() {
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    _state.value = _state.value.copy(
                        billingAvailable = true,
                        statusMessage = "Google Play Billing connected"
                    )
                    queryProducts()
                    restorePurchases()
                } else {
                    _state.value = _state.value.copy(
                        billingAvailable = false,
                        statusMessage = "Play Billing unavailable: ${result.debugMessage}"
                    )
                }
            }

            override fun onBillingServiceDisconnected() {
                _state.value = _state.value.copy(
                    billingAvailable = false,
                    statusMessage = "Play Billing disconnected"
                )
            }
        })
    }

    private fun queryProducts() {
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(SKU_MONTHLY)
                    .setProductType(BillingClient.ProductType.SUBS)
                    .build(),
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(SKU_ANNUAL)
                    .setProductType(BillingClient.ProductType.SUBS)
                    .build()
            )
        ).build()

        billingClient.queryProductDetailsAsync(params) { result, list ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                productDetailsMap = list.associateBy { it.productId }
            }
        }
    }

    fun launchSubscription(activity: Activity, productId: String): String {
        val details = productDetailsMap[productId]
            ?: return "Product $productId not configured in Google Play Console yet."
        val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken
            ?: return "No active subscription offer found in Play Console."

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .setOfferToken(offerToken)
                        .build()
                )
            ).build()
        val res = billingClient.launchBillingFlow(activity, flowParams)
        return if (res.responseCode == BillingClient.BillingResponseCode.OK) "Opening Google Play checkout..." else res.debugMessage
    }

    fun restorePurchases() {
        if (!billingClient.isReady) return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        billingClient.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val valid = purchases.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                if (valid != null) {
                    acknowledgeIfNeeded(valid)
                    _state.value = _state.value.copy(
                        isPremiumActive = true,
                        activeProductId = valid.products.firstOrNull(),
                        statusMessage = "Premium verified via Google Play"
                    )
                } else {
                    _state.value = _state.value.copy(
                        isPremiumActive = false,
                        activeProductId = null,
                        statusMessage = "Free Plan Active (No Play subscription found)"
                    )
                }
            }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.forEach { p ->
                acknowledgeIfNeeded(p)
                _state.value = _state.value.copy(
                    isPremiumActive = true,
                    activeProductId = p.products.firstOrNull(),
                    statusMessage = "Premium subscription active"
                )
            }
        } else if (result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
            _state.value = _state.value.copy(statusMessage = "Purchase canceled by user")
        }
    }

    private fun acknowledgeIfNeeded(purchase: Purchase) {
        if (!purchase.isAcknowledged) {
            val ack = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            billingClient.acknowledgePurchase(ack) { }
        }
    }

    fun destroy() {
        billingClient.endConnection()
    }
}
