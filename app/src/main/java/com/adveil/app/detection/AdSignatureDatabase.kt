package com.adveil.app.detection

import com.adveil.app.data.AppConstants
import java.util.Locale

enum class WindowClassification {
    KNOWN_AD_EXACT,
    KNOWN_AD_PREFIX,
    GENERIC_AD_REGEX,
    REDIRECT_TARGET,
    SYSTEM_EXCLUDED,
    NORMAL_APP
}

/**
 * Pure-Kotlin signature database for classifying Android windows across 25+ Ad SDKs,
 * store/browser redirects, protected OS packages, and native "Watch Ad" trigger clicks.
 */
object AdSignatureDatabase {

    private const val MAX_TRIGGER_TEXT_LENGTH = 80
    private const val MIN_CUSTOM_KEYWORD_LENGTH = 3

    private val WHITESPACE_REGEX = Regex("""\s+""")

    // 25 third-party Ad SDKs + Built-in AdVeil Simulator Player (67 exact activity classes)
    private val EXACT_AD_ACTIVITIES: Set<String> = setOf(
        // 1. Google AdMob / GMA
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
        // 5. Vungle / Liftoff Monetize
        "com.vungle.ads.internal.ui.VungleActivity",
        "com.vungle.warren.ui.VungleActivity",
        "com.vungle.warren.ui.VungleFlexViewActivity",
        // 6. Mintegral (Mobvista)
        "com.mbridge.msdk.reward.player.MBRewardVideoActivity",
        "com.mbridge.msdk.newreward.player.MBRewardVideoActivity",
        "com.mbridge.msdk.activity.MBCommonActivity",
        "com.mbridge.msdk.out.LoadingActivity",
        // 7. Pangle (ByteDance)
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
        // 21. Yandex Mobile Ads
        "com.yandex.mobile.ads.common.AdActivity",
        // 22. MobileFuse
        "com.mobilefuse.sdk.MobileFuseFullscreenActivity",
        // 23. MyTarget (VK Ads)
        "com.my.target.common.MyTargetActivity",
        // 24. PubMatic OpenWrap
        "com.pubmatic.sdk.webrendering.ui.POBFullScreenActivity",
        // 25. Verve / HyBid (PubNative)
        "net.pubnative.lite.sdk.interstitial.activity.MraidInterstitialActivity",
        "net.pubnative.lite.sdk.interstitial.activity.VastInterstitialActivity",
        // 26. Built-in AdVeil Test Simulator Player
        AppConstants.SIMULATED_AD_PLAYER_CLASS
    )

    // 28 Ad SDK package prefixes for obfuscated/renamed ad subclasses
    private val AD_SDK_CLASS_PREFIXES: List<String> = listOf(
        "com.applovin.adview.",
        "com.unity3d.services.ads.",
        "com.unity3d.ads.",
        "com.ironsource.sdk.controller.",
        "com.vungle.ads.internal.ui.",
        "com.vungle.warren.ui.",
        "com.mbridge.msdk.reward.",
        "com.mbridge.msdk.newreward.",
        "com.bytedance.sdk.openadsdk.activity.",
        "com.facebook.ads.",
        "com.chartboost.sdk.view.",
        "com.inmobi.ads.rendering.",
        "com.fyber.inneractive.sdk.activities.",
        "com.tapjoy.TJ",
        "com.moloco.sdk.",
        "sg.bigo.ads.",
        "com.startapp.sdk.ads.",
        "io.bidmachine.rendering.",
        "com.adcolony.sdk.",
        "com.ogury.ad.",
        "com.ogury.ed.internal.",
        "com.smaato.sdk.",
        "com.amazon.device.ads.",
        "com.yandex.mobile.ads.",
        "com.mobilefuse.sdk.",
        "com.my.target.",
        "com.pubmatic.sdk.",
        "net.pubnative.lite.sdk."
    )

    // Non-ad SDK debug/test/privacy/consent utility class tokens (lowercased, checked on simpleName)
    private val EXCLUDED_UTILITY_TOKENS: List<String> = listOf(
        "testsuite",
        "debugactivity",
        "debuggeractivity",
        "mediationdebugger",
        "maxdebugger",
        "privacypolicy",
        "privacyactivity",
        "privacysettings",
        "consentactivity",
        "consentform",
        "cmpactivity",
        "gdpractivity",
        "adinspector",
        "outofcontexttesting",
        "notificationhandler",
        "settingsactivity",
        "preferencesactivity",
        "termsactivity",
        "legalactivity",
        "aboutactivity"
    )

    // Case-sensitive CamelCase ad compound tokens (prevents DownloadActivity, LoadActivity, ReadActivity, etc.)
    private val CAMEL_CASE_AD_REGEX = Regex("""(?:AdActivity|AdUnit|AdPlayer)""")

    // Case-insensitive delimiter-bounded short ad tokens (catches ADACTIVITY, my_ad_activity, sdk_adunit)
    private val DELIMITED_AD_REGEX = Regex(
        "(?:^|[_\\$-])ad_?(?:activity|unit|player)(?:$|[_\\$\\d-])",
        RegexOption.IGNORE_CASE
    )

    // Case-insensitive unambiguous ad format tokens
    private val UNAMBIGUOUS_AD_FORMAT_REGEX = Regex(
        """Reward(?:ed)?[A-Za-z0-9_]{0,20}Video|Rewarded_?Ad|Interstitial|Full_?Screen_?Ad|Full_?Screen_?WebView_?Display|Mraid(?:[A-Za-z0-9_]{0,20})?Activity|Vast(?:[A-Za-z0-9_]{0,20})?Activity""",
        RegexOption.IGNORE_CASE
    )

    // 26 Play Store, OEM app stores & mobile browser / Custom Tabs host packages
    private val REDIRECT_PACKAGES: Set<String> = setOf(
        // App Stores (9)
        "com.android.vending",
        "com.sec.android.app.samsungapps",
        "com.amazon.venezia",
        "com.huawei.appmarket",
        "com.xiaomi.mipicks",
        "com.oppo.market",
        "com.heytap.market",
        "com.bbk.appstore",
        "com.apkpure.aegon",
        // Mobile Browsers & Custom Tabs Hosts (17)
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.focus",
        "com.microsoft.emmx",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.opera.gx",
        "com.brave.browser",
        "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android",
        "com.vivaldi.browser",
        "com.UCMobile.intl",
        "com.kiwibrowser.browser"
    )

    // Default Watch-Ad trigger phrase regexes with word-boundary and optional plural 's' safety
    private val DEFAULT_TRIGGER_REGEXES: List<Regex> = listOf(
        // Noun phrases ending in "ad" (prevents "Play Adventure", "Watch Admin" false positives)
        boundaryRegex("watch ad", optionalPlural = true),
        boundaryRegex("watch an ad", optionalPlural = false),
        boundaryRegex("claim via ad", optionalPlural = true),
        boundaryRegex("revive with ad", optionalPlural = true),
        boundaryRegex("continue with ad", optionalPlural = true),
        boundaryRegex("play ad", optionalPlural = true),
        // Other default Watch-Ad phrases
        boundaryRegex("watch video", optionalPlural = true),
        boundaryRegex("watch a video", optionalPlural = false),
        boundaryRegex("watch to earn", optionalPlural = false),
        boundaryRegex("watch for reward", optionalPlural = true),
        boundaryRegex("watch & earn", optionalPlural = false),
        boundaryRegex("watch and earn", optionalPlural = false),
        boundaryRegex("free reward", optionalPlural = true),
        boundaryRegex("get free", optionalPlural = false),
        boundaryRegex("double reward", optionalPlural = true),
        boundaryRegex("2x reward", optionalPlural = true),
        boundaryRegex("extra life", optionalPlural = false),
        boundaryRegex("bonus video", optionalPlural = true),
        boundaryRegex("rewarded video", optionalPlural = true)
    )

    fun classifyWindow(packageName: String?, className: String?): WindowClassification {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() }
        val rawClass = className?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedClass = when {
            rawClass == null -> null
            rawClass.startsWith(".") && pkg != null -> "$pkg$rawClass"
            else -> rawClass
        }

        // Step A1: Protected System Packages (checked FIRST)
        if (pkg != null && pkg in AppConstants.PROTECTED_SYSTEM_PACKAGES) {
            return WindowClassification.SYSTEM_EXCLUDED
        }

        // Step A2: AdVeil self-handling (ONLY SimulatedAdPlayerActivity is an ad; all others are NORMAL_APP)
        if (pkg == AppConstants.ADVEIL_PACKAGE) {
            return if (resolvedClass == AppConstants.SIMULATED_AD_PLAYER_CLASS) {
                WindowClassification.KNOWN_AD_EXACT
            } else {
                WindowClassification.NORMAL_APP
            }
        }
        if (resolvedClass != null && resolvedClass.startsWith("${AppConstants.ADVEIL_PACKAGE}.")) {
            return if (resolvedClass == AppConstants.SIMULATED_AD_PLAYER_CLASS) {
                WindowClassification.KNOWN_AD_EXACT
            } else {
                WindowClassification.NORMAL_APP
            }
        }

        // Step E: Store & Browser Redirect Targets (evaluated before ad class heuristics)
        if (pkg != null && pkg in REDIRECT_PACKAGES) {
            return WindowClassification.REDIRECT_TARGET
        }

        // Null/blank class guard
        if (resolvedClass == null) {
            return WindowClassification.NORMAL_APP
        }

        // Step B: Exact Ad Activity Class Match
        if (resolvedClass in EXACT_AD_ACTIVITIES) {
            return WindowClassification.KNOWN_AD_EXACT
        }

        // Step C0: Non-ad SDK utility / debug / consent exclusion guard
        val simpleName = resolvedClass.substringAfterLast('.').substringAfterLast('$')
        if (isExcludedUtilityClass(simpleName)) {
            return WindowClassification.NORMAL_APP
        }

        // Step C: Ad SDK Package Prefix Match
        if (AD_SDK_CLASS_PREFIXES.any { resolvedClass.startsWith(it) }) {
            return WindowClassification.KNOWN_AD_PREFIX
        }

        // Step D: Generic Ad Activity Regex Fallback (evaluated on simpleName only)
        if (matchesGenericAdRegex(simpleName)) {
            return WindowClassification.GENERIC_AD_REGEX
        }

        return WindowClassification.NORMAL_APP
    }

    fun isKnownAdWindow(packageName: String?, className: String?): Boolean {
        return when (classifyWindow(packageName, className)) {
            WindowClassification.KNOWN_AD_EXACT,
            WindowClassification.KNOWN_AD_PREFIX,
            WindowClassification.GENERIC_AD_REGEX -> true
            WindowClassification.REDIRECT_TARGET,
            WindowClassification.SYSTEM_EXCLUDED,
            WindowClassification.NORMAL_APP -> false
        }
    }

    fun isRedirectPackage(packageName: String?): Boolean {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return pkg in REDIRECT_PACKAGES
    }

    fun isProtectedSystemPackage(packageName: String?): Boolean {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return pkg in AppConstants.PROTECTED_SYSTEM_PACKAGES
    }

    fun isLauncherPackage(packageName: String?): Boolean {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return pkg in AppConstants.LAUNCHER_PACKAGES
    }

    fun isWatchAdTriggerText(
        text: String?,
        contentDescription: String? = null,
        customKeywords: List<String> = emptyList()
    ): Boolean {
        val normalizedCustomKeywords = customKeywords.mapNotNull { raw ->
            val normalized = raw.trim().replace(WHITESPACE_REGEX, " ").lowercase(Locale.ROOT)
            normalized.takeIf { it.length >= MIN_CUSTOM_KEYWORD_LENGTH }
        }

        return matchesTriggerCandidate(text, normalizedCustomKeywords) ||
            matchesTriggerCandidate(contentDescription, normalizedCustomKeywords)
    }

    private fun matchesTriggerCandidate(
        rawCandidate: String?,
        normalizedCustomKeywords: List<String>
    ): Boolean {
        val trimmed = rawCandidate?.trim() ?: return false
        if (trimmed.isEmpty() || trimmed.length > MAX_TRIGGER_TEXT_LENGTH) {
            return false
        }

        val normalized = trimmed.replace(WHITESPACE_REGEX, " ").lowercase(Locale.ROOT)
        if (DEFAULT_TRIGGER_REGEXES.any { it.containsMatchIn(normalized) }) {
            return true
        }
        return normalizedCustomKeywords.any { normalized.contains(it) }
    }

    private fun isExcludedUtilityClass(simpleName: String): Boolean {
        if (simpleName.isEmpty()) return false
        val lower = simpleName.lowercase(Locale.ROOT)
        if (lower == "simulatedadactivity") return true
        return EXCLUDED_UTILITY_TOKENS.any { lower.contains(it) }
    }

    private fun matchesGenericAdRegex(simpleName: String): Boolean {
        if (simpleName.isEmpty()) return false
        return CAMEL_CASE_AD_REGEX.containsMatchIn(simpleName) ||
            DELIMITED_AD_REGEX.containsMatchIn(simpleName) ||
            UNAMBIGUOUS_AD_FORMAT_REGEX.containsMatchIn(simpleName)
    }

    private fun boundaryRegex(phrase: String, optionalPlural: Boolean): Regex {
        val escaped = Regex.escape(phrase)
        val suffix = if (optionalPlural) "s?" else ""
        return Regex("""(?<![a-z0-9])$escaped$suffix(?![a-z0-9])""")
    }
}
