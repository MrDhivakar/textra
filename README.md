# TEXTRA – Ultimate Gaming Control Center (v1.0.0, Kotlin / Jetpack Compose)

Developer: Dhiva 404. Original branding and UI; functionality inspired by touch-mapping tools.

> **Build status honesty:** this source was written in an environment with no Android SDK or network, so the full app has
> **never been compiled or run on a device**. The pure-Kotlin core (coordinate math, joystick, bindings, entitlement policy,
> action conversion and the shared `MappingRuntime`) *was* compiled with a real Kotlin compiler and exercised with a
> behavioural harness. Everything that touches Android (Compose UI, Room, overlay, Shizuku, Billing, AdMob) is untested:
> **the first GitHub Actions run is the first real compile — expect a few compile fixes.** No input backend has been verified on a physical device.

## Architecture
```
domain/     models, bindings, joystick/sensitivity math, entitlement policy, JSON import/export (pure Kotlin)
data/       Room v2 (+ migration 1→2), repositories, DataStore settings
input/      InputBackend abstraction
            AccessibilityBackend  (dispatchGesture: tap, swipe, multi-stroke, chained continuous strokes)
            ShizukuBackend + InputService (AIDL user service: ONE MotionEvent stream with all pointers → InputManager.injectInputEvent)
            AdbBackend            (status wrapper: Shizuku started via ADB, uid 2000)
            ActionExecutor        (coroutine scheduling + cancellation)
            MappingRuntime        (ONE engine for floating buttons, keyboard, mouse, D-pad, joystick)
overlay/    OverlayService (WindowManager windows, dock, edit mode, crosshair), ControlView, CrosshairView
billing/    Google Play Billing (subscriptions, restore, entitlement cache with offline grace)
ads/        AdMob + UMP consent, rate-limited interstitials, rewarded (user-initiated), banner
ui/         Compose screens (24) + design system
```

## Features
Home dashboard (real device data only) · Game library (package-visibility safe, favourites, profiles per game, launch + controls) ·
Mapping Studio (drag, zoom/pan, grid + snap, alignment guides, undo/redo, preview, properties + coordinate editor, background screenshot,
12 element types, Button/Joystick/Multi-target editors, presets, per-element test) · Sensitivity Studio · Floating overlay manager ·
Keyboard mapping (key tester, modifiers, WASD default layout) · Mouse mapping (capture pad) · Crosshair designer · Performance monitor ·
Profile manager (rename/duplicate/delete, JSON export/import, full backup/restore) · Input status, Shizuku setup, ADB setup, Permissions, Diagnostics ·
Premium (Play Billing) · Settings · Privacy · About · Splash/onboarding.

## What each backend can really do
| | Accessibility | Shizuku (incl. ADB-started) |
|---|---|---|
| Tap / swipe | yes | yes |
| Continuous touch (joystick) | chained 16 ms strokes (API 26+) | real touchDown/Move/Up |
| Simultaneous multi-touch | up to `getMaxStrokeCount()` strokes in one gesture | up to 10 pointers in one MotionEvent stream |
| Needs | enable service | Shizuku running + authorization |

Multi-touch is **never** done with separate tap commands. Unsupported cases are reported (`Unsupported` / `Failed`) in the UI; nothing fakes success.
`InputManager.injectInputEvent` is a hidden API – behaviour depends on Android version/OEM. Some games ignore injected touches; TEXTRA does not bypass anti-cheat.

## Input scope (deliberate limits)
* **Keyboard:** global capture uses the Accessibility *key filtering* API; only keys bound in the active profile while mapping runs are consumed, nothing is logged.
* **Mouse:** Android delivers mouse input only to the window under the pointer, so mapping works in TEXTRA's capture pad (e.g. split-screen), not inside other apps.
* **Foreground game detection:** accessibility window events (package name only).
* **Sensitivity** scales TEXTRA's own mapped movement only. No FPS boosting, overclocking or ping claims; FPS is not shown because it is not measurable.

## Premium / ads configuration (no fake production IDs)
Set via `gradle.properties`, environment variables or GitHub Secrets:
`ADMOB_APP_ID, ADMOB_BANNER_ID, ADMOB_INTERSTITIAL_ID, ADMOB_REWARDED_ID, TEXTRA_PRO_MONTHLY_ID, TEXTRA_PRO_YEARLY_ID, TEXTRA_BILLING_PUBLIC_KEY`.
Debug builds use Google's official test ad units. A blank release unit id disables that format. Prices come from Google Play.
PRO unlocks only after Play reports an active, acknowledged purchase (client-side verification + optional signature check; add server-side validation for strong fraud protection).
Debug builds have a local test entitlement toggle (Settings → Premium); it is compiled out of effect in release (`ALLOW_DEBUG_ENTITLEMENT=false`).

## Build
```
./gradlew testDebugUnitTest assembleDebug          # debug APK, no secrets needed
./gradlew connectedDebugAndroidTest                # Room repository tests (device/emulator)
```
CI: `.github/workflows/android-build.yml` (push, PR, manual) → uploads the debug APK; builds a signed release APK only when
`KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD` are set. Never commit keystores. Minification is off by default (`-Ptextra.minify=true` to try R8 with the provided rules).

## Known gaps / notes
* Room migration 1→2 is hand-written SQL and has no automated migration test yet (schema export is off).
* `UserSettingsEntity` exists (key/value, used for backup timestamp); runtime settings live in DataStore.
* Hilt was not used; a small manual container (`TextraApp`) provides dependencies.
* Launcher icon is vector/adaptive (API 26+ only, matching minSdk).
