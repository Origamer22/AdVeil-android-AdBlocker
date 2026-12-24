package com.adveil.app.detection

import com.adveil.app.data.AppConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AdSignatureDatabaseTest {

    @Test
    fun classifyWindow_all25ThirdPartyAdSdksAndSimulatorPlayer_matchKnownAdExact() {
        val exactClasses = listOf(
            // 1. AdMob
            "com.google.android.gms.ads.AdActivity",
            // 2. Unity Ads
            "com.unity3d.services.ads.adunit.AdUnitActivity",
            "com.unity3d.services.ads.adunit.AdUnitTransparentActivity",
            "com.unity3d.services.ads.adunit.AdUnitSoftwareActivity",
            "com.unity3d.services.ads.adunit.AdUnitTransparentSoftwareActivity",
            "com.unity3d.ads.adplayer.FullScreenWebViewDisplay",
            // 3. AppLovin MAX
            "com.applovin.adview.AppLovinFullscreenActivity",
            "com.applovin.adview.AppLovinFullscreenThemedActivity",
            "com.applovin.adview.AppLovinInterstitialActivity",
            "com.applovin.adview.AppLovinConfirmationActivity",
            "com.applovin.adview.AppLovinWebViewActivity",
            // 4. ironSource / LevelPlay
            "com.ironsource.sdk.controller.ControllerActivity",
            "com.ironsource.sdk.controller.InterstitialActivity",
            "com.ironsource.sdk.controller.OpenUrlActivity",
            // 5. Vungle / Liftoff
            "com.vungle.ads.internal.ui.VungleActivity",
            "com.vungle.warren.ui.VungleActivity",
            "com.vungle.warren.ui.VungleFlexViewActivity",
            // 6. Mintegral
            "com.mbridge.msdk.reward.player.MBRewardVideoActivity",
            "com.mbridge.msdk.newreward.player.MBRewardVideoActivity",
            "com.mbridge.msdk.activity.MBCommonActivity",
            "com.mbridge.msdk.out.LoadingActivity",
            // 7. Pangle
            "com.bytedance.sdk.openadsdk.activity.TTRewardVideoActivity",
            "com.bytedance.sdk.openadsdk.activity.TTFullScreenVideoActivity",
            "com.bytedance.sdk.openadsdk.activity.TTRewardExpressVideoActivity",
            "com.bytedance.sdk.openadsdk.activity.TTFullScreenExpressVideoActivity",
            "com.bytedance.sdk.openadsdk.activity.TTInterstitialActivity",
            "com.bytedance.sdk.openadsdk.activity.TTInterstitialExpressActivity",
            "com.bytedance.sdk.openadsdk.activity.TTLandingPageActivity",
            "com.bytedance.sdk.openadsdk.activity.TTVideoLandingPageLink2Activity",
            "com.bytedance.sdk.openadsdk.activity.TTCeilingLandingPageActivity",
            "com.bytedance.sdk.openadsdk.activity.TTDelegateActivity",
            "com.bytedance.sdk.openadsdk.activity.TTAdActivity",
            // 8. Meta Audience Network
            "com.facebook.ads.AudienceNetworkActivity",
            // 9. Chartboost
            "com.chartboost.sdk.view.CBImpressionActivity",
            "com.chartboost.sdk.internal.clickthrough.EmbeddedBrowserActivity",
            // 10. InMobi
            "com.inmobi.ads.rendering.InMobiAdActivity",
            // 11. Fyber / Digital Turbine
            "com.fyber.inneractive.sdk.activities.InneractiveFullscreenAdActivity",
            "com.fyber.inneractive.sdk.activities.InneractiveRichMediaWebViewActivityCore",
            "com.fyber.inneractive.sdk.activities.InneractiveInternalBrowserActivity",
            // 12. Tapjoy
            "com.tapjoy.TJAdUnitActivity",
            "com.tapjoy.TJContentActivity",
            // 13. Moloco
            "com.moloco.sdk.xenoss.sdkdevkit.android.adrenderer.internal.vast.VastActivity",
            "com.moloco.sdk.xenoss.sdkdevkit.android.adrenderer.internal.mraid.MraidActivity",
            "com.moloco.sdk.xenoss.sdkdevkit.android.adrenderer.internal.staticrenderer.StaticAdActivity",
            // 14. Bigo Ads
            "sg.bigo.ads.api.AdActivity",
            "sg.bigo.ads.api.LandscapeAdActivity",
            "sg.bigo.ads.api.CompanionAdActivity",
            "sg.bigo.ads.api.PopupAdActivity",
            // 15. StartApp / Start.io
            "com.startapp.sdk.ads.interstitials.OverlayActivity",
            "com.startapp.sdk.adsbase.activities.OverlayActivity",
            "com.startapp.sdk.ads.list3d.List3DActivity",
            // 16. BidMachine
            "io.bidmachine.rendering.ad.fullscreen.FullScreenActivity",
            "io.bidmachine.nativead.view.VideoPlayerActivity",
            // 17. AdColony
            "com.adcolony.sdk.AdColonyInterstitialActivity",
            "com.adcolony.sdk.AdColonyAdViewActivity",
            // 18. Ogury
            "com.ogury.ad.interstitial.ui.InterstitialActivity",
            "com.ogury.ad.interstitial.ui.InterstitialAndroid8TransparentActivity",
            "com.ogury.ad.interstitial.ui.InterstitialAndroid8RotableActivity",
            // 19. Smaato
            "com.smaato.sdk.interstitial.view.InterstitialAdActivity",
            "com.smaato.sdk.rewarded.view.RewardedInterstitialAdActivity",
            // 20. Amazon APS / Mobile Ads
            "com.amazon.device.ads.DTBInterstitialActivity",
            "com.amazon.device.ads.DTBAdActivity",
            "com.amazon.device.ads.AdActivity",
            // 21. Yandex
            "com.yandex.mobile.ads.common.AdActivity",
            // 22. MobileFuse
            "com.mobilefuse.sdk.MobileFuseFullscreenActivity",
            // 23. MyTarget
            "com.my.target.common.MyTargetActivity",
            // 24. PubMatic
            "com.pubmatic.sdk.webrendering.ui.POBFullScreenActivity",
            // 25. Verve / HyBid
            "net.pubnative.lite.sdk.interstitial.activity.MraidInterstitialActivity",
            "net.pubnative.lite.sdk.interstitial.activity.VastInterstitialActivity"
        )

        assertEquals(69, exactClasses.size)
        for (cls in exactClasses) {
            assertEquals(
                "Expected KNOWN_AD_EXACT for $cls",
                WindowClassification.KNOWN_AD_EXACT,
                AdSignatureDatabase.classifyWindow("com.example.game", cls)
            )
            assertTrue(
                "Expected isKnownAdWindow=true for $cls",
                AdSignatureDatabase.isKnownAdWindow("com.example.game", cls)
            )
        }

        // Built-in simulator player (full & dot-prefixed shorthand)
        assertEquals(
            WindowClassification.KNOWN_AD_EXACT,
            AdSignatureDatabase.classifyWindow(AppConstants.ADVEIL_PACKAGE, AppConstants.SIMULATED_AD_PLAYER_CLASS)
        )
        assertEquals(
            WindowClassification.KNOWN_AD_EXACT,
            AdSignatureDatabase.classifyWindow(AppConstants.ADVEIL_PACKAGE, ".ui.SimulatedAdPlayerActivity")
        )
        assertTrue(
            AdSignatureDatabase.isKnownAdWindow(AppConstants.ADVEIL_PACKAGE, AppConstants.SIMULATED_AD_PLAYER_CLASS)
        )
    }

    @Test
    fun classifyWindow_adVeilNonPlayerActivities_returnNormalAppNeverSystemExcluded() {
        val nonPlayerClasses = listOf(
            AppConstants.SIMULATED_AD_HOST_CLASS,
            ".ui.SimulatedAdActivity",
            "com.adveil.app.ui.MainActivity",
            "com.adveil.app.ui.AppFilterActivity",
            "com.adveil.app.ui.SettingsActivity",
            null,
            ""
        )

        for (cls in nonPlayerClasses) {
            val result = AdSignatureDatabase.classifyWindow(AppConstants.ADVEIL_PACKAGE, cls)
            assertEquals(
                "Expected NORMAL_APP for AdVeil class $cls",
                WindowClassification.NORMAL_APP,
                result
            )
            assertFalse(AdSignatureDatabase.isKnownAdWindow(AppConstants.ADVEIL_PACKAGE, cls))
        }

        // Even with null package, SimulatedAdActivity must stay NORMAL_APP
        assertEquals(
            WindowClassification.NORMAL_APP,
            AdSignatureDatabase.classifyWindow(null, AppConstants.SIMULATED_AD_HOST_CLASS)
        )
        assertEquals(
            WindowClassification.NORMAL_APP,
            AdSignatureDatabase.classifyWindow("com.other.game", "com.other.game.SimulatedAdActivity")
        )
    }

    @Test
    fun classifyWindow_sdkPrefixAndUtilityExclusionGuard() {
        // Unknown obfuscated subclasses inside known SDK prefixes -> KNOWN_AD_PREFIX
        val prefixCases = listOf(
            "com.applovin.adview.ObfuscatedFullscreenX",
            "com.unity3d.services.ads.internal.CustomOverlay",
            "com.vungle.ads.internal.ui.ObfuscatedVungleA",
            "com.moloco.sdk.internal.ObfuscatedPlayer",
            "sg.bigo.ads.internal.ObfuscatedViewer",
            "com.ogury.ed.internal.OptinActivity",
            "com.tapjoy.TJCustomUnit",
            "net.pubnative.lite.sdk.custom.CustomViewer"
        )
        for (cls in prefixCases) {
            assertEquals(
                "Expected KNOWN_AD_PREFIX for $cls",
                WindowClassification.KNOWN_AD_PREFIX,
                AdSignatureDatabase.classifyWindow("com.example.game", cls)
            )
            assertTrue(AdSignatureDatabase.isKnownAdWindow("com.example.game", cls))
        }

        // Non-ad SDK utility/debug/privacy/consent classes -> NORMAL_APP (blocked from prefix & regex)
        val excludedUtilityClasses = listOf(
            "com.unity3d.services.ads.TestSuiteActivity",
            "com.applovin.adview.MaxDebuggerActivity",
            "com.applovin.adview.MediationDebuggerActivity",
            "com.applovin.adview.DebugActivity",
            "com.facebook.ads.PrivacyPolicyActivity",
            "com.vungle.ads.internal.ui.ConsentActivity",
            "com.smaato.sdk.CmpActivity",
            "com.moloco.sdk.GdprActivity",
            "com.google.android.gms.ads.AdInspectorActivity",
            "com.amazon.device.ads.SettingsActivity"
        )
        for (cls in excludedUtilityClasses) {
            assertEquals(
                "Utility class $cls must be NORMAL_APP",
                WindowClassification.NORMAL_APP,
                AdSignatureDatabase.classifyWindow("com.example.game", cls)
            )
            assertFalse(AdSignatureDatabase.isKnownAdWindow("com.example.game", cls))
        }
    }

    @Test
    fun classifyWindow_genericAdRegexMatchesGenuineAdsAndRejectsFalsePositives() {
        val genericMatches = listOf(
            "com.unknown.sdk.AdActivity",
            "com.unknown.sdk.CustomAdActivity",
            "com.unknown.sdk.MyAdUnitActivity",
            "com.unknown.sdk.CustomAdPlayerActivity",
            "com.unknown.sdk.ADACTIVITY",
            "com.unknown.sdk.adactivity",
            "com.unknown.sdk.my_ad_activity",
            "com.unknown.sdk.sdk_adunit",
            "com.unknown.sdk.custom_ad_player",
            "com.unknown.sdk.RewardVideoActivity",
            "com.unknown.sdk.RewardedVideoActivity",
            "com.unknown.sdk.RewardExpressVideoActivity",
            "com.unknown.sdk.RewardedAd",
            "com.unknown.sdk.RewardedAdActivity",
            "com.unknown.sdk.CustomInterstitial",
            "com.unknown.sdk.InterstitialActivity",
            "com.unknown.sdk.FullscreenAdActivity",
            "com.unknown.sdk.FullScreenAd",
            "com.unknown.sdk.FullScreenWebViewDisplay",
            "com.unknown.sdk.MraidActivity",
            "com.unknown.sdk.MraidInterstitialActivity",
            "com.unknown.sdk.VastActivity",
            "com.unknown.sdk.VastVideoActivity"
        )
        for (cls in genericMatches) {
            assertEquals(
                "Expected GENERIC_AD_REGEX for $cls",
                WindowClassification.GENERIC_AD_REGEX,
                AdSignatureDatabase.classifyWindow("com.example.game", cls)
            )
        }

        // Critical false-positive traps that naive .*AdActivity.* regexes would break
        val falsePositiveTraps = listOf(
            "com.example.app.DownloadActivity",
            "com.example.app.UploadActivity",
            "com.example.app.LoadActivity",
            "com.example.app.PreloadActivity",
            "com.example.app.ReloadActivity",
            "com.example.app.ReadActivity",
            "com.example.app.NotepadActivity",
            "com.example.app.GamepadActivity",
            "com.example.app.ThreadActivity",
            "com.example.app.SquadActivity",
            "com.example.app.BadActivity",
            "com.example.app.PadActivity",
            "com.example.app.LeadActivity",
            "com.example.app.LoadPlayerActivity",
            "com.example.app.QuadUnitActivity",
            "com.example.app.DOWNLOADACTIVITY",
            "com.example.app.downloadactivity",
            "com.example.app.LoadingActivity",
            "com.example.app.MainActivity",
            "com.example.app.SettingsActivity",
            "com.example.app.FullscreenActivity",
            "com.example.app.VideoPlayerActivity",
            "com.example.app.RewardActivity",
            "com.example.app.RewardsActivity",
            // Package name contains "interstitial" but simpleName is MainActivity
            "com.interstitial.game.MainActivity"
        )
        for (cls in falsePositiveTraps) {
            assertEquals(
                "False positive trap $cls MUST be NORMAL_APP",
                WindowClassification.NORMAL_APP,
                AdSignatureDatabase.classifyWindow("com.example.app", cls)
            )
            assertFalse(AdSignatureDatabase.isKnownAdWindow("com.example.app", cls))
        }
    }

    @Test
    fun classifyWindow_strictPrecedence_systemAndRedirectsOverrideAdClassNames() {
        // System packages ALWAYS win even if className looks like AdActivity
        for (sysPkg in AppConstants.PROTECTED_SYSTEM_PACKAGES) {
            assertTrue(AdSignatureDatabase.isProtectedSystemPackage(sysPkg))
            assertEquals(
                WindowClassification.SYSTEM_EXCLUDED,
                AdSignatureDatabase.classifyWindow(sysPkg, "com.google.android.gms.ads.AdActivity")
            )
            assertFalse(AdSignatureDatabase.isKnownAdWindow(sysPkg, "com.google.android.gms.ads.AdActivity"))
        }

        // All launchers are both launcher and protected system
        for (launcherPkg in AppConstants.LAUNCHER_PACKAGES) {
            assertTrue(AdSignatureDatabase.isLauncherPackage(launcherPkg))
            assertTrue(AdSignatureDatabase.isProtectedSystemPackage(launcherPkg))
            assertEquals(
                WindowClassification.SYSTEM_EXCLUDED,
                AdSignatureDatabase.classifyWindow(launcherPkg, null)
            )
        }
        assertFalse(AdSignatureDatabase.isLauncherPackage("com.android.systemui"))
        assertFalse(AdSignatureDatabase.isLauncherPackage(null))
        assertFalse(AdSignatureDatabase.isProtectedSystemPackage(null))

        // Redirect packages (Play Store, OEM stores, browsers) ALWAYS classify as REDIRECT_TARGET
        val redirectSamples = listOf(
            "com.android.vending",
            "com.sec.android.app.samsungapps",
            "com.amazon.venezia",
            "com.huawei.appmarket",
            "com.xiaomi.mipicks",
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.brave.browser",
            "com.sec.android.app.sbrowser",
            "com.microsoft.emmx",
            "com.duckduckgo.mobile.android"
        )
        for (pkg in redirectSamples) {
            assertTrue(AdSignatureDatabase.isRedirectPackage(pkg))
            assertEquals(
                WindowClassification.REDIRECT_TARGET,
                AdSignatureDatabase.classifyWindow(pkg, null)
            )
            assertEquals(
                WindowClassification.REDIRECT_TARGET,
                AdSignatureDatabase.classifyWindow(pkg, "com.google.android.gms.ads.AdActivity")
            )
            assertFalse(AdSignatureDatabase.isKnownAdWindow(pkg, "com.google.android.gms.ads.AdActivity"))
        }
        assertFalse(AdSignatureDatabase.isRedirectPackage(null))
        assertFalse(AdSignatureDatabase.isRedirectPackage("com.example.game"))
    }

    @Test
    fun classifyWindow_nullAndBlankInputs_handledSafely() {
        assertEquals(WindowClassification.NORMAL_APP, AdSignatureDatabase.classifyWindow(null, null))
        assertEquals(WindowClassification.NORMAL_APP, AdSignatureDatabase.classifyWindow("", ""))
        assertEquals(WindowClassification.NORMAL_APP, AdSignatureDatabase.classifyWindow("   ", "   "))
        assertEquals(WindowClassification.NORMAL_APP, AdSignatureDatabase.classifyWindow("com.example.game", null))
        // Null package with known ad class still classifies cleanly
        assertEquals(
            WindowClassification.KNOWN_AD_EXACT,
            AdSignatureDatabase.classifyWindow(null, "com.google.android.gms.ads.AdActivity")
        )
    }

    @Test
    fun isWatchAdTriggerText_positiveNegativeLengthAndCustomKeywordRules() {
        // Default positive triggers
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Watch Ad (+100 Coins)"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Watch Ads"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("WATCH AN AD"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Play Ad!"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Watch Video for 2x Coins"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Watch & Earn"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Watch and Earn"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Double Rewards"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("2x Reward"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Revive with Ad"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Continue with Ad"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Extra Life"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Free Reward"))
        assertTrue(AdSignatureDatabase.isWatchAdTriggerText("Get Free Gems"))

        // Word-boundary false-positive rejections
        assertFalse(AdSignatureDatabase.isWatchAdTriggerText("Play Adventure"))
        assertFalse(AdSignatureDatabase.isWatchAdTriggerText("Watch Admin"))
        assertFalse(AdSignatureDatabase.isWatchAdTriggerText("Replay Adventure"))
        assertFalse(AdSignatureDatabase.isWatchAdTriggerText("Settings"))
        assertFalse(AdSignatureDatabase.isWatchAdTriggerText(""))
        assertFalse(AdSignatureDatabase.isWatchAdTriggerText("   "))
        assertFalse(AdSignatureDatabase.isWatchAdTriggerText(null, null))

        // Length > 80 rejected independently per candidate
        val longParagraph = "Watch Ad " + "a".repeat(80)
        assertFalse(AdSignatureDatabase.isWatchAdTriggerText(longParagraph))
        // Valid short text still matches even when contentDescription is > 80 chars
        assertTrue(
            AdSignatureDatabase.isWatchAdTriggerText(
                text = "Watch Ad (+100 Coins)",
                contentDescription = "x".repeat(90)
            )
        )
        // Valid short contentDescription matches even when text is > 80 chars or null
        assertTrue(
            AdSignatureDatabase.isWatchAdTriggerText(
                text = null,
                contentDescription = "Watch Video"
            )
        )
        assertTrue(
            AdSignatureDatabase.isWatchAdTriggerText(
                text = "x".repeat(90),
                contentDescription = "Free Reward"
            )
        )

        // Custom keywords: trimmed, lowercased, filtered to length >= 3
        assertTrue(
            AdSignatureDatabase.isWatchAdTriggerText(
                text = "Spin Bonus Wheel",
                customKeywords = listOf("  BONUS WHEEL  ")
            )
        )
        assertFalse(
            AdSignatureDatabase.isWatchAdTriggerText(
                text = "Go Now",
                customKeywords = listOf("go", "  ", "ab")
            )
        )
    }

    @Test
    fun localeIndependence_turkishLocaleDoesNotCorruptCaseFolding() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertTrue(AdSignatureDatabase.isWatchAdTriggerText("WATCH VIDEO"))
            assertTrue(AdSignatureDatabase.isWatchAdTriggerText("CLAIM VIA AD"))
            assertTrue(AdSignatureDatabase.isWatchAdTriggerText("REVIVE WITH AD"))
            assertTrue(
                AdSignatureDatabase.isWatchAdTriggerText(
                    text = "CLAIM BONUS",
                    customKeywords = listOf("CLAIM")
                )
            )
            assertEquals(
                WindowClassification.NORMAL_APP,
                AdSignatureDatabase.classifyWindow("com.example.game", "com.facebook.ads.PRIVACYPOLICYACTIVITY")
            )
        } finally {
            Locale.setDefault(original)
        }
    }
}
