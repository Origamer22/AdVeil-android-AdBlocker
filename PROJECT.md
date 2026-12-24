# Project: AdVeil

**Package:** `com.adveil.app`  
**Toolchain:** Kotlin `2.0.20`, AGP `8.6.1`, Gradle `8.8`, OpenJDK `21` (Java/Kotlin bytecode target `17`), `minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`, `buildToolsVersion = "35.0.0"`  
**APK Targets:**
- Debug APK: `/home/antigravity/AdVeil/app/build/outputs/apk/debug/app-debug.apk`
- Locally Signed Release APK: `/home/antigravity/AdVeil/app/build/outputs/apk/release/AdVeil-release.apk`

---

## Architecture

AdVeil is a privacy-preserving, offline Android AccessibilityService application (zero `INTERNET`, `QUERY_ALL_PACKAGES`, `SYSTEM_ALERT_WINDOW`, or `RECORD_AUDIO` permissions) that automatically hides and mutes rewarded/interstitial ads in Android games and apps, dismisses multi-stage ad screens automatically, and restores the user's game/reward screen seamlessly.

### Core Data Flow
```
Android AccessibilityEvent (WINDOW_STATE_CHANGED / WINDOW_CONTENT_CHANGED / VIEW_CLICKED)
    │
    ▼
AdVeilAccessibilityService (750ms ticker ONLY while AD_PLAYING / CLOSING_AD; 0 polling in IDLE)
    ├── AppPreferences (isEnabled, AppFilterMode, excluded/allowlisted sets, timings, stats)
    ├── AdSignatureDatabase (25+ Ad SDKs exact/prefix/regex, redirects, system exclusions, Watch-Ad keywords)
    ├── AccessibilityNodeMapper (getWindows() → highest TYPE_APPLICATION window, skips own overlay → UiNodeSnapshot list)
    ├── AdNodeAnalyzer (countdown parser, reward-granted, "Lose reward?" dialog guard, scored close/skip/forward/corner + CTA blocklist)
    └── AdSessionStateMachine (pure Kotlin FSM: IDLE ↔ ARMED ↔ AD_PLAYING ↔ CLOSING_AD → emits AdSessionCommand list)
            ├── BlackoutOverlayManager (TYPE_ACCESSIBILITY_OVERLAY #000000, FLAG_NOT_FOCUSABLE, API 30+ fitInsetsTypes=0, temporary touch passthrough)
            ├── AudioMuteController (STREAM_MUSIC silent mute/restore, idempotent, preserves pre-existing mute)
            └── AdActionExecutor (ACTION_CLICK → clickable parent → dispatchGesture w/ passthrough → GLOBAL_ACTION_BACK)
```

### Companion UI & Built-in Simulator
- `MainActivity`: AMOLED `#000000` Material 3 dashboard (live Accessibility Service status + deep link, collapsible Android 13–15 3-step Restricted Settings guide + App Info deep link, master Active/Paused switch, Ads Hidden & Time Saved stats card, navigation cards).
- `AppFilterActivity`: Searchable installed launchable apps (`<queries>` `ACTION_MAIN`+`CATEGORY_LAUNCHER`), `ALL_EXCEPT_EXCLUDED` vs `ONLY_ALLOWLISTED` mode selector, uniform switch polarity (ON = active), built-in simulator always monitored.
- `SettingsActivity`: Watch-Ad click detection toggle, custom trigger keywords, heuristic wait delay, fallback Back timeout, corner-tap fallback toggle, store redirect guard toggle, failsafe timeout, bounds validation, reset defaults.
- `SimulatedAdActivity` + `SimulatedAdPlayerActivity`: Self-contained rewarded ad test flow (`"Watch Ad (+100 Coins)"`, audible `STREAM_MUSIC` audio tone, 5s countdown, bait `"Install Now"` CTA, optional `"Lose reward?"` premature-exit dialog, `>>` forward stage, 2s end card, `X` close button `ad_close`, `+100 Coins` reward return).

---

## Feature Inventory

Every feature discovered in Step 0 Survey (`ORIGINAL_REQUEST.md` + `implementation_plan.md` + 3 Survey handoffs) is assigned a Milestone (none unassigned):

| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| F-01 | Ad SDK Activity Detection (25+ SDKs) | Exact & prefix recognition for AdMob, Unity Ads, AppLovin MAX, ironSource/LevelPlay, Vungle/Liftoff, Mintegral, Pangle, Meta AN, Chartboost, InMobi, Fyber/DT, Tapjoy, Moloco, Bigo, StartApp, BidMachine, AdColony, Ogury, Smaato, Amazon APS, Yandex, MobileFuse, MyTarget, PubMatic, Verve + `SimulatedAdPlayerActivity` (excluding host `SimulatedAdActivity`) | M2 | survey / plan |
| F-02 | Generic Ad Activity Regex Fallback | Case-insensitive regex fallback for unknown/obfuscated Ad SDK activity class names (`AdActivity`, `Reward.*Video`, `RewardedAd`, `Interstitial`, `AdUnit`, `FullscreenAd`, `MraidActivity`, `VastActivity`, etc.) | M2 | survey / plan |
| F-03 | Native `"Watch Ad"` Click Detection | Matches default + user custom trigger keywords on `TYPE_VIEW_CLICKED` (length-bounded, excluding system packages) to arm 6s detection window (`IDLE → ARMED`) for fullscreen WebView/custom ads | M2 | request / plan |
| F-04 | Protected System Package Exclusions | Excludes SystemUI, Settings, PermissionController, PackageInstaller, Launchers, and IME keyboards so OS screens are never falsely blacked out | M1, M2 | survey / plan |
| F-05 | App Scope Filter (`ALL_EXCEPT_EXCLUDED` / `ONLY_ALLOWLISTED`) | `AppPreferences` persistence + `shouldMonitorPackage()` (always permits built-in simulator) + searchable `AppFilterActivity` UI | M1, M4 | request / plan |
| F-06 | Full-Screen Pure Black Accessibility Overlay | `#000000` `TYPE_ACCESSIBILITY_OVERLAY` using `AccessibilityService` `WindowManager`, `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS | FLAG_KEEP_SCREEN_ON`, API 30+ `fitInsetsTypes = 0` & `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`, API 28–29 `SHORT_EDGES` | M3 | request / spec_miner |
| F-07 | Overlay Content & Escape Button | Framework-view layout (`overlay_blackout.xml`, no Material widgets) showing centered `"Playing ad in background."`, subtle live elapsed timer & phase subtitle, and bottom `"Show Ad"` escape button (`>= 48dp`) | M3 | request / survey |
| F-08 | Temporary Touch Passthrough | `withTemporaryTouchPassthrough(durationMs, action)` toggles `FLAG_NOT_TOUCHABLE` solely during synthetic `dispatchGesture` taps while staying visually `#000000`, guaranteed clear on completion/cancellation/hide/250ms failsafe | M3 | plan / spec_miner |
| F-09 | Silent `STREAM_MUSIC` Mute & Exact Restore | Idempotent `AudioMuteController` snapshotting `isStreamMute` + `getStreamVolume`, checking `isVolumeFixed`, muting silently (`flags = 0`, `ADJUST_MUTE` + `setStreamVolume(0)` fallback), preserving pre-existing mute/zero-volume, API 28+ `getStreamMinVolume` guard | M3 | request / spec_miner |
| F-10 | Through-Overlay Window & Node Traversal | `AccessibilityNodeMapper` queries `service.windows`, picks highest-layer `TYPE_APPLICATION` window skipping `TYPE_ACCESSIBILITY_OVERLAY`, depth-capped (`<= 30`), node-capped (`<= 400`), recycles `AccessibilityNodeInfo` on API `< 33` only and `AccessibilityWindowInfo` always | M3 | plan / spec_miner |
| F-11 | Countdown Parsing & Reward-Granted Detection | Parses `"Reward in 12s"`, `"0:15"`, `"15s"`, compact top-bar `"15"` (`1..90s`), rejects battery `%`, 24h clocks, scores, `0s`; detects `"Reward granted"` / `"Reward earned"` / `"You can now close"` to override stale countdowns | M2 | plan / spec_miner |
| F-12 | Premature-Close `"Lose Reward?"` Dialog Guard | Detects early-exit warning dialogs (`"lose your reward"`, `"close video?"`, etc.), suppresses close candidates on that tick, and selects `"Resume"` / `"Continue"` / `"Keep watching"` / `"Cancel"` | M2 | plan / spec_miner |
| F-13 | Scored Close / Skip / Forward & Corner Heuristic | Ranks candidates across SDK close/skip IDs (`+100`), accessible labels (`+85/+70`), and top-corner geometry (`+55/+65`, top 14% H, outer 20% W, gated on `elapsed >= minWaitBeforeHeuristicCloseSec` or `rewardGranted`) while blocking mute/AdChoices/info icons | M2 | plan / spec_miner |
| F-14 | Strict CTA Negative Blocklist | Hard-rejects CTA nodes (`install`, `download`, `get`, `open`, `play now`, `try now`, `learn more`, `shop now`, `google play`, `cta`, etc.) and oversized click-traps (`>35% W` or `>20% H`) | M2 | plan / spec_miner |
| F-15 | Hybrid Multi-Stage Ad Dismissal (`ACTION_CLICK` + `dispatchGesture`) | `AdActionExecutor` tries `ACTION_CLICK` (walking `<= 3` clickable parents), falls back to clamped `dispatchGesture` tap via temporary passthrough; FSM manages `>>` → end-card → `X` with 1500ms cooldown | M2, M3 | request / spec_miner |
| F-16 | Play Store & Browser Redirect Recovery | Recognizes Play Store, Galaxy Store, OEM stores, and mobile browsers; emits throttled `GLOBAL_ACTION_BACK` (`>= 1200ms`, max 5 attempts before safe abort) when `enableStoreRedirectGuard == true` | M2, M3 | plan / spec_miner |
| F-17 | Canvas / Playable Ad Fallback (`Back` + Corner Tap) | Post-countdown `GLOBAL_ACTION_BACK` at `fallbackBackTimeoutSec` (default 38s) + optional guarded top-corner `dispatchGesture` tap (`enableCornerFallback`, default true) when no close node exists | M2, M3 | plan / spec_miner |
| F-18 | `"Show Ad"` Escape Hatch & Failsafe Timeout | Immediate overlay dismissal + audio restoration on `"Show Ad"` click with 120s per-session `escapedSessionKey` suppression (cleared upon returning to non-ad host); 90s `maxFailsafeTimeoutSec` safety exit; immediate exit on Home launcher or Master/Filter disable | M2, M3 | request / spec_miner |
| F-19 | Zero-Idle-Polling Service & Teardown Safety | `AdVeilAccessibilityService` runs 750ms ticker ONLY in `AD_PLAYING`/`CLOSING_AD`; zero polling in `IDLE`; guaranteed `overlay.hide()` + `audio.restoreIfNeeded()` in `onInterrupt()`, `onUnbind()`, `onDestroy()` | M3 | plan / spec_miner |
| F-20 | `MainActivity` AMOLED Dashboard & Restricted Settings Guide | Live Accessibility status (`AccessibilityStatusHelper`), deep link to `ACTION_ACCESSIBILITY_SETTINGS`, collapsible Android 13–15 3-step Restricted Settings guide + `ACTION_APPLICATION_DETAILS_SETTINGS` deep link, master toggle, Ads Hidden & Time Saved stats, nav cards | M4 | plan / survey |
| F-21 | `AppFilterActivity` Searchable App List | Launcher app query via `<queries>`, mode toggle (`ALL_EXCEPT_EXCLUDED` / `ONLY_ALLOWLISTED`), live search, uniform switch polarity, `DiffUtil` `ListAdapter`, simulator always-active notice | M4 | request / survey |
| F-22 | `SettingsActivity` Automation Controls | Watch-Ad toggle, sanitized custom trigger keywords, Store Redirect Guard toggle, Corner Fallback toggle, bounded sliders (`minWait`, `fallbackBack`, `failsafe` with cross-field invariants), Reset Defaults | M1, M4 | plan / survey |
| F-23 | Built-in Test Ad Simulator (`SimulatedAdActivity` + `SimulatedAdPlayerActivity`) | Host screen (`"Watch Ad (+100 Coins)"`, coin balance, optional early `"Lose reward?"` test toggle) + 2-stage player (`STREAM_MUSIC` `AudioTrack`/`ToneGenerator` tone, 5s countdown, bait `"Install Now"`, `>>` button, 2s end card, `X` `ad_close`, `+100 Coins` reward return) | M4 | plan / survey |
| F-24 | AMOLED Material 3 Theme, Adaptive Icon & Android 15 Edge-to-Edge | `Theme.AdVeil` (`#000000` surface), adaptive vector launcher icon (`mipmap-anydpi-v26`), `EdgeToEdgeHelper` (`enableEdgeToEdge` + `WindowInsetsCompat`) across all 5 Activities | M1, M4 | plan / survey |
| F-25 | Manifest, Accessibility Config & ProGuard/R8 Preservation | `AndroidManifest.xml` (`BIND_ACCESSIBILITY_SERVICE`, `exported="true"`, 5 Activities, `<queries>`, zero forbidden permissions), `res/xml/accessibility_service_config.xml`, `app/proguard-rules.pro` keeping Service, Activities (`SimulatedAdPlayerActivity`), enums, ViewBinding | M1, M3, M4 | plan / survey |
| F-26 | Signed Debug & Release APKs + 4-Tier Opaque-Box E2E Suite + Verification | Gradle 8.8 wrapper, deterministic PKCS12 release keystore, `app-debug.apk` & `AdVeil-release.apk`, Tier 1–4 E2E suite, Tier 5 Adversarial Hardening, `scripts/verify_apk.sh` (`aapt2`, `apksigner`, `zipalign`, `dexdump`), `lintDebug`, `walkthrough.md` | M1, E2E, M5 | plan / survey |

---

## Milestones

| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Foundation, Build System, Resources & Data Layer | Gradle 8.8 wrapper, AGP 8.6.1, Kotlin 2.0.20, Java 17 target, `local.properties`, release keystore, `app/build.gradle.kts`, `proguard-rules.pro`, base `AndroidManifest.xml`, `accessibility_service_config.xml`, AMOLED Material 3 themes/colors/strings/adaptive icon, `com.adveil.app.data/*` (`AppConstants`, `AppFilterMode`, `AutomationConfig`, `AppPreferences`, `DurationFormatter`) + unit tests | none | DONE (16/16 tests, Robolectric SDK 35 verified, debug+release APKs built) |
| M2 | Ad Detection Engine & Session State Machine | `com.adveil.app.detection/{AdSignatureDatabase,UiNodeSnapshot,AdNodeAnalyzer}.kt`, `com.adveil.app.session/AdSessionStateMachine.kt` + comprehensive pure-JVM unit tests | M1 | IN_PROGRESS (`aa40e30e144e199a0fe606fce4388fe1`) |
| M3 | Accessibility Runtime (Overlay, Audio, Executor & Service) | `res/layout/overlay_blackout.xml`, `com.adveil.app.overlay/BlackoutOverlayManager.kt`, `com.adveil.app.audio/AudioMuteController.kt`, `com.adveil.app.automation/AdActionExecutor.kt`, `com.adveil.app.service/{AccessibilityNodeMapper,AccessibilityStatusHelper,AdVeilAccessibilityService}.kt`, register service in `AndroidManifest.xml` + unit/Robolectric tests | M1, M2 | PLANNED |
| M4 | Companion UI & Built-in Test Ad Simulator | `com.adveil.app.ui/{EdgeToEdgeHelper,MainActivity,AppFilterActivity,AppFilterAdapter,SettingsActivity,SimulatedAdActivity,SimulatedAdPlayerActivity,SimulatedTonePlayer}.kt`, all Activity/Item XML layouts, register 5 Activities in `AndroidManifest.xml` + Robolectric UI/Simulator tests + `lintDebug` + `assembleDebug assembleRelease` | M1, M2, M3 | PLANNED |
| E2E | E2E Testing Track (Opaque-Box Suite & APK Harness) | `TEST_INFRA.md`, `scripts/verify_apk.sh`, opaque-box Tier 1–4 E2E test suites under `app/src/test/java/com/adveil/app/e2e/`, publishes `TEST_READY.md` | M1 (for Gradle/contracts; runs Tiers 1–4 after M4) | Phase 1 DONE (`TEST_INFRA.md` + `scripts/verify_apk.sh`); Phase 2 queued after M4 |
| M5 | Final Milestone: E2E Pass (Tiers 1–4) + Tier 5 Adversarial Hardening + Whole-Project Audit | Phase 1: pass 100% of `TEST_READY.md` Tiers 1–4 sequentially + `scripts/verify_apk.sh`; Phase 2: Tier 5 Challenger-initiated white-box adversarial coverage hardening; Whole-project Forensic Audit | M4, E2E (`TEST_READY.md`) | PLANNED |

---

## Interface Contracts

### 1. Data Layer (`com.adveil.app.data`) — Frozen by M1
```kotlin
package com.adveil.app.data

object AppConstants {
    const val ADVEIL_PACKAGE = "com.adveil.app"
    const val SIMULATED_AD_HOST_CLASS = "com.adveil.app.ui.SimulatedAdActivity"
    const val SIMULATED_AD_PLAYER_CLASS = "com.adveil.app.ui.SimulatedAdPlayerActivity"
    val LAUNCHER_PACKAGES: Set<String> // Nexus, Pixel, Samsung, MIUI, Huawei, Oppo, OnePlus, Nova, Microsoft, AOSP Launcher/Launcher3
    val PROTECTED_SYSTEM_PACKAGES: Set<String> // SystemUI, Settings, android, telecom, phone, permissioncontroller, packageinstaller, launchers, common IMEs
}

enum class AppFilterMode { ALL_EXCEPT_EXCLUDED, ONLY_ALLOWLISTED }

data class AutomationConfig(
    val isEnabled: Boolean = true,
    val appFilterMode: AppFilterMode = AppFilterMode.ALL_EXCEPT_EXCLUDED,
    val excludedPackages: Set<String> = emptySet(),
    val allowlistedPackages: Set<String> = emptySet(),
    val detectWatchAdClicks: Boolean = true,
    val customTriggerKeywords: List<String> = emptyList(),
    val minWaitBeforeHeuristicCloseSec: Int = 15,   // clamped 3..60
    val fallbackBackTimeoutSec: Int = 38,           // clamped 10..120, >= minWait + 5
    val maxFailsafeTimeoutSec: Int = 90,            // clamped 20..300, >= fallbackBack + 10
    val enableCornerFallback: Boolean = true,
    val enableStoreRedirectGuard: Boolean = true
)

class AppPreferences(private val prefs: SharedPreferences) {
    var isEnabled: Boolean
    var appFilterMode: AppFilterMode
    var excludedPackages: Set<String>
    var allowlistedPackages: Set<String>
    var detectWatchAdClicks: Boolean
    var customTriggerKeywords: List<String>
    var minWaitBeforeHeuristicCloseSec: Int
    var fallbackBackTimeoutSec: Int
    var maxFailsafeTimeoutSec: Int
    var enableCornerFallback: Boolean
    var enableStoreRedirectGuard: Boolean
    val adsHiddenCount: Long
    val totalSecondsHidden: Long
    var simulatorCoins: Int

    fun getAutomationConfig(): AutomationConfig
    fun shouldMonitorPackage(packageName: String, className: String? = null): Boolean
    fun setAppActive(packageName: String, active: Boolean) // mode-aware toggle helper
    fun isAppActiveInFilter(packageName: String): Boolean  // mode-aware switch polarity helper
    fun recordAdHidden(durationSec: Long)
    fun resetAutomationDefaults()

    companion object {
        const val PREFS_NAME = "adveil_prefs"
        fun from(context: Context): AppPreferences
        fun sanitizeKeywords(raw: String): List<String>
    }
}

object DurationFormatter {
    fun format(totalSeconds: Long): String // "0s", "45s", "2m 15s", "1h 05m"
}
```

### 2. Detection Engine (`com.adveil.app.detection`) — Frozen by M2
```kotlin
package com.adveil.app.detection

data class NodeBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val isValid: Boolean get() = right > left && bottom > top
}

data class UiNodeSnapshot(
    val nodeId: Int = 0,
    val text: String? = null,
    val contentDescription: String? = null,
    val viewIdResourceName: String? = null,
    val className: String? = null,
    val packageName: String? = null,
    val bounds: NodeBounds = NodeBounds(0, 0, 0, 0),
    val isClickable: Boolean = false,
    val isEnabled: Boolean = true,
    val isVisibleToUser: Boolean = true
)

enum class WindowClassification {
    KNOWN_AD_EXACT, KNOWN_AD_PREFIX, GENERIC_AD_REGEX,
    REDIRECT_TARGET, SYSTEM_EXCLUDED, NORMAL_APP
}

object AdSignatureDatabase {
    fun classifyWindow(packageName: String?, className: String?): WindowClassification
    fun isKnownAdWindow(packageName: String?, className: String?): Boolean
    fun isRedirectPackage(packageName: String?): Boolean
    fun isProtectedSystemPackage(packageName: String?): Boolean
    fun isLauncherPackage(packageName: String?): Boolean
    fun isWatchAdTriggerText(
        text: String?,
        contentDescription: String? = null,
        customKeywords: List<String> = emptyList()
    ): Boolean
}

enum class CloseKind { CLOSE, SKIP, FORWARD, HEURISTIC_CORNER }

data class CloseCandidate(
    val node: UiNodeSnapshot,
    val score: Int,
    val kind: CloseKind,
    val reason: String
)

data class AdAnalysisResult(
    val hasActiveCountdown: Boolean = false,
    val remainingSeconds: Int? = null,
    val rewardGranted: Boolean = false,
    val resumeDialogButton: UiNodeSnapshot? = null,
    val bestCloseCandidate: CloseCandidate? = null,
    val hasFullscreenWebView: Boolean = false
)

class AdNodeAnalyzer {
    fun analyze(
        nodes: List<UiNodeSnapshot>,
        screenWidth: Int,
        screenHeight: Int
    ): AdAnalysisResult
}
```

### 3. Session State Machine (`com.adveil.app.session`) — Frozen by M2
```kotlin
package com.adveil.app.session

enum class AdSessionState { IDLE, ARMED, AD_PLAYING, CLOSING_AD }

sealed class AdSessionEvent {
    data class WatchAdClicked(val packageName: String, val isAppAllowed: Boolean, val nowMs: Long) : AdSessionEvent()
    data class WindowStateChanged(
        val packageName: String,
        val className: String?,
        val isKnownAd: Boolean,
        val isRedirectTarget: Boolean,
        val isSystemExcluded: Boolean,
        val isLauncher: Boolean,
        val isAppAllowed: Boolean,
        val nowMs: Long
    ) : AdSessionEvent()
    data class UiSnapshotAnalyzed(
        val analysis: AdAnalysisResult,
        val screenWidth: Int,
        val screenHeight: Int,
        val nowMs: Long
    ) : AdSessionEvent()
    data class Tick(val nowMs: Long) : AdSessionEvent()
    data class UserClickedShowAd(val nowMs: Long) : AdSessionEvent()
    data class MasterToggleChanged(val enabled: Boolean, val nowMs: Long) : AdSessionEvent()
    data class AppFilterChanged(val isCurrentAppAllowed: Boolean, val nowMs: Long) : AdSessionEvent()
    data class ServiceInterruptedOrDestroyed(val nowMs: Long) : AdSessionEvent()
}

sealed class AdSessionCommand {
    data class ShowOverlay(val statusText: String, val elapsedSec: Int) : AdSessionCommand()
    data class UpdateOverlay(val statusText: String, val elapsedSec: Int) : AdSessionCommand()
    data object HideOverlay : AdSessionCommand()
    data object MuteAudio : AdSessionCommand()
    data object RestoreAudio : AdSessionCommand()
    data class ClickNode(val node: UiNodeSnapshot, val reason: String) : AdSessionCommand()
    data class PerformBack(val reason: String) : AdSessionCommand()
    data class TapCornerFallback(val x: Float, val y: Float, val reason: String) : AdSessionCommand()
    data class RecordAdCompleted(val durationSec: Int, val hostPackage: String?) : AdSessionCommand()
}

class AdSessionStateMachine(
    private val configProvider: () -> AutomationConfig
) {
    val currentState: AdSessionState
    val currentHostPackage: String?
    val currentAdActivityClass: String?
    fun onEvent(event: AdSessionEvent): List<AdSessionCommand>
}
```

### 4. Accessibility Runtime ↔ Companion UI (`com.adveil.app.service`) — Frozen by M3
```kotlin
package com.adveil.app.service

enum class ServiceStatus { ACTIVE, PAUSED, SERVICE_DISABLED, SERVICE_DISCONNECTED }

object AccessibilityStatusHelper {
    fun isServiceEnabledInSettings(context: Context): Boolean
    fun isServiceConnected(): Boolean
    fun getStatus(context: Context, isMasterEnabled: Boolean): ServiceStatus
    fun openAccessibilitySettings(context: Context): Boolean
    fun openAppDetailsSettings(context: Context): Boolean
}
```
- `AdVeilAccessibilityService.companion` exposes `isConnected: Boolean` (updated in `onServiceConnected()`, `onUnbind()`, `onDestroy()`) and `notifyPreferencesChanged()` so `MainActivity`/`AppFilterActivity`/`SettingsActivity` changes propagate immediately to any active session.

---

## Code Layout

```
/home/antigravity/AdVeil/
├── PROJECT.md
├── TEST_INFRA.md                         # Owned by E2E Testing Track
├── TEST_READY.md                         # Owned by E2E Testing Track
├── settings.gradle.kts                   # M1
├── build.gradle.kts                      # M1
├── gradle.properties                     # M1
├── local.properties                      # M1
├── gradlew / gradlew.bat / gradle/wrapper/* # M1
├── keystore/adveil-release.jks           # M1
├── scripts/verify_apk.sh                 # E2E Testing Track
└── app/
    ├── build.gradle.kts                  # M1
    ├── proguard-rules.pro                # M1
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml       # M1 (base), M3 (service), M4 (activities)
        │   ├── java/com/adveil/app/
        │   │   ├── data/                 # M1: AppConstants, AppFilterMode, AutomationConfig, AppPreferences, DurationFormatter
        │   │   ├── detection/            # M2: AdSignatureDatabase, UiNodeSnapshot, AdNodeAnalyzer
        │   │   ├── session/              # M2: AdSessionStateMachine
        │   │   ├── overlay/              # M3: BlackoutOverlayManager
        │   │   ├── audio/                # M3: AudioMuteController
        │   │   ├── automation/           # M3: AdActionExecutor
        │   │   ├── service/              # M3: AccessibilityNodeMapper, AccessibilityStatusHelper, AdVeilAccessibilityService
        │   │   └── ui/                   # M4: EdgeToEdgeHelper, MainActivity, AppFilterActivity, AppFilterAdapter, SettingsActivity, SimulatedAdActivity, SimulatedAdPlayerActivity, SimulatedTonePlayer
        │   └── res/
        │       ├── drawable/             # M1 (icons, shapes)
        │       ├── layout/               # M3 (overlay_blackout.xml), M4 (activity_*.xml, item_app_filter.xml)
        │       ├── mipmap-anydpi-v26/    # M1 (ic_launcher.xml, ic_launcher_round.xml)
        │       ├── values/               # M1 (colors.xml, themes.xml, strings.xml)
        │       ├── values-v28/           # M1 (themes.xml)
        │       └── xml/                  # M1 (accessibility_service_config.xml)
        └── test/java/com/adveil/app/
            ├── data/                     # M1 unit tests
            ├── detection/                # M2 unit tests
            ├── session/                  # M2 unit tests
            ├── runtime/                  # M3 unit & Robolectric tests
            ├── ui/                       # M4 Robolectric UI & Simulator tests
            └── e2e/                      # E2E Testing Track (Tiers 1–4) + M5 Tier 5 Adversarial Tests
```
