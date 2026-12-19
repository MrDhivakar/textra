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
            ForegroundMonitor     (package name of the app in front, read by the Shizuku service)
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
Profile manager (rename/duplicate/delete, JSON export/import, full backup/restore) · Input status, Activation, Diagnostics ·
Premium (Play Billing) · Settings · Privacy · About · Splash/onboarding.

## Permissions: only two
1. **Display over other apps** - asked once, on first launch (one card, one button).
2. **Activation** - Shizuku running (started over wireless debugging / ADB) and authorizing TEXTRA's small input service (Settings > Activation).

No accessibility service, no notification prompt, no storage/location/mic/camera. The Shizuku service does three fixed things:
inject the touches you configure, read the package name of the app in front, and toggle the "Show touches" / "Pointer location" developer overlays.

## What the backend can really do
| | Shizuku (incl. ADB-started) |
|---|---|
| Tap / swipe | yes |
| Continuous touch (joystick) | real touchDown/Move/Up |
| Simultaneous multi-touch | up to 10 pointers in one MotionEvent stream |
| Needs | Shizuku running + authorization |

Multi-touch is **never** done with separate tap commands. Unsupported cases are reported (`Unsupported` / `Failed`) in the UI; nothing fakes success.
`InputManager.injectInputEvent` is a hidden API – behaviour depends on Android version/OEM. Some games ignore injected touches; TEXTRA does not bypass anti-cheat.

## Input scope (deliberate limits)
* **Keyboard:** without an accessibility service, physical keys are received inside TEXTRA's own windows only; use the on-screen floating controls in games.
* **Mouse:** Android delivers mouse input only to the window under the pointer, so mapping works in TEXTRA's capture pad (e.g. split-screen), not inside other apps.
* **Foreground game detection:** the Shizuku service reads the resumed activity's package name (`dumpsys activity activities`), every 1.5-5 s while connected.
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

## Auto tap & scripts (Tools > Auto tap & scripts)

- **Record**: a transparent full-screen layer captures ONE finger and stores taps/swipes with the waits between them
  (normalized coordinates, so scripts survive other resolutions/rotation within the same orientation). The app below does
  **not** react while recording (the layer consumes touches), so it suits fixed buttons and menus.
- **Edit by hand**: add tap / swipe / pinch-in / pinch-out steps, change coordinates, holds, waits, reorder, delete.
- **Pinch** uses two real pointers (touchDown/touchMove/touchUp). If the active backend cannot hold two pointers the script
  stops with the backend's reason; nothing is reported as success when it did not happen.
- **Stop rules**: number of cycles, duration, or until stopped. Pause/resume/stop from the app or the floating dock
  (Scripts). Stopping releases any held finger.
- **Random variation** (optional): small random shift of touch points and +/- % timing. It only varies the input; it does not
  hide automation from games.
- **Open an app first**: the chosen app is launched before cycle 1 (needs the overlay permission to start apps from the background).
- Playback requires the overlay permission (so you always have Pause/Stop in the game) and an input backend
  (activated through Shizuku). Free plan: 3 scripts, Pro: 50.
- Many games forbid automation and may detect or ban it. Use scripts only where the rules allow. Untested on real devices.

## Live HUD, game mode and UI (latest)

- **Live HUD (PRO)**: small always-on-top panel (Performance monitor > Live HUD) with real RAM, battery, battery temperature and
  screen refresh rate. FPS is shown as "not measurable": Android gives normal apps no supported way to read another app's FPS.
- **Game mode** (Settings): when a game that has a TEXTRA profile comes to the front, its floating controls start automatically.
  Needs overlay permission + activation. Off by default.
- **UI**: dark mint theme, flat rounded cards, floating pill navigation (Games / My Account / Settings), game library with Add Game, bottom-sheet Start Game with slide-to-start, Activation and Settings screens modelled on the reference screenshots.
  Not yet checked on a device; layout issues may need adjusting.

## Gamepad, FPS, Quick Settings, DND, session log

- **Gamepad buttons**: A/B/X/Y, R1/R2, L-stick click, Start and the D-pad arrive as normal key codes, so they use the same
  bindings as keys (Keyboard mapping > "Gamepad layout"). **Analog sticks are not key events** and Android does not deliver them as keys, so they cannot drive the on-screen joystick.
- **Real FPS (Shizuku, opt-in)**: reads the frame timing of the app in front by running two fixed read-only commands through the
  Shizuku service (`dumpsys SurfaceFlinger --list`, `dumpsys SurfaceFlinger --latency <layer>`; no shell, validated package name).
  Shown only when the device reports frames; otherwise "unavailable". It measures FPS, it cannot raise it. Untested on real devices.
- **Quick Settings tiles**: "TEXTRA controls" (overlay on/off for the active profile) and "Stop auto tap" (immediate stop switch).
  Add them from the Quick Settings edit screen.
- **Do Not Disturb while playing** (Settings, opt-in): needs Android's Notification Policy access; the previous mode is restored when
  you leave the game (if the app process is killed mid-game, restore it by hand).
- **Game session log** (opt-in): every 10 s while a profile game is in front: battery, battery temperature, free RAM, FPS if measured.
  Local only, last 15 sessions.


## v8 changes
* **Injection fix:** touch pointer ids are now remapped to Android's valid range 0-31 (ids like 200/300 made InputDispatcher reject every event -> "Injection rejected"). Events also carry displayId 0, and a rejected event now reports the action/pointer ids and a HyperOS hint.
* **Game bar:** swipe in from the screen edge while a game runs (Settings > Mapping > Game bar). Edit keymap, mapping on/off, monitoring HUD, crosshair, orientation lock, show coordinates, show touches, clean RAM, live RAM/FPS/CPU, brightness and volume sliders.
* **In-game keymap editor:** + Tap / Repeat / Double / Hold / Multi / Joystick, drag Trigger and Target circles, tap type tabs, tap duration / interval / delay sliders. Free: duration 30-200 ms, interval 50-500 ms. PRO: 1-1000 ms.
* **Modify system settings** permission (optional) for the brightness slider and orientation lock; shown in Settings > Activation.
* Per-button `tapDurationMs` (Room v3 migration, JSON export/import).

## Design tokens (v35)
All UI colours come from `ui/Theme.kt` (Bg, Panel, PanelBorder, AccentDeep/AccentHi, TextMuted/TextSoft, Success/Danger + their Bg, Disabled).
View-based overlays read the active theme colour from `overlay/Brand.kt` (set by `TextraRoot`). Do not add new hex literals in screens.
