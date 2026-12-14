package com.dhiva404.textra.domain

enum class Plan { FREE, PRO_MONTHLY, PRO_YEARLY }
enum class EntitlementSource { NONE, PLAY_VERIFIED, PLAY_CACHED, DEBUG }

data class Entitlement(
    val plan: Plan = Plan.FREE,
    val source: EntitlementSource = EntitlementSource.NONE,
    val verifiedAtMs: Long = 0,
) {
    val isPro: Boolean get() = plan != Plan.FREE
}

/** Outcome of asking Google Play for the user's subscriptions. */
sealed interface PlayState {
    data class Verified(val plan: Plan, val nowMs: Long) : PlayState
    /** Play answered and there is no active, valid subscription. */
    data object NoSubscription : PlayState
    /** Play could not be reached (offline, billing unavailable). */
    data object Unavailable : PlayState
}

data class CachedEntitlement(val plan: Plan, val verifiedAtMs: Long)

object EntitlementPolicy {
    /** How long a previously verified purchase keeps working when Play cannot be reached. */
    const val OFFLINE_GRACE_MS = 3L * 24 * 60 * 60 * 1000

    fun resolve(play: PlayState, cache: CachedEntitlement?, nowMs: Long, debugGranted: Boolean, debugAllowed: Boolean): Entitlement {
        val base = when (play) {
            is PlayState.Verified -> Entitlement(play.plan, EntitlementSource.PLAY_VERIFIED, play.nowMs)
            PlayState.NoSubscription -> Entitlement()
            PlayState.Unavailable ->
                if (cache != null && cache.plan != Plan.FREE && nowMs - cache.verifiedAtMs in 0..OFFLINE_GRACE_MS)
                    Entitlement(cache.plan, EntitlementSource.PLAY_CACHED, cache.verifiedAtMs)
                else Entitlement()
        }
        return if (!base.isPro && debugAllowed && debugGranted) Entitlement(Plan.PRO_MONTHLY, EntitlementSource.DEBUG, nowMs) else base
    }

    /** Picks the best plan when several purchases are active (yearly outranks monthly). */
    fun best(plans: Collection<Plan>): Plan =
        if (Plan.PRO_YEARLY in plans) Plan.PRO_YEARLY else if (Plan.PRO_MONTHLY in plans) Plan.PRO_MONTHLY else Plan.FREE
}

/** Feature limits. Free is deliberately usable; Pro lifts the caps. */
object Limits {
    fun maxProfiles(e: Entitlement) = if (e.isPro) 100 else 3
    fun maxElements(e: Entitlement) = if (e.isPro) 80 else 12
    fun maxTargets(e: Entitlement) = if (e.isPro) 10 else 2
    fun customSensitivityPresets(e: Entitlement) = e.isPro
    fun advancedJoystick(e: Entitlement) = e.isPro      // smoothing, return-to-center, max displacement
    fun allCrosshairs(e: Entitlement) = e.isPro
    fun premiumThemes(e: Entitlement) = e.isPro
    fun liveHud(e: Entitlement) = e.isPro
    fun maxScripts(e: Entitlement) = if (e.isPro) 50 else 3
    fun showAds(e: Entitlement) = !e.isPro
    /** Tap timing (ms). Free keeps a safe middle range; Pro unlocks the full 1-1000 ms range. */
    fun tapDurationRange(e: Entitlement): LongRange = if (e.isPro) 0L..1000L else 0L..200L
    fun tapIntervalRange(e: Entitlement): LongRange = if (e.isPro) 0L..1000L else 0L..500L
    /** Joystick sensitivity X / Y. */
    fun sensRange(e: Entitlement): ClosedFloatingPointRange<Float> = if (e.isPro) 0.1f..5f else 0.5f..1.5f
    fun sensHint(e: Entitlement) = if (e.isPro) "" else "If you want a higher value, please upgrade to PRO ( min 0.10 - max 5.00 )"
    fun tapDelayRange(e: Entitlement): LongRange = if (e.isPro) 0L..5000L else 0L..500L
    fun timingHint(e: Entitlement) = if (e.isPro) "" else "If you want a higher value, please upgrade to PRO ( min 0ms - max 1000ms ). Free: duration 0-200 ms, interval 0-500 ms."
    fun gameBarMonitoring(e: Entitlement) = true
}
