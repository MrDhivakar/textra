package com.dhiva404.textra.ads

import android.app.Activity
import android.content.Context
import com.dhiva404.textra.BuildConfig
import com.dhiva404.textra.data.SettingsRepository
import com.dhiva404.textra.domain.Entitlement
import com.dhiva404.textra.domain.Limits
import com.google.android.gms.ads.*
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * AdMob wrapper. Debug builds use Google's official test unit ids; release ids come from build configuration and a
 * blank id disables that format. Ads are never shown to Pro users, never while mapping is running, and interstitials
 * are rate limited. Consent (UMP) is requested before the SDK is initialised.
 */
class AdsManager(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val entitlement: StateFlow<Entitlement>,
) {
    private val initStarted = AtomicBoolean(false)
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready
    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired
    private var interstitial: InterstitialAd? = null
    private var rewarded: RewardedAd? = null
    @Volatile var mappingActive: () -> Boolean = { false }

    val bannerEnabled get() = BuildConfig.ADMOB_BANNER_ID.isNotBlank() && Limits.showAds(entitlement.value)
    val bannerUnitId: String get() = BuildConfig.ADMOB_BANNER_ID

    /** Call from the Activity. Gathers consent first, then initialises the Mobile Ads SDK once. */
    fun init(activity: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                _privacyOptionsRequired.value =
                    info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                if (info.canRequestAds()) startSdk()
            }
        }, { _ -> if (info.canRequestAds()) startSdk() })
        if (info.canRequestAds()) startSdk()
    }

    /** Lets the user revisit their consent choice (required where UMP says so). */
    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { }
    }

    private fun startSdk() {
        if (!initStarted.compareAndSet(false, true)) return
        MobileAds.initialize(ctx) { _ ->
            _ready.value = true
            loadInterstitial(); loadRewarded()
        }
    }

    private fun adsAllowed() = _ready.value && Limits.showAds(entitlement.value)

    private fun loadInterstitial() {
        val id = BuildConfig.ADMOB_INTERSTITIAL_ID
        if (id.isBlank() || !adsAllowed()) return
        InterstitialAd.load(ctx, id, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) { interstitial = ad }
            override fun onAdFailedToLoad(e: LoadAdError) { interstitial = null } // fail silently; app never depends on ads
        })
    }

    /** Only call at natural navigation breaks. Skips when mapping is active, recently shown, or the user is Pro. */
    fun maybeShowInterstitial(activity: Activity) {
        scope.launch {
            if (!adsAllowed() || mappingActive()) return@launch
            val last = settings.current().lastInterstitialAt
            val now = System.currentTimeMillis()
            if (now - last < MIN_INTERVAL_MS) return@launch
            val ad = interstitial ?: run { loadInterstitial(); return@launch }
            interstitial = null
            settings.setLastInterstitial(now)
            activity.runOnUiThread {
                ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                    override fun onAdDismissedFullScreenContent() { loadInterstitial() }
                    override fun onAdFailedToShowFullScreenContent(e: AdError) { loadInterstitial() }
                }
                ad.show(activity)
            }
        }
    }

    private fun loadRewarded() {
        val id = BuildConfig.ADMOB_REWARDED_ID
        if (id.isBlank() || !adsAllowed()) return
        RewardedAd.load(ctx, id, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) { rewarded = ad }
            override fun onAdFailedToLoad(e: LoadAdError) { rewarded = null }
        })
    }

    val rewardedAvailable get() = rewarded != null

    /** User-initiated only. [onReward] runs when the user earned the reward. Returns false if no ad is ready. */
    fun showRewarded(activity: Activity, onReward: () -> Unit): Boolean {
        val ad = rewarded ?: run { loadRewarded(); return false }
        rewarded = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { loadRewarded() }
        }
        ad.show(activity) { onReward() }
        return true
    }

    private companion object { const val MIN_INTERVAL_MS = 4 * 60 * 1000L }
}
