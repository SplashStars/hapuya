package com.hapuya.android.money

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
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The ad-free plan (PRD F11): one Play subscription, $9.99 a year. It removes ads and
 * nothing else. Purchase and restore go through Google Play; Hapuya has no account.
 */
interface Billing {
    /** True while the user holds the ad-free plan. Kept on the phone so it holds offline. */
    val adFree: StateFlow<Boolean>
    /** What the plan page shows: the price, or why it can't be bought here. */
    val offer: StateFlow<Offer>
    /** Ask Play again (on start, and "Restore purchase"). */
    fun refresh()
    fun buy(activity: Activity)
}

sealed interface Offer {
    data object Checking : Offer
    data class Ready(val price: String) : Offer
    /** Play isn't reachable, or the plan isn't set up for this build (test builds outside Play). */
    data class Unavailable(val why: String) : Offer
}

/**
 * Commercial model (decided 19 Nov 2026): Hapuya is fully free, with no ads, for the first
 * 3 months after it is installed. After that it stays free with small ads, or the user
 * takes the ad-free plan. Counted from the phone's own install time, so nothing is stored or sent.
 */
object FreePeriod {
    const val DAYS = 90L
    fun endsAt(ctx: Context): Long = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).firstInstallTime + DAYS * 86_400_000L
    }.getOrDefault(0L)
}

/** For tests and phones without Google Play. */
class NoBilling(adFree: Boolean = false) : Billing {
    override val adFree = MutableStateFlow(adFree)
    override val offer = MutableStateFlow<Offer>(Offer.Unavailable("Google Play isn't available on this phone."))
    override fun refresh() {}
    override fun buy(activity: Activity) {}
}

class PlayBilling(ctx: Context) : Billing {
    companion object { const val PRODUCT = "hapuya_adfree_yearly" }

    private val prefs = ctx.getSharedPreferences("hapuya_plan", Context.MODE_PRIVATE)
    override val adFree = MutableStateFlow(prefs.getBoolean("adFree", false))
    override val offer = MutableStateFlow<Offer>(Offer.Checking)
    private var details: ProductDetails? = null

    private val client: BillingClient = BillingClient.newBuilder(ctx.applicationContext)
        .setListener { result, purchases -> if (result.responseCode == BillingClient.BillingResponseCode.OK) handle(purchases.orEmpty()) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    private fun setAdFree(on: Boolean) {
        adFree.value = on
        prefs.edit().putBoolean("adFree", on).apply()
    }

    private fun connected(then: () -> Unit) {
        if (client.isReady) return then()
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) then()
                else offer.value = Offer.Unavailable("Google Play couldn't be reached. Try again later.")
            }
            override fun onBillingServiceDisconnected() {}
        })
    }

    override fun refresh() = connected {
        // Restore: what Play says the user holds now. A lapsed plan brings ads back; no data is touched.
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { r, list ->
            if (r.responseCode == BillingClient.BillingResponseCode.OK) handle(list, restoring = true)
        }
        val q = QueryProductDetailsParams.newBuilder().setProductList(listOf(
            QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT).setProductType(BillingClient.ProductType.SUBS).build(),
        )).build()
        client.queryProductDetailsAsync(q) { r, result ->
            val d = result.productDetailsList.orEmpty().firstOrNull()
            details = d
            val price = d?.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
            offer.value = when {
                // Play answered but has no plan for this app: a test build not installed from Play
                // (seen on the S22+: response 2). Only a failed connection means Play is unreachable.
                r.responseCode == BillingClient.BillingResponseCode.OK && price != null -> Offer.Ready(price)
                r.responseCode == BillingClient.BillingResponseCode.NETWORK_ERROR -> Offer.Unavailable("Google Play couldn't be reached. Try again later.")
                price == null -> Offer.Unavailable("The ad-free plan opens when Hapuya is installed from Google Play.")
                else -> Offer.Ready(price)
            }
        }
    }

    override fun buy(activity: Activity) {
        val d = details ?: return refresh()
        val token = d.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(
            BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).setOfferToken(token).build(),
        )).build()
        connected { client.launchBillingFlow(activity, params) }
    }

    private fun handle(purchases: List<Purchase>, restoring: Boolean = false) {
        val owned = purchases.filter { PRODUCT in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (owned.isNotEmpty()) setAdFree(true) else if (restoring) setAdFree(false)
        owned.filter { !it.isAcknowledged }.forEach { p ->
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) {}
        }
    }
}
