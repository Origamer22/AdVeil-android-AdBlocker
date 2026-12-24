# AdVeil (`AdVeil-android-AdBlocker`)

**AdVeil** is an offline Android `AccessibilityService` application (Android 8.0–15 / API 26–35) that hides, mutes, and automatically dismisses full-screen rewarded ads in Android games and apps—returning you directly to your game's reward screen once the ad completes.

## Features

- **Automatic Ad Detection (25+ Ad SDKs)**: Recognizes full-screen ad activities across AdMob, Unity Ads, AppLovin MAX, ironSource/LevelPlay, Vungle/Liftoff, Mintegral, Pangle, Meta Audience Network, Chartboost, InMobi, Fyber/Digital Turbine, Tapjoy, Moloco, Bigo, StartApp, BidMachine, AdColony, Ogury, Smaato, Amazon APS, Yandex, MobileFuse, MyTarget, PubMatic, Verve, plus generic ad class heuristics and native `"Watch Ad"` click triggers.
- **Full-Screen Pure Black Overlay**: Displays an AMOLED `#000000` `TYPE_ACCESSIBILITY_OVERLAY` (`FLAG_NOT_FOCUSABLE`) showing `"Playing ad in background."` with a subtle elapsed timer/status line and a low-contrast **"Show Ad"** escape button so you can never get stuck.
- **Silent Media Muting**: Silences `STREAM_MUSIC` without showing the system volume HUD while the ad plays, then restores your exact previous volume/mute state when the ad ends.
- **Reward-Safe Automated Dismissal**: Inspects the underlying ad window through the overlay, waits out active countdowns, recovers from `"Lose reward?"` early-exit prompts by clicking **Resume**, blocks **Install / Download** CTA click-traps, backs out of accidental Play Store/browser redirects, and automatically clicks multi-stage `>>` / `Skip` / `X` buttons.
- **Per-App Scope Filter**: Works across all apps by default (with per-app exclusion toggles) or switches to an Allowlist-only mode.
- **Built-in Test Ad Simulator**: Includes a 2-stage mock rewarded ad inside the app (audible `STREAM_MUSIC` tone, 5s countdown, bait CTAs, optional `"Lose reward?"` dialog, `>>` forward button, 2s end card, `X` close button, and `+100 Coins` reward return) so you can verify everything immediately on-device.
- **100% Offline & Privacy-First**: Zero `INTERNET`, `QUERY_ALL_PACKAGES`, `SYSTEM_ALERT_WINDOW`, or `RECORD_AUDIO` permissions.

## Setup on Android

1. Install the APK on an Android 8.0+ device.
2. Open **AdVeil** and tap **Enable Accessibility Service**.
   - **Android 13–15 Sideloaded APK Note**: Android initially marks Accessibility Services for sideloaded APKs as *Restricted Settings*. Follow the 3-step guide inside AdVeil: tap **Open App Info** → **⋮** menu → **Allow restricted settings**, then return to Accessibility Settings and toggle **AdVeil** ON.
3. Open **Test Ad Simulator** inside AdVeil with media volume turned up and tap **Watch Ad (+100 Coins)** to test blackout, muting, and automatic multi-stage dismissal.

## Building & Testing from Source

Requires JDK 17+ and Android SDK (API 35 / build-tools 35.0.0).

```bash
# Run all unit & Robolectric tests (64 tests)
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build signed release APK (requires keystore/adveil-release.jks or custom signing config)
./gradlew assembleRelease

# Verify compiled APKs with Android SDK build-tools
./scripts/verify_apk.sh
```
