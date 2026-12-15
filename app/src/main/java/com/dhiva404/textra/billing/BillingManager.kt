package com.dhiva404.textra.billing

import android.app.Activity
import android.content.Context
import android.util.Base64
import com.android.billingclient.api.*
import com.dhiva404.textra.BuildConfig
import com.dhiva404.textra.data.SettingsRepository
import com.dhiva404.textra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

data class PlanOffer(val plan: Plan, val productId: String, val title: String, val formattedPrice: String, val billingPeriod: String)

sealed interface BillingUi {
    data object Loading : BillingUi
    data class Ready(val offers: List<PlanOffer>) : BillingUi
    data class Unavailable(val reason: String) : BillingUi
}

/**
 * Google Play Billing for TEXTRA Pro (subscriptions). Prices and titles are fetched from Google Play - nothing is
 * hard-coded. Entitlement is granted only for PURCHASED state purchases of the configured product ids, acknowledged
 * and (when TEXTRA_BILLING_PUBLIC_KEY is configured) signature-checked. Without a backend this is client-side
 * verification; for strong fraud protection add server-side validation with the Google Play Developer API.
 */
class BillingManager(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
) {
    private val _entitlement = MutableStateFlow(Entitlement())
    val entitlement: StateFlow<Entitlement> = _entitlement
    private val _ui = MutableStateFlow<BillingUi>(BillingUi.Loading)
    val ui: StateFlow<BillingUi> = _ui
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val details = HashMap<String, ProductDetails>()
    private val productPlans = mapOf(
        BuildConfig.STARTER_ID to Plan.STARTER, BuildConfig.PLUS_ID to Plan.PLUS, BuildConfig.ELITE_ID to Plan.ELITE,
        BuildConfig.PRO_MONTHLY_ID to Plan.PRO_MONTHLY, BuildConfig.PRO_YEARLY_ID to Plan.PRO_YEARLY,   // old Pro subscriptions keep working
    )
    /** Elite is a one-time (permanent) product, everything else is a subscription. */
    private fun isOneTime(id: String) = id == BuildConfig.ELITE_ID

    private val client: BillingClient = BillingClient.newBuilder(ctx)
        .setListener { result, purchases ->
            when (result.responseCode) {
                BillingClient.BillingResponseCode.OK -> scope.launch { handle(purchases.orEmpty()); refresh() }
                BillingClient.BillingResponseCode.USER_CANCELED -> _message.value = "Purchase cancelled"
                else -> _message.value = "Purchase failed: ${result.debugMessage.ifBlank { "code ${result.responseCode}" }}"
            }
        }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    /** Connects to Play, loads product details and restores purchases. Safe to call repeatedly. */
    fun start() {
        scope.launch { connectAndRefresh() }
    }

    private suspend fun ensureConnected(): Boolean {
        if (client.isReady) return true
        return suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(r: BillingResult) { if (cont.isActive) cont.resume(r.responseCode == BillingClient.BillingResponseCode.OK) { } }
                override fun onBillingServiceDisconnected() { if (cont.isActive) cont.resume(false) { } }
            })
        }
    }

    suspend fun connectAndRefresh() {
        if (!ensureConnected()) {
            _ui.value = BillingUi.Unavailable("Google Play Billing is not available on this device")
            publish(PlayState.Unavailable); return
        }
        loadDetails()
        refresh()
    }

    private suspend fun loadDetails() {
        val ids = productPlans.keys.filter { it.isNotBlank() }
        fun query(type: String, list: List<String>) = QueryProductDetailsParams.newBuilder().setProductList(list.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build()
        }).build()
        details.clear()
        var failure: String? = null
        val subIds = ids.filter { !isOneTime(it) }; val oneIds = ids.filter { isOneTime(it) }
        if (subIds.isNotEmpty()) {
            val res = client.queryProductDetails(query(BillingClient.ProductType.SUBS, subIds))
            if (res.billingResult.responseCode == BillingClient.BillingResponseCode.OK) res.productDetailsList.orEmpty().forEach { details[it.productId] = it }
            else failure = res.billingResult.debugMessage
        }
        if (oneIds.isNotEmpty()) {
            val res = client.queryProductDetails(query(BillingClient.ProductType.INAPP, oneIds))
            if (res.billingResult.responseCode == BillingClient.BillingResponseCode.OK) res.productDetailsList.orEmpty().forEach { details[it.productId] = it }
            else failure = failure ?: res.billingResult.debugMessage
        }
        if (details.isEmpty() && failure != null) { _ui.value = BillingUi.Unavailable("Could not load plans: $failure"); return }
        val offers = details.values.mapNotNull { d ->
            val plan = productPlans[d.productId] ?: return@mapNotNull null
            if (plan == Plan.PRO_MONTHLY || plan == Plan.PRO_YEARLY) return@mapNotNull null          // legacy: not sold any more
            val one = d.oneTimePurchaseOfferDetails
            if (one != null) return@mapNotNull PlanOffer(plan, d.productId, d.name, one.formattedPrice, "")
            val phase = d.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull() ?: return@mapNotNull null
            PlanOffer(plan, d.productId, d.name, phase.formattedPrice, phase.billingPeriod)
        }.sortedByDescending { it.plan.rank }
        _ui.value = if (offers.isEmpty()) BillingUi.Unavailable("No subscription products are configured in Google Play yet") else BillingUi.Ready(offers)
    }

    /** Restore purchases == query active purchases from Play. */
    suspend fun refresh() {
        if (!ensureConnected()) { publish(PlayState.Unavailable); return }
        val res = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build())
        if (res.billingResult.responseCode != BillingClient.BillingResponseCode.OK) { publish(PlayState.Unavailable); return }
        val one = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build())
        val plans = handle(res.purchasesList + if (one.billingResult.responseCode == BillingClient.BillingResponseCode.OK) one.purchasesList else emptyList())
        publish(if (plans.isEmpty()) PlayState.NoSubscription else PlayState.Verified(EntitlementPolicy.best(plans), System.currentTimeMillis()))
    }

    fun restore() { scope.launch { connectAndRefresh(); _message.value = if (_entitlement.value.isPro) "Purchases restored" else "No active subscription found" } }

    /** Validates + acknowledges purchases, returns the plans that are genuinely active. */
    private suspend fun handle(purchases: List<Purchase>): Set<Plan> {
        val active = mutableSetOf<Plan>()
        for (p in purchases) {
            if (p.purchaseState != Purchase.PurchaseState.PURCHASED) continue // PENDING is never an entitlement
            if (!signatureOk(p)) continue
            val plan = p.products.mapNotNull { productPlans[it] }.maxByOrNull { it.ordinal } ?: continue
            if (!p.isAcknowledged) {
                val r = client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build())
                if (r.responseCode != BillingClient.BillingResponseCode.OK) continue // Play will refund unacknowledged purchases
            }
            active += plan
        }
        return active
    }

    private fun signatureOk(p: Purchase): Boolean {
        val key = BuildConfig.BILLING_PUBLIC_KEY
        if (key.isBlank()) return true // key not configured: rely on Play's authenticated channel
        return try {
            val pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.decode(key, Base64.DEFAULT)))
            Signature.getInstance("SHA1withRSA").run {
                initVerify(pub); update(p.originalJson.toByteArray()); verify(Base64.decode(p.signature, Base64.DEFAULT))
            }
        } catch (e: Exception) { false }
    }

    private suspend fun publish(play: PlayState) {
        lastPlay = play
        val s = settings.current()
        val now = System.currentTimeMillis()
        val ent = EntitlementPolicy.resolve(play, CachedEntitlement(s.cachedPlan, s.cachedVerifiedAt), now, s.debugPro, BuildConfig.ALLOW_DEBUG_ENTITLEMENT)
        when (play) {
            is PlayState.Verified -> settings.setEntitlementCache(play.plan, play.nowMs)
            PlayState.NoSubscription -> settings.setEntitlementCache(Plan.FREE, 0)
            PlayState.Unavailable -> {}
        }
        _entitlement.value = ent
    }

    /** Re-evaluates entitlement after the debug toggle changed. */
    fun reevaluate() { scope.launch { publish(lastPlay) } }
    private var lastPlay: PlayState = PlayState.Unavailable

    fun launchPurchase(activity: Activity, productId: String) {
        val d = details[productId]
        val offer = d?.subscriptionOfferDetails?.firstOrNull()
        if (d == null || (offer == null && d.oneTimePurchaseOfferDetails == null)) { _message.value = "This plan is not available from Google Play right now"; return }
        val pp = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).apply { if (offer != null) setOfferToken(offer.offerToken) }.build()
        val r = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(pp)).build())
        if (r.responseCode != BillingClient.BillingResponseCode.OK) _message.value = "Could not start purchase: ${r.debugMessage}"
    }

    fun clearMessage() { _message.value = null }
}
