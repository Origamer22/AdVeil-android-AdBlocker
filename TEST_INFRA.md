# AdVeil — E2E Opaque-Box Test Infrastructure & Specification (`TEST_INFRA.md`)

**Project:** AdVeil (`com.adveil.app`)  
**Scope:** Requirement-driven, opaque-box 4-tier E2E test architecture & APK binary verification harness  
**Toolchain:** Kotlin `2.0.20`, AGP `8.6.1`, Gradle `8.8`, OpenJDK `21` (JVM bytecode target `17`), `minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`, `buildToolsVersion = "35.0.0"`  
**Headless Execution Environment:** Linux sandbox without Android emulator, system images, `/dev/kvm`, or attached `adb` devices. All automated E2E testing runs headlessly via Pure-JVM JUnit 4, Robolectric `4.14.1` (`@Config(sdk = [35])`), and the standalone Android Build-Tools APK verification harness (`scripts/verify_apk.sh`).  
**Phase Status:** E2E Testing Track — **Phase 1** (Infrastructure & APK Harness). `TEST_READY.md` is intentionally deferred to **Phase 2** after all Kotlin Tier 1–4 E2E test suites under `app/src/test/java/com/adveil/app/e2e/` are authored and compiled against M1–M4.

---

## 1. Purpose, Opaque-Box Principles & Complete 26-Feature Inventory

### 1.1 Opaque-Box Testing Principles
1. **Requirement-Driven:** Every test case traces directly to user requirements in `.agents/teamwork/ORIGINAL_REQUEST.md` and frozen architectural specifications in `PROJECT.md`.
2. **Strict Public Contract Boundary:** E2E tests under `app/src/test/java/com/adveil/app/e2e/` interact exclusively through:
   - Frozen public Kotlin APIs in `PROJECT.md § Interface Contracts`,
   - Public Android component contracts (`Activity`, `AccessibilityService`, `Intent`, `WindowManager.LayoutParams`, `AudioManager`, `SharedPreferences`, XML resources, `AndroidManifest.xml`), and
   - Compiled binary artifacts (`app-debug.apk`, `AdVeil-release.apk`) audited externally via `aapt2`, `apksigner`, `zipalign`, and `dexdump`.
3. **Zero Reflection / Zero Private Coupling:** E2E tests MUST NEVER use reflection into private fields/methods, assert uncontracted helper class names, or hardcode pass outcomes.
4. **Zero-Tolerance Integrity:** No test may be skipped/ignored (`@Ignore`), weakened, or masked. Failure of any single Tier 1–4 assertion or binary check fails the release gate.

### 1.2 Complete 26-Feature Inventory (`F-01` – `F-26`)
Every feature across `ORIGINAL_REQUEST.md` and `PROJECT.md § Feature Inventory` is mapped below with zero omissions:

| Feature ID | Feature Name | Source Requirement (`ORIGINAL_REQUEST.md` / Plan) | Frozen Contract Summary (`PROJECT.md`) | Owning Milestone | E2E Test Group(s) |
|---|---|---|---|---|---|
| **F-01** | Ad SDK Activity Detection (25+ SDKs) | "Auto-detect when an ad opens (works in Unity/Unreal games)" | Exact & prefix recognition in `AdSignatureDatabase` for 25+ Ad SDKs (AdMob, Unity Ads, AppLovin MAX, ironSource/LevelPlay, Vungle/Liftoff, Mintegral, Pangle, Meta AN, Chartboost, InMobi, Fyber/DT, Tapjoy, Moloco, Bigo, StartApp, BidMachine, AdColony, Ogury, Smaato, Amazon APS, Yandex, MobileFuse, MyTarget, PubMatic, Verve) + `SimulatedAdPlayerActivity` (strictly excluding host `SimulatedAdActivity`) | M2 | G1, Tier 3, Tier 4 |
| **F-02** | Generic Ad Activity Regex Fallback | "Auto-detect when an ad opens" | Case-insensitive regex fallback (`WindowClassification.GENERIC_AD_REGEX`) for unknown/obfuscated Ad SDK activities (`AdActivity`, `Reward.*Video`, `RewardedAd`, `Interstitial`, `AdUnit`, `FullscreenAd`, `MraidActivity`, `VastActivity`, etc.) | M2 | G1 |
| **F-03** | Native `"Watch Ad"` Click Detection | "when the user clicks on the button 'Watch Ad' ... + detect native 'Watch Ad' button clicks" | Matches default + custom trigger keywords on `TYPE_VIEW_CLICKED` (length-bounded `<= 80` chars, min custom length `3`, excluding protected system packages) arming a 6s window (`IDLE -> ARMED`) for fullscreen WebView/custom ads | M2 | G1, G4, Tier 3, Tier 4 |
| **F-04** | Protected System Package Exclusions | Safety: never black out Android OS or keyboard screens | `AppConstants.PROTECTED_SYSTEM_PACKAGES` & `LAUNCHER_PACKAGES` + `AdSignatureDatabase.isProtectedSystemPackage()` / `isLauncherPackage()` exclude SystemUI, Settings, `android`, telecom/phone, PermissionController, PackageInstaller, Launchers, and IMEs (`SYSTEM_EXCLUDED`) | M1, M2 | G1, G2, Tier 4 |
| **F-05** | App Scope Filter (`ALL_EXCEPT_EXCLUDED` / `ONLY_ALLOWLISTED`) | "Auto-detect ads across all apps, with an optional per-app allowlist/exclusion toggle" | `AppFilterMode`, `AppPreferences.shouldMonitorPackage()` (always permits built-in simulator when `isEnabled == true`), `setAppActive()` / `isAppActiveInFilter()`, searchable `AppFilterActivity` | M1, M4 | G2, G6, Tier 3 |
| **F-06** | Full-Screen Pure Black Accessibility Overlay | "see a black screen ... no screen display" | `#000000` `TYPE_ACCESSIBILITY_OVERLAY` via `AccessibilityService`'s `WindowManager`; `FLAG_NOT_FOCUSABLE \| FLAG_LAYOUT_IN_SCREEN \| FLAG_LAYOUT_NO_LIMITS \| FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS \| FLAG_KEEP_SCREEN_ON`; API 30+ `fitInsetsTypes = 0` & `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`; API 28–29 `SHORT_EDGES` | M3 | G5, Tier 3 |
| **F-07** | Overlay Content & Escape Button | "Minimal black screen with 'Playing ad in background.', subtle status/timer, and a small escape button ('Show Ad')" | Framework-view layout (`res/layout/overlay_blackout.xml`, zero Material widgets) showing centered `"Playing ad in background."`, subtle elapsed timer & phase subtitle, and bottom `"Show Ad"` escape button (`>= 48dp`) | M3 | G5, Tier 3 |
| **F-08** | Temporary Touch Passthrough | "play in background ... won't even have to interact with the ad" | `BlackoutOverlayManager.withTemporaryTouchPassthrough(durationMs, action)` toggles `FLAG_NOT_TOUCHABLE` solely during synthetic `dispatchGesture` taps while staying visually `#000000`; guaranteed clear on completion, cancellation, `hide()`, and ~250ms failsafe | M3 | G5, Tier 3 |
| **F-09** | Silent `STREAM_MUSIC` Mute & Exact Restore | "play in the background with no sound ... show the user the reward" | Idempotent `AudioMuteController` snapshotting `isStreamMute` + `getStreamVolume`, checking `isVolumeFixed`, muting silently (`flags = 0`, `ADJUST_MUTE` + `setStreamVolume(0)` fallback), preserving pre-existing mute/zero-volume, API 28+ `getStreamMinVolume` guard | M3 | G5, Tier 3, Tier 4 |
| **F-10** | Through-Overlay Window & Node Traversal | "close the ad if there's any X or whatever" (through black screen) | `AccessibilityNodeMapper` queries `service.windows`, selects highest-layer `TYPE_APPLICATION` window skipping `TYPE_ACCESSIBILITY_OVERLAY`, depth-capped (`<= 30`), node-capped (`<= 400`), recycles `AccessibilityNodeInfo` on API `< 33` only and `AccessibilityWindowInfo` always | M3 | G5, Tier 3 |
| **F-11** | Countdown Parsing & Reward-Granted Detection | "When the ad is finished playing ... show the user the reward" | `AdNodeAnalyzer` parses `"Reward in 12s"`, `"0:15"`, `"15s"`, compact top-bar `"15"` (`1..90s`), rejects battery `%`, 24h clocks (`14:35`), scores, `0s`; detects `"Reward granted"` / `"Reward earned"` / `"You can now close"` to override stale countdowns | M2 | G3, Tier 4 |
| **F-12** | Premature-Close `"Lose Reward?"` Dialog Guard | Reward safety before early exit | `AdNodeAnalyzer` detects early-exit warning dialogs (`"lose your reward"`, `"close video?"`, etc.), suppresses `bestCloseCandidate` on that tick, and selects `"Resume"` / `"Continue"` / `"Keep watching"` / `"Cancel"` in `resumeDialogButton` | M2 | G3, G4, Tier 4 |
| **F-13** | Scored Close / Skip / Forward & Corner Heuristic | "automation ... will close the ad if there's any X or whatever" | `AdNodeAnalyzer` ranks SDK close/skip IDs (`+100`), accessible labels (`+85/+70`), and top-corner geometry (`+55/+65`, top 14% H, outer 20% W; `CloseKind.HEURISTIC_CORNER` gated in FSM on `rewardGranted \|\| elapsedSec >= minWaitBeforeHeuristicCloseSec`) while blocking mute/AdChoices/info icons | M2 | G3, G4, Tier 4 |
| **F-14** | Strict CTA Negative Blocklist | "get the user out of it ... won't have to interact" (no accidental store installs) | `AdNodeAnalyzer` hard-rejects CTA nodes (`install`, `download`, `get`, `open`, `play now`, `try now`, `learn more`, `shop now`, `google play`, `cta`, etc.), oversized click-traps (`>35% W` or `>20% H`), invisible, disabled, and invalid-bounds nodes | M2 | G3, Tier 4 |
| **F-15** | Hybrid Multi-Stage Ad Dismissal (`ACTION_CLICK` + `dispatchGesture`) | "close the ad if there's any X or whatever, and will get the user out of it" | `AdActionExecutor` tries `ACTION_CLICK` (walking `<= 3` clickable parents), falls back to clamped `dispatchGesture` tap via passthrough; FSM drives `>>` -> end-card -> `X` with `1500ms` click cooldown and `CLOSING_AD -> AD_PLAYING` transition | M2, M3 | G4, G5, Tier 3, Tier 4 |
| **F-16** | Play Store & Browser Redirect Recovery | Resilient exit when an ad redirects out to store/browser | `AdSignatureDatabase.isRedirectPackage()` recognizes Play Store, Galaxy Store, OEM stores, and mobile browsers; FSM emits throttled `PerformBack` (`>= 1200ms`, max 5 attempts before safe abort to `IDLE`) when `enableStoreRedirectGuard == true` | M2, M3 | G1, G4, Tier 3, Tier 4 |
| **F-17** | Canvas / Playable Ad Fallback (`Back` + Corner Tap) | "works in Unity/Unreal games ... close the ad" | Post-countdown `PerformBack` at `fallbackBackTimeoutSec` (default `38s`) + optional guarded top-corner `TapCornerFallback` (`enableCornerFallback`, default `true`) when no close node exists | M2, M3 | G4, Tier 3, Tier 4 |
| **F-18** | `"Show Ad"` Escape Hatch & Failsafe Timeout | "small escape button ('Show Ad') so you never get stuck" | Immediate `HideOverlay` + `RestoreAudio` on `UserClickedShowAd` with `120s` per-session `escapedSessionKey` suppression (cleared on returning to non-ad host); `maxFailsafeTimeoutSec` (default `90s`) safety exit; immediate exit on Home launcher or Master/Filter disable | M2, M3 | G4, Tier 4 |
| **F-19** | Zero-Idle-Polling Service & Teardown Safety | Battery efficiency & guaranteed teardown | `AdVeilAccessibilityService` runs `750ms` ticker ONLY in `AD_PLAYING`/`CLOSING_AD`; zero polling in `IDLE`; guaranteed `overlay.hide()` + `audio.restoreIfNeeded()` in `onInterrupt()`, `onUnbind()`, `onDestroy()` | M3 | G5, Tier 3, Tier 4 |
| **F-20** | `MainActivity` AMOLED Dashboard & Restricted Settings Guide | Plan §UI & Android 13–15 sideload Accessibility guidance | Live `AccessibilityStatusHelper.getStatus()` banner + `ACTION_ACCESSIBILITY_SETTINGS` deep link, collapsible Android 13–15 Restricted Settings guide + `ACTION_APPLICATION_DETAILS_SETTINGS` deep link, master switch, Ads Hidden & Time Saved stats (`DurationFormatter`), nav cards | M4 | G6, Tier 3 |
| **F-21** | `AppFilterActivity` Searchable App List | "optional per-app allowlist/exclusion toggle" | Launcher app query via `<queries>`, mode toggle (`ALL_EXCEPT_EXCLUDED` / `ONLY_ALLOWLISTED`), live search, uniform switch polarity (ON = active), `DiffUtil` `ListAdapter`, simulator always-active notice | M4 | G6, Tier 3 |
| **F-22** | `SettingsActivity` Automation Controls | Plan §UI & §Preferences | Watch-Ad toggle, sanitized custom trigger keywords (max 30 entries, max 64 chars), Store Redirect Guard toggle, Corner Fallback toggle, bounded sliders (core `3..60`, `10..120`, `20..300`; UI `5..45`, `15..90`, `30..180` with `+5`/`+10` cross-field invariants), Reset Defaults | M1, M4 | G2, G6, Tier 3 |
| **F-23** | Built-in Test Ad Simulator (`SimulatedAdActivity` + `SimulatedAdPlayerActivity`) | Plan §Simulator & on-device testing | Host (`"Watch Ad (+100 Coins)"`, coin balance, optional early `"Lose reward?"` toggle) + 2-stage player (`STREAM_MUSIC` audio tone, 5s countdown, bait `"Install Now"` CTA, `>>` forward button, 2s end card, `X` `ad_close`, `+100 Coins` reward return) | M4 | G6, Tier 3, Tier 4 |
| **F-24** | AMOLED Material 3 Theme, Adaptive Icon & Android 15 Edge-to-Edge | Plan §UI & `targetSdk 35` | `Theme.AdVeil` (`#000000` surface), adaptive vector launcher icon (`mipmap-anydpi-v26`), `EdgeToEdgeHelper` (`enableEdgeToEdge` + `WindowInsetsCompat`) across all 5 Activities | M1, M4 | G6, G7 |
| **F-25** | Manifest, Accessibility Config & ProGuard/R8 Preservation | Plan §Build & Release R8 safety | `AndroidManifest.xml` (`BIND_ACCESSIBILITY_SERVICE`, `exported="true"`, 5 Activities, `<queries>`, zero forbidden permissions), `res/xml/accessibility_service_config.xml`, `app/proguard-rules.pro` keeping Service, Activities (`SimulatedAdPlayerActivity`), persisted enums (`AppFilterMode`), ViewBinding | M1, M3, M4 | G7, Tier 4 (`verify_apk.sh`) |
| **F-26** | Signed Debug & Release APKs + 4-Tier Opaque-Box E2E Suite + Verification | "Make an APK file app" & Plan §Verification | Gradle 8.8 wrapper, PKCS12 release keystore, `app-debug.apk` & `AdVeil-release.apk`, Tier 1–4 E2E suite, Tier 5 Adversarial Hardening, `scripts/verify_apk.sh` (`aapt2`, `apksigner`, `zipalign`, `dexdump`), `lintDebug`, `walkthrough.md` | M1, E2E, M5 | G7, Tier 4 (`verify_apk.sh`) |

---

## 2. Frozen Public Interface Contracts & Discrepancy Resolutions (`D-01` – `D-13`)

### 2.1 Frozen Public Contracts (`PROJECT.md § Interface Contracts`)
All Phase 2 E2E suites MUST compile and run strictly against these frozen public symbols:

- **`com.adveil.app.data` (M1):**
  - `object AppConstants`: `ADVEIL_PACKAGE = "com.adveil.app"`, `SIMULATED_AD_HOST_CLASS = "com.adveil.app.ui.SimulatedAdActivity"`, `SIMULATED_AD_PLAYER_CLASS = "com.adveil.app.ui.SimulatedAdPlayerActivity"`, `LAUNCHER_PACKAGES: Set<String>`, `PROTECTED_SYSTEM_PACKAGES: Set<String>`.
  - `enum class AppFilterMode { ALL_EXCEPT_EXCLUDED, ONLY_ALLOWLISTED }`.
  - `data class AutomationConfig(isEnabled = true, appFilterMode = ALL_EXCEPT_EXCLUDED, excludedPackages = emptySet(), allowlistedPackages = emptySet(), detectWatchAdClicks = true, customTriggerKeywords = emptyList(), minWaitBeforeHeuristicCloseSec = 15, fallbackBackTimeoutSec = 38, maxFailsafeTimeoutSec = 90, enableCornerFallback = true, enableStoreRedirectGuard = true)`.
  - `class AppPreferences(private val prefs: SharedPreferences)`: properties matching `AutomationConfig` + `adsHiddenCount: Long`, `totalSecondsHidden: Long`, `simulatorCoins: Int`; methods `getAutomationConfig()`, `shouldMonitorPackage(packageName, className = null)`, `setAppActive(packageName, active)`, `isAppActiveInFilter(packageName)`, `recordAdHidden(durationSec)`, `resetAutomationDefaults()`; companion `PREFS_NAME = "adveil_prefs"`, `from(context)`, `sanitizeKeywords(raw)`.
  - `object DurationFormatter`: `format(totalSeconds: Long): String`.
- **`com.adveil.app.detection` (M2):**
  - `data class NodeBounds(left, top, right, bottom)` (`width`, `height`, `centerX`, `centerY`, `isValid`).
  - `data class UiNodeSnapshot(nodeId = 0, text = null, contentDescription = null, viewIdResourceName = null, className = null, packageName = null, bounds = NodeBounds(0, 0, 0, 0), isClickable = false, isEnabled = true, isVisibleToUser = true)`.
  - `enum class WindowClassification { KNOWN_AD_EXACT, KNOWN_AD_PREFIX, GENERIC_AD_REGEX, REDIRECT_TARGET, SYSTEM_EXCLUDED, NORMAL_APP }`.
  - `object AdSignatureDatabase`: `classifyWindow(packageName, className)`, `isKnownAdWindow(packageName, className)`, `isRedirectPackage(packageName)`, `isProtectedSystemPackage(packageName)`, `isLauncherPackage(packageName)`, `isWatchAdTriggerText(text, contentDescription = null, customKeywords = emptyList())`.
  - `enum class CloseKind { CLOSE, SKIP, FORWARD, HEURISTIC_CORNER }`.
  - `data class CloseCandidate(node, score, kind, reason)`.
  - `data class AdAnalysisResult(hasActiveCountdown = false, remainingSeconds = null, rewardGranted = false, resumeDialogButton = null, bestCloseCandidate = null, hasFullscreenWebView = false)`.
  - `class AdNodeAnalyzer`: 3-arg `analyze(nodes: List<UiNodeSnapshot>, screenWidth: Int, screenHeight: Int): AdAnalysisResult`.
- **`com.adveil.app.session` (M2):**
  - `enum class AdSessionState { IDLE, ARMED, AD_PLAYING, CLOSING_AD }`.
  - `sealed class AdSessionEvent`: `WatchAdClicked(packageName, isAppAllowed, nowMs)`, `WindowStateChanged(packageName, className, isKnownAd, isRedirectTarget, isSystemExcluded, isLauncher, isAppAllowed, nowMs)`, `UiSnapshotAnalyzed(analysis, screenWidth, screenHeight, nowMs)`, `Tick(nowMs)`, `UserClickedShowAd(nowMs)`, `MasterToggleChanged(enabled, nowMs)`, `AppFilterChanged(isCurrentAppAllowed, nowMs)`, `ServiceInterruptedOrDestroyed(nowMs)`.
  - `sealed class AdSessionCommand`: `ShowOverlay(statusText, elapsedSec)`, `UpdateOverlay(statusText, elapsedSec)`, `HideOverlay`, `MuteAudio`, `RestoreAudio`, `ClickNode(node, reason)`, `PerformBack(reason)`, `TapCornerFallback(x, y, reason)`, `RecordAdCompleted(durationSec, hostPackage)`.
  - `class AdSessionStateMachine(private val configProvider: () -> AutomationConfig)`: `currentState`, `currentHostPackage`, `currentAdActivityClass`, `onEvent(event): List<AdSessionCommand>`.
- **`com.adveil.app.service`, `.overlay`, `.audio`, `.automation`, `.ui` (M3 & M4):**
  - `enum class ServiceStatus { ACTIVE, PAUSED, SERVICE_DISABLED, SERVICE_DISCONNECTED }`.
  - `object AccessibilityStatusHelper`: `isServiceEnabledInSettings(context)`, `isServiceConnected()`, `getStatus(context, isMasterEnabled)`, `openAccessibilitySettings(context)`, `openAppDetailsSettings(context)`.
  - `AdVeilAccessibilityService.companion`: `isConnected: Boolean`, `notifyPreferencesChanged()`.
  - Public runtime & UI classes: `BlackoutOverlayManager`, `AudioMuteController`, `AdActionExecutor`, `AccessibilityNodeMapper`, `MainActivity`, `AppFilterActivity`, `SettingsActivity`, `SimulatedAdActivity`, `SimulatedAdPlayerActivity`.

### 2.2 Discrepancy & Empirical Tooling Resolutions (`D-01` – `D-13`)
`PROJECT.md § Interface Contracts` plus empirical probing of Android SDK `build-tools/35.0.0` resolve all 13 discrepancies:

| ID | Discrepancy / Ambiguity | Authoritative Resolution Enforced by E2E Suite & Harness |
|---|---|---|
| **D-01** | Simulator host vs. player Activity | 5 Activities are registered in `AndroidManifest.xml` (`MainActivity`, `AppFilterActivity`, `SettingsActivity`, `SimulatedAdActivity`, `SimulatedAdPlayerActivity`). `AdSignatureDatabase` classifies `SimulatedAdPlayerActivity` as `KNOWN_AD_EXACT` and host `SimulatedAdActivity` as `NORMAL_APP` (host must NEVER black out). |
| **D-02** | Simulator close/forward view IDs | `ad_close` is the canonical Stage 2 close resource ID per `PROJECT.md`. Stage 1 `>>` and Stage 2 `X` are verified through accessible labels (`>>`/`Next`, `X`/`Close ad`) and `AdNodeAnalyzer` scoring rather than coupling to non-contract internal view IDs. |
| **D-03** | `AdNodeAnalyzer.analyze()` arity | Strictly 3-arg `analyze(nodes, screenWidth, screenHeight)`. `CloseKind.HEURISTIC_CORNER` elapsed-time gating (`minWaitBeforeHeuristicCloseSec`) is enforced in `AdSessionStateMachine`. |
| **D-04** | `AdSessionEvent` constructor signatures | Strictly use `WatchAdClicked(packageName, isAppAllowed, nowMs)` and 8-arg `WindowStateChanged(packageName, className, isKnownAd, isRedirectTarget, isSystemExcluded, isLauncher, isAppAllowed, nowMs)`. |
| **D-05** | `AccessibilityStatusHelper` & service state flag | Strictly use 2-arg `AccessibilityStatusHelper.getStatus(context, isMasterEnabled)` and `AdVeilAccessibilityService.isConnected`. |
| **D-06** | Window classification enum name | Strictly use `WindowClassification`. |
| **D-07** | Display cutout mode on API 30+ | Under `@Config(sdk = [35])`, assert `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` and `fitInsetsTypes == 0`; on API 28–29 (if tested), `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`. |
| **D-08** | Restricted Settings guide step count | Assert opaque-box behavior: collapsible card auto-expanded on API `>= 33` when service disabled, containing `"Allow restricted settings"` guidance and a working `"Open App Info"` (`ACTION_APPLICATION_DETAILS_SETTINGS`) deep link — never assert exact step count text. |
| **D-09** | `ARMED -> AD_PLAYING` fullscreen WebView path | Test BOTH trigger paths after `WatchAdClicked`: (a) `WindowStateChanged(isKnownAd = true)` within 6s, and (b) `UiSnapshotAnalyzed(hasFullscreenWebView = true)` within 6s, plus exact 6s TTL expiry back to `IDLE`. |
| **D-10** | `SimulatedTonePlayer` audio backend | Verify opaque-box behavior (`STREAM_MUSIC`, no crash in headless Robolectric, clean release on destroy) without asserting internal `AudioTrack` vs. `ToneGenerator` implementation. |
| **D-11** | Core clamping bounds vs. UI slider bounds | Tier 2 `AppPreferences` BVA tests core clamping (`minWait`: `3..60`, `fallbackBack`: `10..120` `>= minWait+5`, `maxFailsafe`: `20..300` `>= fallbackBack+10`). Tier 3 `SettingsActivity` UI tests operate within UI slider ranges (`5..45`, `15..90`, `30..180`). |
| **D-12** | E2E vs. milestone unit test placement | All opaque-box Tier 1–4 E2E suites live strictly under `app/src/test/java/com/adveil/app/e2e/` (`package com.adveil.app.e2e`); M1–M4 own `data/`, `detection/`, `session/`, `runtime/`, `ui/`. |
| **D-13** | Build-tools 35.0.0 & AGP 8.6.1 APK verification traps | Empirically verified against `/opt/android-sdk/build-tools/35.0.0`: (1) `aapt2 dump badging` emits `minSdkVersion:'26'` (not legacy `sdkVersion:'26'`) — match `^(minSdkVersion\|sdkVersion):'26'$`; (2) AGP 8.6.1 defaults to `--shorten-resource-paths`, renaming `res/xml/accessibility_service_config.xml` to e.g. `res/-N.xml` in `AdVeil-release.apk` — resolve `@0x...` from `<service>/<meta-data>` via `aapt2 dump resources` to verify `xml/accessibility_service_config` and retrieve the exact packaged XML path; (3) AndroidX auto-merges `com.adveil.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` — ban the 4 forbidden permissions explicitly rather than requiring zero `<uses-permission>` entries; (4) R8 (`isMinifyEnabled = true`) preserves manifest-referenced/kept classes in `AdVeil-release.apk` — Check 7 verifies all 6 core component descriptors (`AdVeilAccessibilityService` + 5 Activities including `SimulatedAdPlayerActivity`) across all `classes*.dex` entries. |

---

## 3. Feature Group Decomposition (`G1` – `G7`) & 4-Tier Methodology

### 3.1 Feature Groups
All 26 features are partitioned into 7 cohesive test groups:

| Group | Name | Covered Features | E2E Suite File (`app/src/test/java/com/adveil/app/e2e/`) | Runner Mode |
|---|---|---|---|---|
| **G1** | Ad Detection, System Exclusions & Trigger Matching | `F-01`, `F-02`, `F-03`, `F-04` | `AdDetectionE2eTest.kt` | Pure JVM (JUnit 4) |
| **G2** | Preferences, App Scope Filtering & Timing Validation | `F-05`, `F-22` (data) | `PreferencesAndScopeE2eTest.kt` | Pure JVM / Robolectric |
| **G3** | Node Analysis, Countdown, Reward Dialog & CTA Safety | `F-11`, `F-12`, `F-13`, `F-14` | `AdNodeAnalysisE2eTest.kt` | Pure JVM (JUnit 4) |
| **G4** | Session FSM, Multi-Stage Dismissal, Redirect & Fallbacks | `F-15`, `F-16`, `F-17`, `F-18` | `SessionLifecycleE2eTest.kt` | Pure JVM (JUnit 4) |
| **G5** | Accessibility Overlay, Silent Audio, Traversal & Service Runtime | `F-06`, `F-07`, `F-08`, `F-09`, `F-10`, `F-19` | `AccessibilityRuntimeE2eTest.kt` | Robolectric (`@Config(sdk = [35])`) |
| **G6** | Companion UI, Settings, Edge-to-Edge & Test Ad Simulator | `F-20`, `F-21`, `F-22` (UI), `F-23`, `F-24` | `CompanionUiAndSimulatorE2eTest.kt` | Robolectric (`@Config(sdk = [35])`) |
| **G7** | Packaging, Manifest, Accessibility XML, R8 & Signed APKs | `F-25`, `F-26` | `ManifestAndResourcesE2eTest.kt` + `scripts/verify_apk.sh` | Robolectric + Shell (`build-tools/35.0.0`) |

### 3.2 4-Tier Opaque-Box Verification Pyramid
| Tier | Focus | Quantitative Coverage Target | Artifacts |
|---|---|---|---|
| **Tier 1** | Isolated Feature Coverage (Happy Path) | `>= 5` tests/group across all 7 groups (**41 named tests**, 26/26 features covered) | `G1`–`G7` suites |
| **Tier 2** | Boundary Value Analysis (BVA), Edge & Negative Cases | `>= 5` tests/group across all 7 groups (**44 named tests**) | `G1`–`G7` suites |
| **Tier 3** | Cross-Feature Combinations & Integration | **18-case 100% 2-way pairwise matrix** (`152/152` pairs, 0 uncovered) + 2 Robolectric integration suites | `PairwiseCombinationsE2eTest.kt`, `CompanionUiIntegrationE2eTest.kt`, `ServiceRuntimeIntegrationE2eTest.kt` |
| **Tier 4** | Real-World End-to-End Workloads & APK Binary Verification | **7 multi-stage real-world workloads** + **8-category APK binary verifier** on debug & release APKs | `RealWorldWorkloadsE2eTest.kt`, `scripts/verify_apk.sh` |

*(Note: Tier 5 White-Box Adversarial Hardening is executed subsequently in M5 Phase 2 after 100% of Tiers 1–4 pass.)*

---

## 4. Tier 1 — Feature Coverage (41 Isolated Happy-Path Tests)

### G1 — `AdDetectionE2eTest.kt` (6 tests)
- `T1-G1-01` (`F-01`): All 25+ major Ad SDK exact activity signatures (AdMob, Unity Ads, AppLovin MAX, ironSource, Vungle/Liftoff, Mintegral, Pangle, Meta AN, Chartboost, InMobi, Fyber/DT, Tapjoy, Moloco, Bigo, StartApp, BidMachine, AdColony, Ogury, Smaato, Amazon APS, Yandex, MobileFuse, MyTarget, PubMatic, Verve) return `WindowClassification.KNOWN_AD_EXACT` and `isKnownAdWindow == true`.
- `T1-G1-02` (`F-01`): Ad SDK package prefix matching recognizes subclass/obfuscated ad activities under known SDK prefixes as `KNOWN_AD_PREFIX`.
- `T1-G1-03` (`F-01`): Built-in simulator player `com.adveil.app.ui.SimulatedAdPlayerActivity` classifies as `KNOWN_AD_EXACT` while host `com.adveil.app.ui.SimulatedAdActivity` classifies as `NORMAL_APP`.
- `T1-G1-04` (`F-02`): Unknown SDK activities matching generic ad patterns (`RewardedVideoActivity`, `InterstitialAdActivity`, `FullscreenAdActivity`, `MraidActivity`, `VastActivity`, `AdUnitActivity`) classify as `GENERIC_AD_REGEX`.
- `T1-G1-05` (`F-03`): Default native `"Watch Ad"` phrases (`"Watch Ad (+100 Coins)"`, `"Watch Video"`, `"Watch to Earn"`, `"Free Reward"`) and user `customTriggerKeywords` match via text or `contentDescription`.
- `T1-G1-06` (`F-04`, `F-16`): Protected system packages (`com.android.systemui`, `com.android.settings`, launchers, IMEs) classify as `SYSTEM_EXCLUDED`, and Play Store/Galaxy Store/mobile browsers classify as `REDIRECT_TARGET`.

### G2 — `PreferencesAndScopeE2eTest.kt` (6 tests)
- `T1-G2-01` (`F-05`, `F-22`): Fresh `AppPreferences` returns exact default `AutomationConfig` (`isEnabled=true`, `ALL_EXCEPT_EXCLUDED`, `detectWatchAdClicks=true`, `minWait=15`, `fallbackBack=38`, `maxFailsafe=90`, `enableCornerFallback=true`, `enableStoreRedirectGuard=true`).
- `T1-G2-02` (`F-05`): `ALL_EXCEPT_EXCLUDED` mode monitors unlisted third-party games and blocks packages added to `excludedPackages`.
- `T1-G2-03` (`F-05`): `ONLY_ALLOWLISTED` mode monitors only packages in `allowlistedPackages` and blocks all others.
- `T1-G2-04` (`F-05`): Uniform switch polarity helpers (`setAppActive` / `isAppActiveInFilter`) map ON = monitored consistently across both `ALL_EXCEPT_EXCLUDED` and `ONLY_ALLOWLISTED`.
- `T1-G2-05` (`F-05`, `F-23`): `shouldMonitorPackage(ADVEIL_PACKAGE, SIMULATED_AD_PLAYER_CLASS)` and `(ADVEIL_PACKAGE, SIMULATED_AD_HOST_CLASS)` return `true` when `isEnabled == true` regardless of filter mode, while `MainActivity` returns `false`.
- `T1-G2-06` (`F-20`, `F-22`): `recordAdHidden(durationSec)` monotonically accumulates `adsHiddenCount` & `totalSecondsHidden`; `DurationFormatter.format()` formats seconds/minutes/hours (`"0s"`, `"45s"`, `"2m 15s"`, `"1h 05m"`); `resetAutomationDefaults()` restores defaults without clearing stats.

### G3 — `AdNodeAnalysisE2eTest.kt` (6 tests)
- `T1-G3-01` (`F-11`): Parses active countdown formats (`"Reward in 12s"`, `"0:15"`, `"15s"`, `"Skip in 5"`, compact top-bar `"15"`) into `hasActiveCountdown = true` + accurate `remainingSeconds`.
- `T1-G3-02` (`F-11`): Detects `"Reward granted"`, `"Reward earned"`, `"You can now close"` (`rewardGranted = true`) and overrides stale countdown text.
- `T1-G3-03` (`F-12`): Detects `"You will lose your reward if you close now"` dialog, returns `"Resume"` / `"Continue"` / `"Keep watching"` / `"Cancel"` as `resumeDialogButton`, and suppresses `bestCloseCandidate`.
- `T1-G3-04` (`F-13`): Ranks known SDK close/skip/forward resource IDs (`al_close`, `ia_tv_close_button`, `mraid_close`, `tt_video_ad_close`, `mbridge_iv_close`, `vungle_close`, `ad_close`) highest (`score >= 100`).
- `T1-G3-05` (`F-13`): Ranks accessible labels (`Close`, `Close ad`, `Skip`, `X`, `✕`, `>>`, `»`) into accurate `CloseKind` (`CLOSE`, `SKIP`, `FORWARD`) and ranks unlabeled compact top-right corner icon as `HEURISTIC_CORNER`.
- `T1-G3-06` (`F-14`): Hard-rejects CTA nodes (`"Install Now"`, `"Download"`, `"Get"`, `"Open"`, `"Play Now"`, `"Learn More"`, `"Google Play"`) so they are never returned as `bestCloseCandidate`.

### G4 — `SessionLifecycleE2eTest.kt` (6 tests)
- `T1-G4-01` (`F-15`): Direct known Ad SDK launch (`IDLE -> AD_PLAYING`) emits `[MuteAudio, ShowOverlay]` once; returning to host game (`-> IDLE`) emits `[HideOverlay, RestoreAudio, RecordAdCompleted]`.
- `T1-G4-02` (`F-03`): Native `"Watch Ad"` click (`IDLE -> ARMED`) followed within 6s by known ad or `UiSnapshotAnalyzed(hasFullscreenWebView = true)` transitions `ARMED -> AD_PLAYING`.
- `T1-G4-03` (`F-15`): Multi-stage dismissal (`>>` forward click -> `CLOSING_AD` -> end-card countdown -> `AD_PLAYING` -> `X` close click -> host return -> `IDLE`) respects `1500ms` click cooldown.
- `T1-G4-04` (`F-12`): `"Lose reward?"` dialog analysis during `AD_PLAYING` emits `ClickNode(resumeDialogButton)` and suppresses close actions.
- `T1-G4-05` (`F-16`): Store/browser redirect (`isRedirectTarget = true`) with `enableStoreRedirectGuard = true` emits `PerformBack` while keeping overlay visible & audio muted.
- `T1-G4-06` (`F-17`, `F-18`): Post-countdown canvas fallback emits `PerformBack` at `fallbackBackTimeoutSec`, then `TapCornerFallback` when `enableCornerFallback = true`; `"Show Ad"` escape immediately emits `[HideOverlay, RestoreAudio]` and suppresses same-session re-trigger.

### G5 — `AccessibilityRuntimeE2eTest.kt` (6 tests — Robolectric `@Config(sdk = [35])`)
- `T1-G5-01` (`F-06`, `F-07`): `BlackoutOverlayManager.show()` inflates `overlay_blackout.xml` cleanly from an `AccessibilityService` context (zero `InflateException`), attaches a `#000000` `TYPE_ACCESSIBILITY_OVERLAY` window with `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS | FLAG_KEEP_SCREEN_ON`, `fitInsetsTypes == 0`, and `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`, displaying `"Playing ad in background."` and `"Show Ad"`.
- `T1-G5-02` (`F-08`): `withTemporaryTouchPassthrough()` adds `FLAG_NOT_TOUCHABLE` during action dispatch and clears it cleanly upon completion while keeping overlay visible and opaque.
- `T1-G5-03` (`F-09`): `AudioMuteController.muteIfNeeded()` silences `STREAM_MUSIC` with `flags = 0` and `restoreIfNeeded()` restores exact prior volume.
- `T1-G5-04` (`F-10`): `AccessibilityNodeMapper` selects the highest-layer `TYPE_APPLICATION` window from `windows`, skips `TYPE_ACCESSIBILITY_OVERLAY`, and maps visible nodes into `UiNodeSnapshot` entries.
- `T1-G5-05` (`F-15`): `AdActionExecutor` executes `ACTION_CLICK` on clickable target (or clickable ancestor `<= 3` levels up) and invokes `performGlobalAction(GLOBAL_ACTION_BACK)`.
- `T1-G5-06` (`F-19`, `F-20`): `AccessibilityStatusHelper.getStatus()` accurately reports `ACTIVE`, `PAUSED`, `SERVICE_DISABLED`, and `SERVICE_DISCONNECTED`; `AdVeilAccessibilityService` starts with zero polling in `IDLE` and cleans up in `onInterrupt()`/`onDestroy()`.

### G6 — `CompanionUiAndSimulatorE2eTest.kt` (6 tests — Robolectric `@Config(sdk = [35])`)
- `T1-G6-01` (`F-20`, `F-24`): `MainActivity` launches cleanly with AMOLED `#000000` theme, displays Accessibility status banner, master toggle bound to `AppPreferences.isEnabled`, formatted stats card, and 3 navigation cards launching `AppFilterActivity`, `SettingsActivity`, and `SimulatedAdActivity`.
- `T1-G6-02` (`F-20`): `MainActivity` Restricted Settings guide is auto-expanded on API 33–35 when service is disabled, contains `"Allow restricted settings"` instructions, and its `"Open App Info"` button emits `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` for `package:com.adveil.app`.
- `T1-G6-03` (`F-21`): `AppFilterActivity` switches between `ALL_EXCEPT_EXCLUDED` and `ONLY_ALLOWLISTED`, filters apps live by search query, and persists per-app switch toggles with uniform ON = active polarity.
- `T1-G6-04` (`F-22`): `SettingsActivity` toggles `detectWatchAdClicks`, `enableStoreRedirectGuard`, `enableCornerFallback`, persists sanitized custom keywords and bounded slider values, and resets defaults via Reset action.
- `T1-G6-05` (`F-23`): `SimulatedAdActivity` displays `"Watch Ad (+100 Coins)"`, launches `SimulatedAdPlayerActivity`, and increments coin balance by `+100 Coins` on `RESULT_OK`.
- `T1-G6-06` (`F-23`): `SimulatedAdPlayerActivity` runs Stage 1 (5s countdown + bait `"Install Now"` CTA -> `"Reward granted"` + `>>`) -> Stage 2 (2s end card -> `ad_close` `X` button) and finishes with `RESULT_OK` + `+100` reward extras without crashing on headless audio.

### G7 — `ManifestAndResourcesE2eTest.kt` (5 tests — Robolectric `@Config(sdk = [35])`)
- `T1-G7-01` (`F-25`): Packaged manifest registers `AdVeilAccessibilityService` with `BIND_ACCESSIBILITY_SERVICE`, `exported = true`, `AccessibilityService` intent filter, and `@xml/accessibility_service_config`.
- `T1-G7-02` (`F-25`): All 5 Activities (`MainActivity` `exported=true` launcher; `AppFilterActivity`, `SettingsActivity`, `SimulatedAdActivity`, `SimulatedAdPlayerActivity` `exported=false`) are registered cleanly.
- `T1-G7-03` (`F-25`): Requested permissions list contains ZERO forbidden permissions (`INTERNET`, `QUERY_ALL_PACKAGES`, `SYSTEM_ALERT_WINDOW`, `RECORD_AUDIO`).
- `T1-G7-04` (`F-25`): `res/xml/accessibility_service_config.xml` parses cleanly with `canRetrieveWindowContent=true`, `canPerformGestures=true`, required event types, and required flags.
- `T1-G7-05` (`F-24`): Adaptive launcher icon (`mipmap/ic_launcher`, `mipmap/ic_launcher_round`), `Theme.AdVeil`, and `res/layout/overlay_blackout.xml` (containing `"Playing ad in background."` and `"Show Ad"`, no Material widgets) resolve cleanly.

---

## 5. Tier 2 — Boundary & Corner Cases (44 BVA & Negative Tests)

### G1 — Detection BVA & Negative (6 tests)
- `T2-G1-01`: Null, empty, and whitespace-only `packageName`/`className` never throw and return `NORMAL_APP`.
- `T2-G1-02`: System-package exclusion takes precedence even when class name matches generic ad regex (e.g., `com.android.settings` + `AdActivity` -> `SYSTEM_EXCLUDED`, NEVER ad).
- `T2-G1-03`: Non-ad SDK utility/consent/debug classes (`PrivacyPolicyActivity`, `ConsentActivity`, `DebugActivity`, `TestSuiteActivity`) under ad SDK prefixes are NOT falsely classified as ads.
- `T2-G1-04`: Watch-Ad click negative boundaries: text `> 80` chars rejected; custom keyword `< 3` chars ignored; clicks inside system packages or AdVeil non-simulator screens rejected.
- `T2-G1-05`: Case-insensitivity & whitespace boundaries on generic ad regex and Watch-Ad triggers (`"WATCH AD"`, `"wAtCh vIdEo"`, padded custom keywords).
- `T2-G1-06`: Host vs. player boundary: `SimulatedAdActivity` never triggers ad detection, while `SimulatedAdPlayerActivity` always returns `KNOWN_AD_EXACT`.

### G2 — Preferences & Validation BVA & Negative (7 tests)
- `T2-G2-01`: `minWaitBeforeHeuristicCloseSec` BVA: below-min (`-5`, `0`, `2`) -> clamped `3`; exact bounds (`3`, `60`) preserved; above-max (`61`, `999`) -> clamped `60`.
- `T2-G2-02`: `fallbackBackTimeoutSec` BVA: below-min (`0`, `9`) -> clamped `10` (or `minWait + 5`); above-max (`121`, `500`) -> clamped `120`; cross-field invariant enforces `fallbackBack >= minWait + 5`.
- `T2-G2-03`: `maxFailsafeTimeoutSec` BVA: below-min (`0`, `19`) -> clamped `20` (or `fallbackBack + 10`); above-max (`301`, `9999`) -> clamped `300`; cross-field invariant enforces `maxFailsafe >= fallbackBack + 10`.
- `T2-G2-04`: Corrupt/unknown `app_filter_mode` string in `SharedPreferences` falls back safely to `ALL_EXCEPT_EXCLUDED`; corrupted out-of-range stored ints are re-clamped on read.
- `T2-G2-05`: `sanitizeKeywords()` extremes: empty, commas/newlines only, case-insensitive duplicates, `> 30` keywords (capped at `30`), `> 64`-char keyword, special whitespace.
- `T2-G2-06`: `recordAdHidden(-10)` & `recordAdHidden(0)` never decrement counters or produce negative `totalSecondsHidden`; `DurationFormatter.format(-5)` / `0` / `59` / `60` / `3600` / `3661` boundary formatting.
- `T2-G2-07`: `excludedPackages` / `allowlistedPackages` return defensive copies; `isEnabled == false` causes `shouldMonitorPackage()` to return `false` for ALL packages including `SimulatedAdPlayerActivity`.

### G3 — Node Analysis BVA & Negative (7 tests)
- `T2-G3-01`: Countdown numeric boundaries: `"0s"`, `"0:00"`, `"0"` -> `hasActiveCountdown = false`; `"1s"` & `"90s"` / `"1:30"` -> `true`; `"91s"`, `"1:31"`, `"999s"` -> `false`.
- `T2-G3-02`: Countdown false-positive rejections: battery `"85%"`, 24h clock `"14:35"` / `"12:05"`, game HUD `"Score: 25"`, `"Coins: 15"`, bare `"15"` outside top 18% of screen or with oversized bounds.
- `T2-G3-03`: Corner geometry exact boundaries on `1080x2400`: node at exact `14% H` / `20% W` vs `15% H` / `25% W` (rejected); width `< 16px` or `> 18% W` rejected; extreme aspect ratio (`< 0.4` or `> 2.5`) rejected; top-right beats top-left on tie.
- `T2-G3-04`: Mute / AdChoices / info / privacy / feedback / replay buttons in top corners (`tt_top_mute`, `"AdChoices"`, `"Why this ad"`, `"Mute"`, `"Info"`) are strictly rejected even when compact and clickable.
- `T2-G3-05`: Oversized click-trap rejection: node labeled `"Close"` or `"X"` covering `> 35%` screen width or `> 20%` screen height is rejected; invisible (`isVisibleToUser=false`), disabled (`isEnabled=false`), or invalid bounds (`right <= left` / `bottom <= top`) are rejected.
- `T2-G3-06`: CTA masquerading & tie-breaking: node with text `"Install X"` or ID `ad_call_to_action` rejected; when both `ad_close` and `"Install Now"` exist, only `ad_close` is selected.
- `T2-G3-07`: Premature-exit dialog negative labels: `"Close video? You will lose your reward [Close Anyway] [Cancel]"` selects `[Cancel]` and NEVER `[Close Anyway]` / `[Exit]` / `[Leave]` / `[Confirm]`; empty node list or `screenWidth <= 0` returns safe empty `AdAnalysisResult`.

### G4 — Session FSM BVA & Negative (7 tests)
- `T2-G4-01`: `ARMED` exact 6s TTL boundary: event at `5999ms` still triggers `AD_PLAYING`; `Tick` at `6000ms` expires `ARMED -> IDLE` with empty command list.
- `T2-G4-02`: `HEURISTIC_CORNER` exact `minWaitBeforeHeuristicCloseSec` boundary: suppressed at `elapsedSec = 14` (without `rewardGranted`), permitted at `elapsedSec = 15` (or immediately if `rewardGranted = true`).
- `T2-G4-03`: Click cooldown exact `1500ms` boundary: second `UiSnapshotAnalyzed` at `+1499ms` emits NO duplicate `ClickNode`; at `+1500ms` emits next `ClickNode`.
- `T2-G4-04`: Redirect throttle (`>= 1200ms`) & max-5-attempts loop-abort boundary: attempts 1..5 emit `PerformBack`; attempt 6 aborts safely to `IDLE` with `[HideOverlay, RestoreAudio]`.
- `T2-G4-05`: `"Show Ad"` escape 120s TTL suppression boundary: same ad re-event at `+119_999ms` stays `IDLE`; at `+120_000ms` (or after host return clears key) engages normally.
- `T2-G4-06`: Failsafe timeout exact `maxFailsafeTimeoutSec` boundary: stays active at `89s`, aborts to `IDLE` + `[HideOverlay, RestoreAudio]` + sets `escapedSessionKey` at `90s`; short `< 2s` ad exit does NOT emit `RecordAdCompleted`.
- `T2-G4-07`: Strict 1:1 `ShowOverlay`/`MuteAudio` <-> `HideOverlay`/`RestoreAudio` symmetry under rapid duplicate events, transient SystemUI flicker (stays active), Home launcher switch (exits immediately), and `IDLE` no-op teardown.

### G5 — Accessibility Runtime BVA & Negative (6 tests — Robolectric)
- `T2-G5-01`: `AudioMuteController` preserves pre-existing muted state (`isStreamMute == true`) AND `volume == 0` — never unmutes or raises volume on restore.
- `T2-G5-02`: `AudioMuteController` idempotency: repeated `muteIfNeeded()` does NOT overwrite saved volume; repeated `restoreIfNeeded()` is a safe no-op; `isVolumeFixed == true` bails safely without throwing.
- `T2-G5-03`: `BlackoutOverlayManager` idempotent `show()`/`hide()` and `BadTokenException` resilience; touch passthrough failsafe timer guarantees `FLAG_NOT_TOUCHABLE` is cleared even if action throws or gesture is cancelled.
- `T2-G5-04`: `AccessibilityNodeMapper` enforces depth cap (`<= 30`) and node cap (`<= 400`) on pathological deep/wide node trees without `StackOverflowError` or OOM.
- `T2-G5-05`: `AdActionExecutor` clamps out-of-bounds/negative gesture coordinates inside display bounds and handles `ACTION_CLICK` returning `false` gracefully.
- `T2-G5-06`: `AccessibilityStatusHelper` handles `null`/malformed `ENABLED_ACCESSIBILITY_SERVICES` settings strings, short vs. full flattened component names, and missing Settings intent handler (`ActivityNotFoundException`).

### G6 — Companion UI & Simulator BVA & Negative (6 tests — Robolectric)
- `T2-G6-01`: `SettingsActivity` cross-field slider auto-nudging: raising `minWait` above `fallbackBack - 5` auto-advances `fallbackBack` (and transitively `maxFailsafe >= fallbackBack + 10`).
- `T2-G6-02`: `AppFilterActivity` empty search result renders empty-state view cleanly and excludes `com.adveil.app` and protected system packages from toggleable rows.
- `T2-G6-03`: `SimulatedAdPlayerActivity` premature Back press shows `"Lose reward?"` dialog; tapping `"Close"` exits with `RESULT_CANCELED` and `SimulatedAdActivity` awards `0` coins.
- `T2-G6-04`: `SimulatedAdPlayerActivity` optional `"Simulate early 'Lose Reward?' prompt"` toggle pops modal at t=2s; tapping `"Resume"` preserves countdown and finishes with `+100 Coins`.
- `T2-G6-05`: `SimulatedAdPlayerActivity` destroyed mid-countdown cleanly cancels timers and releases `SimulatedTonePlayer` without leaking handlers or crashing.
- `T2-G6-06`: `MainActivity` displays correct UI states for all 4 `ServiceStatus` values (`ACTIVE`, `PAUSED`, `SERVICE_DISABLED`, `SERVICE_DISCONNECTED`) and collapses Restricted Settings card when service is already enabled.

### G7 — Packaging & Manifest Negative / Edge Checks (5 tests)
- `T2-G7-01`: `scripts/verify_apk.sh` fails with non-zero exit code when given a nonexistent APK path.
- `T2-G7-02`: `scripts/verify_apk.sh` rejects an undersized/corrupt dummy file (`<= 102400` bytes) with non-zero exit code.
- `T2-G7-03`: Release APK certificate subject is NOT `CN=Android Debug` (debug keystore forbidden for `AdVeil-release.apk`).
- `T2-G7-04`: `AndroidManifest.xml` has NO missing explicit `android:exported` on any component with `<intent-filter>` (API 31–35 hard requirement).
- `T2-G7-05`: R8 resource shrinking / path shortening in `AdVeil-release.apk` preserves `accessibility_service_config` XML and `overlay_blackout` layout.

---

## 6. Tier 3 — Cross-Feature Combinations & Integration

### 6.1 Mathematically Verified 100% 2-Way Pairwise Combinatorial Matrix (`PairwiseCombinationsE2eTest.kt`)
7 factors covering **152 / 152** pairwise combinations (**0 uncovered pairs**) across **18 executable cases**:
- **A (`isEnabled`):** `T`, `F`
- **B (`appFilter`):** `ALL_OK` (`ALL_EXCEPT_EXCLUDED` + not excluded), `ALL_EX` (`ALL_EXCEPT_EXCLUDED` + excluded), `ONLY_OK` (`ONLY_ALLOWLISTED` + allowlisted), `ONLY_NO` (`ONLY_ALLOWLISTED` + not allowlisted)
- **C (`detectWatchAdClicks`):** `T`, `F`
- **D (`enableStoreRedirectGuard`):** `T`, `F`
- **E (`enableCornerFallback`):** `T`, `F`
- **F (`triggerSource`):** `KNOWN_AD`, `WATCH_WV` (Watch-Ad click + fullscreen WebView), `SIM_PLAYER` (`SimulatedAdPlayerActivity`)
- **G (`adType`):** `STD_X` (5s countdown + `X`), `MULTI_FWD` (`>>` -> 2s end-card -> `X`), `REDIRECT` (Play Store redirect mid-ad), `CANVAS` (zero close nodes)

| Case | A (`enabled`) | B (`appFilter`) | C (`watchAd`) | D (`redirectGuard`) | E (`cornerFb`) | F (`trigger`) | G (`adType`) | Expected End-to-End Outcome |
|---|---|---|---|---|---|---|---|---|
| **P-01** | `T` | `ALL_OK` | `T` | `T` | `T` | `KNOWN_AD` | `STD_X` | Engages -> mutes & blacks out -> waits countdown -> clicks `X` -> restores & records ad |
| **P-02** | `T` | `ALL_OK` | `T` | `T` | `F` | `WATCH_WV` | `CANVAS` | Arms on click -> WebView engages -> `PerformBack` at fallback timeout; NO `TapCornerFallback` (`E=F`) -> failsafe exits |
| **P-03** | `T` | `ALL_OK` | `F` | `F` | `T` | `KNOWN_AD` | `REDIRECT` | Engages on known ad -> redirect occurs -> `D=F` exits immediately to `IDLE` (`HideOverlay` + `RestoreAudio`, no `PerformBack`) |
| **P-04** | `T` | `ALL_OK` | `T` | `T` | `T` | `SIM_PLAYER` | `MULTI_FWD` | Simulator host arms -> player engages -> clicks `>>` -> waits end-card -> clicks `ad_close` -> restores & records |
| **P-05** | `T` | `ONLY_OK` | `T` | `T` | `T` | `WATCH_WV` | `REDIRECT` | Arms -> engages -> redirect triggers throttled `PerformBack` (`D=T`) -> returns to ad -> closes cleanly |
| **P-06** | `T` | `ONLY_OK` | `F` | `F` | `T` | `KNOWN_AD` | `CANVAS` | Engages on known ad -> `PerformBack` then `TapCornerFallback` (`E=T`) -> closes or failsafe exits cleanly |
| **P-07** | `T` | `ONLY_OK` | `T` | `F` | `F` | `SIM_PLAYER` | `STD_X` | Simulator engages -> waits countdown -> clicks `X` -> restores & records |
| **P-08** | `T` | `ALL_EX` | `T` | `T` | `T` | `SIM_PLAYER` | `CANVAS` | **Simulator override:** monitored even when third-party app excluded -> engages -> Back + Corner tap fallback |
| **P-09** | `T` | `ONLY_NO` | `T` | `T` | `F` | `SIM_PLAYER` | `REDIRECT` | **Simulator override:** monitored even in `ONLY_ALLOWLISTED` -> engages -> `PerformBack` recovers redirect |
| **P-10** | `F` | `ALL_EX` | `F` | `F` | `F` | `WATCH_WV` | `MULTI_FWD` | Master disabled (`A=F`): stays `IDLE`, zero overlay/mute commands |
| **P-11** | `F` | `ONLY_NO` | `F` | `T` | `T` | `KNOWN_AD` | `STD_X` | Master disabled (`A=F`): stays `IDLE`, zero overlay/mute commands |
| **P-12** | `F` | `ALL_EX` | `T` | `T` | `F` | `KNOWN_AD` | `REDIRECT` | Master disabled (`A=F`): stays `IDLE`, zero overlay/mute commands |
| **P-13** | `F` | `ONLY_NO` | `F` | `F` | `T` | `SIM_PLAYER` | `CANVAS` | Master disabled (`A=F`): even Simulator stays `IDLE` (zero commands) |
| **P-14** | `F` | `ONLY_OK` | `T` | `T` | `T` | `KNOWN_AD` | `MULTI_FWD` | Master disabled (`A=F`): stays `IDLE` despite allowlisted app |
| **P-15** | `T` | `ALL_EX` | `T` | `T` | `T` | `WATCH_WV` | `STD_X` | Excluded third-party app (`B=ALL_EX`): stays `IDLE`, never arms or blacks out |
| **P-16** | `T` | `ONLY_NO` | `T` | `T` | `T` | `WATCH_WV` | `MULTI_FWD` | Non-allowlisted third-party app (`B=ONLY_NO`): stays `IDLE`, never arms or blacks out |
| **P-17** | `F` | `ALL_OK` | `T` | `T` | `T` | `KNOWN_AD` | `STD_X` | Master disabled (`A=F`): stays `IDLE` despite `ALL_OK` |
| **P-18** | `T` | `ALL_OK` | `F` | `T` | `T` | `WATCH_WV` | `MULTI_FWD` | Watch-Ad click detection disabled (`C=F`): `WatchAdClicked` stays `IDLE`; WebView does NOT falsely black out |

### 6.2 Robolectric UI & Service Integration Suites (`@Config(sdk = [35])`)
1. **`CompanionUiIntegrationE2eTest.kt`:**
   - Cross-activity persistence loop: toggle master switch in `MainActivity` -> configure allowlist in `AppFilterActivity` -> edit custom keywords & sliders in `SettingsActivity` -> verify `MainActivity.onResume()` summaries & `AppPreferences.getAutomationConfig()` match 100%.
   - Full `SimulatedAdActivity` <-> `SimulatedAdPlayerActivity` Robolectric loop (both normal `+100 Coins` completion and `"Lose reward?"` Resume recovery).
   - Live `AccessibilityStatusHelper` integration across all 4 `ServiceStatus` states + Restricted Settings card auto-expand/collapse.
2. **`ServiceRuntimeIntegrationE2eTest.kt`:**
   - End-to-end `AdVeilAccessibilityService` + `BlackoutOverlayManager` + `AudioMuteController` + `AdActionExecutor` + `AccessibilityNodeMapper` + `AdSessionStateMachine` wiring.
   - Verifies overlay `WindowManager.LayoutParams` (`TYPE_ACCESSIBILITY_OVERLAY`, `FLAG_NOT_FOCUSABLE`, `fitInsetsTypes = 0`, `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`), temporary `FLAG_NOT_TOUCHABLE` passthrough + restoration, `ShadowAudioManager` mute/restore & pre-muted preservation, zero idle polling, `notifyPreferencesChanged()` mid-ad abort, and guaranteed cleanup on `onInterrupt()`, `onUnbind()`, and `onDestroy()`.

---

## 7. Tier 4 — Real-World Application Scenarios & APK Binary Verification

### 7.1 Real-World Multi-Stage E2E Workloads (`RealWorldWorkloadsE2eTest.kt` — 7 Workloads)
Each workload wires `AppPreferences` + `AdSignatureDatabase` + `AdNodeAnalyzer` + `AdSessionStateMachine` (+ `AudioMuteController`) across realistic second-by-second event timelines:

1. **W1 — Built-in Test Ad Simulator Happy Path:** `SimulatedAdActivity` `"Watch Ad (+100 Coins)"` -> `ARMED` -> `SimulatedAdPlayerActivity` -> `#000000` overlay + `STREAM_MUSIC` mute -> 5s countdown ignoring `"Install Now"` bait -> `"Reward granted"` + `>>` -> 2s end card -> `ad_close` `X` -> host return -> overlay hidden, volume restored, `adsHiddenCount == 1`, `totalSecondsHidden >= 7`.
2. **W2 — Unity Ads Rewarded Video + Play Store Redirect Recovery:** Unity game (`com.example.unitygame`) launches `com.unity3d.services.ads.adunit.AdUnitActivity` directly -> 15s countdown -> corner close triggers `com.android.vending` redirect -> throttled `PerformBack` recovers back to ad end-card -> `X` dismisses -> returns to game cleanly with stats recorded.
3. **W3 — AppLovin MAX Multi-Stage + Premature `"Lose Reward?"` Dialog Recovery:** `AppLovinFullscreenActivity` shows `"You will lose your reward if you close now [Close] [Resume]"` -> dialog guard suppresses close & clicks `"Resume"` -> countdown finishes -> `al_close` -> 3s end-card countdown (`CLOSING_AD -> AD_PLAYING`) -> final `X` -> clean return to game.
4. **W4 — HTML5 `<canvas>` Playable Ad Fallback Cascade + Failsafe:** ironSource `ControllerActivity` exposes zero close nodes -> waits until `fallbackBackTimeoutSec` (38s) -> `PerformBack` -> 4s later `TapCornerFallback` at top-right -> still open at `maxFailsafeTimeoutSec` (90s) -> failsafe aborts to `IDLE`, hides overlay, restores audio, suppresses re-trigger via `escapedSessionKey`.
5. **W5 — Mid-Ad `"Show Ad"` Escape Hatch + Per-Session Suppression + Next-Ad Reset:** Pangle `TTRewardVideoActivity` engages -> at t=4s user taps `"Show Ad"` -> instant `HideOverlay` + `RestoreAudio` -> repeat events for the same ad stay `IDLE` (no re-blackout loop) -> user finishes ad & returns to game (clears suppression) -> second ad 10s later engages normally.
6. **W6 — Transient SystemUI Flicker vs. Home Launcher Exit + Pre-Muted Phone Preservation:** AdMob `AdActivity` starts while phone media is already muted (`isStreamMute == true`) -> transient `com.android.systemui` notification shade at t=5s does NOT tear down session -> pressing Home (`com.google.android.apps.nexuslauncher`) at t=10s exits immediately to `IDLE` (`HideOverlay` + `RestoreAudio`) while leaving phone muted.
7. **W7 — Mid-Ad Emergency Teardown (Master Toggle Off / App Excluded / Service Destroyed):** Mintegral `MBRewardVideoActivity` active -> verifies `MasterToggleChanged(false)`, `AppFilterChanged(false)`, and `ServiceInterruptedOrDestroyed` each immediately emit `[HideOverlay, RestoreAudio]`, reset to `IDLE`, and do NOT falsely increment `adsHiddenCount`.

### 7.2 Opaque-Box APK Binary Verification (`scripts/verify_apk.sh`)
`scripts/verify_apk.sh` is a zero-Python, pure `bash` + GNU coreutils (`awk`, `grep`, `stat`, `unzip`, `mktemp`, `sort`, `find`) verifier using Android SDK `build-tools/35.0.0` (respecting `${ANDROID_HOME:-/opt/android-sdk}`). It executes **8 mandatory check categories** against both `app-debug.apk` and `AdVeil-release.apk` (with `--debug`, `--release`, positional overrides, and `--help`):

1. **Existence & Minimum Size:** Both APKs exist, are readable regular files, and strictly exceed `102400` bytes (`> 100 KiB`). Missing/unreadable APK fails Check 1 cleanly without aborting auditing on the other APK.
2. **APK Signature & Release Cert (`apksigner verify --verbose --print-certs`):** Exits `0` AND stdout contains `^Verifies$` on both APKs; extracts `>= 1` non-empty signer DN; for **release APK**, asserts NO signer DN matches `CN=Android Debug` (case-insensitive).
3. **4-Byte Zip Alignment (`zipalign -c -v 4`):** Exits `0` on both APKs (asserts exit code, never spelling of `"succesful"`).
4. **Badging Metadata (`aapt2 dump badging`):** On both APKs, asserts exit `0` and 5 anchored matches individually:
   - `^package: name='com\.adveil\.app'([[:space:]]|$)`
   - `^(minSdkVersion|sdkVersion):'26'$` (supports both `aapt2` 35.0.0 and 33/34)
   - `^targetSdkVersion:'35'$`
   - `^launchable-activity: name='com\.adveil\.app\.ui\.MainActivity'([[:space:]]|$)`
   - `^application-label:'AdVeil'$`
5. **Tree-Scoped `AndroidManifest.xml` (`aapt2 dump xmltree`, `aapt2 dump resources`, `aapt2 dump permissions`):** Indentation-stack `awk` tree parser on both APKs (immune to `MainActivity` false positives):
   - **5a. Service:** `<manifest>/<application>/<service>` normalizing to `com.adveil.app.service.AdVeilAccessibilityService` has `android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"`, `android:exported=true` (`true` or `(type 0x12)0xffffffff`), `<intent-filter>/<action android:name="android.accessibilityservice.AccessibilityService">`, and `<meta-data android:name="android.accessibilityservice" android:resource="@0x..."/>` whose hex resource ID resolves in `aapt2 dump resources` to `xml/accessibility_service_config` and a `(file) <path> type=XML` path (handling both `res/xml/accessibility_service_config.xml` and AGP 8.6.1 `--shorten-resource-paths` e.g. `res/-N.xml`).
   - **5b. All 5 Activities:** Exact normalized set under `<manifest>/<application>/<activity>`: `MainActivity`, `AppFilterActivity`, `SettingsActivity`, `SimulatedAdActivity`, `SimulatedAdPlayerActivity` (under `com.adveil.app.ui.*`).
   - **5c. `<queries>`:** At least one `<manifest>/<queries>/<intent>` contains BOTH `<action android:name="android.intent.action.MAIN">` AND `<category android:name="android.intent.category.LAUNCHER">`.
   - **5d. Zero Forbidden Permissions:** Neither `<uses-permission*>` in manifest tree NOR `aapt2 dump permissions` contains `android.permission.INTERNET`, `android.permission.QUERY_ALL_PACKAGES`, `android.permission.SYSTEM_ALERT_WINDOW`, or `android.permission.RECORD_AUDIO` (allowing AndroidX's auto-merged `com.adveil.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`).
6. **Accessibility Config XML (`aapt2 dump xmltree <apk> --file "$resolved_config_path"`):** On both APKs (using the path resolved from Check 5a, with fallback to `res/xml/accessibility_service_config.xml`), asserts inside `<accessibility-service>` that BOTH `canRetrieveWindowContent` and `canPerformGestures` are `true` (`=(true|\(type 0x12\)0xffffffff)$`).
7. **R8 Multi-DEX Class Survival (`dexdump -f`):** On the **release APK**, extracts `classes*.dex` (handling multi-dex cleanly with cleanup trap), verifies `dexdump` exits `0` via `${PIPESTATUS[0]}`, and asserts exact presence of all 6 core non-obfuscated component descriptors:
   - `'Lcom/adveil/app/service/AdVeilAccessibilityService;'`
   - `'Lcom/adveil/app/ui/MainActivity;'`
   - `'Lcom/adveil/app/ui/AppFilterActivity;'`
   - `'Lcom/adveil/app/ui/SettingsActivity;'`
   - `'Lcom/adveil/app/ui/SimulatedAdActivity;'`
   - `'Lcom/adveil/app/ui/SimulatedAdPlayerActivity;'`
8. **Summary & Exit Code:** Prints structured summary (Debug path, Release path, Build-Tools dir, Passed count, Failed count, itemized failures). Exits `0` iff `FAIL_COUNT == 0 && PASS_COUNT > 0`, `1` on verification failure, `2` on CLI/environment/toolchain misconfiguration.

---

## 8. Concrete Test Architecture, Runner Commands, Pass/Fail Criteria & Progressive Testability

### 8.1 Directory Layout
```text
/home/antigravity/AdVeil/
├── TEST_INFRA.md                                          # Phase 1 (this document)
├── TEST_READY.md                                          # Phase 2 (deferred until Kotlin E2E suites authored)
├── scripts/
│   └── verify_apk.sh                                      # Phase 1 (executable chmod +x)
└── app/src/test/java/com/adveil/app/e2e/                  # Phase 2 (Tiers 1–4) + M5 Phase 2 (Tier 5)
    ├── AdDetectionE2eTest.kt                              # G1: Tier 1 & Tier 2 (Pure JVM)
    ├── PreferencesAndScopeE2eTest.kt                      # G2: Tier 1 & Tier 2 (Pure JVM / Robolectric)
    ├── AdNodeAnalysisE2eTest.kt                           # G3: Tier 1 & Tier 2 (Pure JVM)
    ├── SessionLifecycleE2eTest.kt                         # G4: Tier 1 & Tier 2 (Pure JVM)
    ├── AccessibilityRuntimeE2eTest.kt                     # G5: Tier 1 & Tier 2 (Robolectric SDK 35)
    ├── CompanionUiAndSimulatorE2eTest.kt                  # G6: Tier 1 & Tier 2 (Robolectric SDK 35)
    ├── ManifestAndResourcesE2eTest.kt                     # G7: Tier 1 & Tier 2 (Robolectric SDK 35)
    ├── PairwiseCombinationsE2eTest.kt                     # Tier 3: 18-case 100% 2-way pairwise matrix
    ├── CompanionUiIntegrationE2eTest.kt                   # Tier 3: Robolectric UI integration
    ├── ServiceRuntimeIntegrationE2eTest.kt                # Tier 3: Robolectric Service integration
    └── RealWorldWorkloadsE2eTest.kt                       # Tier 4: 7 multi-stage E2E workloads
```

### 8.2 Exact Runner Commands
```bash
# 1. Run all unit + E2E tests
./gradlew testDebugUnitTest

# 2. Run only the opaque-box E2E package (Tiers 1–4 Kotlin suites)
./gradlew testDebugUnitTest --tests "com.adveil.app.e2e.*"

# 3. Run Pure-JVM Tier 1/2/3/4 suites (G1–G4, Pairwise, Workloads)
./gradlew testDebugUnitTest \
  --tests "com.adveil.app.e2e.AdDetectionE2eTest" \
  --tests "com.adveil.app.e2e.PreferencesAndScopeE2eTest" \
  --tests "com.adveil.app.e2e.AdNodeAnalysisE2eTest" \
  --tests "com.adveil.app.e2e.SessionLifecycleE2eTest" \
  --tests "com.adveil.app.e2e.PairwiseCombinationsE2eTest" \
  --tests "com.adveil.app.e2e.RealWorldWorkloadsE2eTest"

# 4. Run Robolectric Tier 1/2/3 suites (G5–G7, UI & Service Integration)
./gradlew testDebugUnitTest \
  --tests "com.adveil.app.e2e.AccessibilityRuntimeE2eTest" \
  --tests "com.adveil.app.e2e.CompanionUiAndSimulatorE2eTest" \
  --tests "com.adveil.app.e2e.ManifestAndResourcesE2eTest" \
  --tests "com.adveil.app.e2e.CompanionUiIntegrationE2eTest" \
  --tests "com.adveil.app.e2e.ServiceRuntimeIntegrationE2eTest"

# 5. Run standalone opaque-box APK binary verification
bash /home/antigravity/AdVeil/scripts/verify_apk.sh

# 6. Full Build, Lint, E2E & APK Release Gate
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease && bash scripts/verify_apk.sh
```

### 8.3 Strict Pass / Fail Criteria
- **PASS** requires ALL of:
  1. `./gradlew testDebugUnitTest` exits `0` with **0 failed**, **0 errored**, and **0 skipped/ignored** tests across all Tier 1–4 E2E suites.
  2. `./gradlew lintDebug` exits `0` with **0 fatal/error** issues.
  3. `./gradlew assembleDebug assembleRelease` exits `0` producing both `app/build/outputs/apk/debug/app-debug.apk` and `app/build/outputs/apk/release/AdVeil-release.apk`.
  4. `bash scripts/verify_apk.sh` exits `0` with **0 failed** checks across all 8 binary verification categories on both APKs.
- **FAIL** on any single failing or skipped assertion, compilation error, lint error, missing/unsigned/debug-signed release APK, forbidden permission, disabled Accessibility capability, or R8-stripped component class.

### 8.4 Progressive Testability Schedule & Phase 2 Handoff Rules
- **Phase 1 (Current — `sub_orch_e2e_infra`):** Delivers `TEST_INFRA.md` and `scripts/verify_apk.sh` only. **`TEST_READY.md` MUST NOT be created in Phase 1** because M1–M4 implementation and Kotlin E2E suite authoring happen in subsequent phases.
- **Progressive Unlock Across Implementation Milestones:**
  - **After M1:** `G2` (`PreferencesAndScopeE2eTest`) contracts are compiled & testable.
  - **After M2:** `G1`, `G3`, `G4`, Tier 3 `PairwiseCombinationsE2eTest`, and pure-JVM Tier 4 `RealWorldWorkloadsE2eTest` are compiled & testable.
  - **After M3:** `G5` (`AccessibilityRuntimeE2eTest`) and Tier 3 `ServiceRuntimeIntegrationE2eTest` are compiled & testable.
  - **After M4:** `G6`, `G7`, Tier 3 `CompanionUiIntegrationE2eTest`, full Tier 4 `RealWorldWorkloadsE2eTest`, and `scripts/verify_apk.sh` against compiled debug & release APKs are all runnable.
- **Phase 2 (E2E Suite Authoring):** Once M1–M4 freeze implementation, E2E Track Phase 2 authors all 11 Kotlin E2E suites under `app/src/test/java/com/adveil/app/e2e/` matching Sections 4–7 verbatim, validates compilation, and publishes `/home/antigravity/AdVeil/TEST_READY.md` to unlock M5 Phase 1 execution (followed by M5 Phase 2 Tier 5 Challenger-initiated white-box adversarial hardening).
