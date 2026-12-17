package com.dhiva404.textra.domain

/** Free plan: playing costs credits (per minute of mapping in a game). Premium plans play without credits. */
object Credits {
    const val MAX = 100
    const val START = 30
    const val RECHARGE = 5
    const val WAIT_SECONDS = 15
    const val MINUTE_MS = 60_000L
}

/** BALANCE = paced injection (stable). COMPETITIVE = lowest latency (injection never waits). */
enum class PlayMode(val label: String, val costPerMinute: Int, val hint: String) {
    COMPETITIVE("Competitive", 5, "Lowest latency"),
    BALANCE("Balance", 1, "Stable and light");
    companion object { fun parse(s: String?) = values().firstOrNull { it.name == s } ?: BALANCE }
}

/** Read by the Shizuku backend: when true, DOWN/UP are injected without waiting for the dispatcher. */
object InjectionPacing {
    @Volatile var competitive = false
    /** Anchor mode: one resting "finger" in a screen corner keeps a single injected gesture alive, so every tap is a POINTER_DOWN/UP and never a full DOWN/UP. */
    @Volatile var anchor = false
    @Volatile var anchorCorner = 0
    const val ASYNC_FLAG = 0x10000
}
