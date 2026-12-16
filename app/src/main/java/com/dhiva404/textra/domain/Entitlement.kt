package com.dhiva404.textra.domain

/**
 * FREE, STARTER (1 month), PLUS (3 months) and ELITE (permanent). PRO_MONTHLY / PRO_YEARLY are the old subscriptions:
 * existing buyers keep working and get the PLUS limits.
 */
enum class Plan { FREE, STARTER, PLUS, ELITE, PRO_MONTHLY, PRO_YEARLY }

/** Which limits a plan uses (the old Pro plans count as PLUS). */
val Plan.tier: Plan get() = when (this) { Plan.FREE -> Plan.FREE; Plan.STARTER -> Plan.STARTER; Plan.ELITE -> Plan.ELITE; else -> Plan.PLUS }

/** Higher = better; used to pick the best of several active purchases. */
val Plan.rank: Int get() = when (this) { Plan.FREE -> 0; Plan.STARTER -> 1; Plan.PRO_MONTHLY -> 2; Plan.PLUS -> 3; Plan.PRO_YEARLY -> 4; Plan.ELITE -> 5 }
enum class EntitlementSource { NONE, PLAY_VERIFIED, PLAY_CACHED, DEBUG }

data class Entitlement(
    val plan: Plan = Plan.FREE,
    val source: EntitlementSource = EntitlementSource.NONE,
    val verifiedAtMs: Long = 0,
) {
    val isPro: Boolean get() = plan != Plan.FREE
    val tier: Plan get() = plan.tier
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
        return if (!base.isPro && debugAllowed && debugGranted) Entitlement(Plan.ELITE, EntitlementSource.DEBUG, nowMs) else base
    }

    /** Picks the best plan when several purchases are active (yearly outranks monthly). */
    fun best(plans: Collection<Plan>): Plan = plans.maxByOrNull { it.rank } ?: Plan.FREE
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
    /**
     * Tap timing (ms) per plan, as in the reference app: Free 5 ms duration / 50 ms interval and up, Starter 1 / 2, Plus 1 / 1,
     * Elite goes down to 0 (= 0.1 ms). Sensitivity maximum: Free 1.4, Starter 2.0, Plus 3.5, Elite 5.0.
     */
    fun tapDurationRange(e: Entitlement): LongRange = when (e.tier) { Plan.FREE -> 5L..200L; Plan.ELITE -> 0L..1000L; else -> 1L..1000L }
    fun tapIntervalRange(e: Entitlement): LongRange = when (e.tier) { Plan.FREE -> 50L..500L; Plan.STARTER -> 2L..1000L; Plan.PLUS -> 1L..1000L; else -> 0L..1000L }
    /** Joystick sensitivity X / Y. */
    fun sensMax(e: Entitlement): Float = when (e.tier) { Plan.FREE -> 1.4f; Plan.STARTER -> 2f; Plan.PLUS -> 3.5f; else -> 5f }
    fun sensRange(e: Entitlement): ClosedFloatingPointRange<Float> = 0.5f..sensMax(e)
    fun sensHint(e: Entitlement) = if (e.tier == Plan.ELITE) "" else "If you want a higher value, please upgrade to Premium ( min 0.50 - max 5.00 )"
    fun tapDelayRange(e: Entitlement): LongRange = if (e.isPro) 0L..5000L else 0L..500L
    fun timingHint(e: Entitlement) = if (e.tier == Plan.ELITE) "" else "If you want a higher value, please upgrade to Premium ( min 0.1ms - max 1000ms )"
    /** Opacity / "Visible" slider of mapping buttons. */
    fun opacityFeature(e: Entitlement) = e.isPro
    /** Export / import of key mappings. */
    fun exportImport(e: Entitlement) = e.isPro
    /** Account space: clone apps into Android's second space so several accounts run side by side. Premium only. */
    fun cloneApps(e: Entitlement) = e.isPro
    fun maxClones(e: Entitlement): Int = when (e.tier) { Plan.FREE -> 0; Plan.STARTER -> 2; Plan.PLUS -> 5; else -> 10 }
    /** Macro (auto tap) recording. Starter does not include it. */
    fun macroRecord(e: Entitlement) = e.tier == Plan.PLUS || e.tier == Plan.ELITE
    fun gameBarMonitoring(e: Entitlement) = true
}
