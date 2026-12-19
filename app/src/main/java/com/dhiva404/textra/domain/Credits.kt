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
    /**
     * Merge mode (OFF by default): injected fingers are sent on the REAL touchscreen device, mixed into the user's own pointer
     * set. Measured on a Redmi / HyperOS Android 15 phone with Free Fire: the system's input verifier then reports
     * "Inconsistent event ... reset verifier" (the user's own MOVE events do not contain our pointer) and the game channel
     * "dropping inconsistent event", which froze the game's joystick. OFF = TEXTRA's taps are their own touch stream.
     */
    @Volatile var merge = false
    /**
     * Anchor finger (ON by default): one injected finger stays parked in the screen corner while the game is played, so every
     * later TEXTRA tap is a POINTER_DOWN / POINTER_UP inside an already running stream. A lone ACTION_DOWN makes many games
     * (Unity / Free Fire) forget the fingers they already track, which is what froze the joystick.
     */
    @Volatile var anchor = true
    /** Where the anchor finger is parked (inside the game, never on a system bar): 0 top centre, 1 top left, 2 top right, 3 bottom corner (old). */
    @Volatile var anchorPos = 0
    const val ASYNC_FLAG = 0x10000
    const val MERGE_FLAG = 0x20000
}
