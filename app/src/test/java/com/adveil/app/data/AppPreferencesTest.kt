package com.adveil.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.adveil.app.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppPreferencesTest {

    private lateinit var context: Context
    private lateinit var rawPrefs: SharedPreferences
    private lateinit var prefs: AppPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        rawPrefs = context.getSharedPreferences(AppPreferences.PREFS_NAME, Context.MODE_PRIVATE)
        rawPrefs.edit().clear().commit()
        prefs = AppPreferences.from(context)
    }

    @Test
    fun robolectricSmokeTest_applicationContextResourcesAndPreferencesFrom() {
        assertEquals("com.adveil.app", context.packageName)
        assertEquals("adveil_prefs", AppPreferences.PREFS_NAME)

        // Verify cross-instance persistence via AppPreferences.from(context)
        prefs.isEnabled = false
        prefs.simulatorCoins = 200
        val secondInstance = AppPreferences.from(context)
        assertFalse(secondInstance.isEnabled)
        assertEquals(200, secondInstance.simulatorCoins)

        // Verify key M1 XML resources and drawables resolve cleanly under SDK 35
        assertEquals("AdVeil", context.getString(R.string.app_name))
        assertEquals("Playing ad in background.", context.getString(R.string.overlay_title))
        assertEquals("Show Ad", context.getString(R.string.overlay_btn_show_ad))
        assertEquals("Watch Ad (+100 Coins)", context.getString(R.string.sim_btn_watch_ad))
        assertNotNull(context.resources.getXml(R.xml.accessibility_service_config))
        assertNotNull(ContextCompat.getDrawable(context, R.mipmap.ic_launcher))
        assertNotNull(ContextCompat.getDrawable(context, R.mipmap.ic_launcher_round))

        val drawables = listOf(
            R.drawable.ic_shield_check,
            R.drawable.ic_apps,
            R.drawable.ic_tune,
            R.drawable.ic_play_circle,
            R.drawable.ic_chevron_right,
            R.drawable.ic_expand_more,
            R.drawable.ic_info,
            R.drawable.ic_close,
            R.drawable.ic_fast_forward,
            R.drawable.bg_status_pill,
            R.drawable.bg_escape_button
        )
        drawables.forEach { resId ->
            assertNotNull("Expected drawable $resId to load", ContextCompat.getDrawable(context, resId))
        }
    }

    @Test
    fun appConstants_launchersAndProtectedPackagesCoverage() {
        assertEquals("com.adveil.app", AppConstants.ADVEIL_PACKAGE)
        assertEquals("com.adveil.app.ui.SimulatedAdActivity", AppConstants.SIMULATED_AD_HOST_CLASS)
        assertEquals("com.adveil.app.ui.SimulatedAdPlayerActivity", AppConstants.SIMULATED_AD_PLAYER_CLASS)

        val expectedLaunchers = listOf(
            "com.android.launcher",
            "com.android.launcher3",
            "com.google.android.apps.nexuslauncher",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.huawei.android.launcher",
            "com.oppo.launcher",
            "net.oneplus.launcher",
            "com.oneplus.launcher",
            "com.teslacoilsw.launcher",
            "com.microsoft.launcher"
        )
        expectedLaunchers.forEach { pkg ->
            assertTrue("Missing launcher $pkg", pkg in AppConstants.LAUNCHER_PACKAGES)
        }

        assertTrue(AppConstants.PROTECTED_SYSTEM_PACKAGES.containsAll(AppConstants.LAUNCHER_PACKAGES))

        val expectedProtected = listOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.server.telecom",
            "com.android.phone",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard"
        )
        expectedProtected.forEach { pkg ->
            assertTrue("Missing protected system pkg $pkg", pkg in AppConstants.PROTECTED_SYSTEM_PACKAGES)
        }

        // Must NOT include AdVeil itself or store/browser redirect targets
        assertFalse(AppConstants.ADVEIL_PACKAGE in AppConstants.PROTECTED_SYSTEM_PACKAGES)
        assertFalse("com.android.vending" in AppConstants.PROTECTED_SYSTEM_PACKAGES)
        assertFalse("com.sec.android.app.samsungapps" in AppConstants.PROTECTED_SYSTEM_PACKAGES)
        assertFalse("com.android.chrome" in AppConstants.PROTECTED_SYSTEM_PACKAGES)
        assertFalse("org.mozilla.firefox" in AppConstants.PROTECTED_SYSTEM_PACKAGES)
    }

    @Test
    fun defaults_matchAutomationConfigContract() {
        assertTrue(prefs.isEnabled)
        assertEquals(AppFilterMode.ALL_EXCEPT_EXCLUDED, prefs.appFilterMode)
        assertEquals(emptySet<String>(), prefs.excludedPackages)
        assertEquals(emptySet<String>(), prefs.allowlistedPackages)
        assertTrue(prefs.detectWatchAdClicks)
        assertEquals(emptyList<String>(), prefs.customTriggerKeywords)
        assertEquals(15, prefs.minWaitBeforeHeuristicCloseSec)
        assertEquals(38, prefs.fallbackBackTimeoutSec)
        assertEquals(90, prefs.maxFailsafeTimeoutSec)
        assertTrue(prefs.enableCornerFallback)
        assertTrue(prefs.enableStoreRedirectGuard)
        assertEquals(0L, prefs.adsHiddenCount)
        assertEquals(0L, prefs.totalSecondsHidden)
        assertEquals(0, prefs.simulatorCoins)

        assertEquals(AutomationConfig(), prefs.getAutomationConfig())
    }

    @Test
    fun timingBounds_clampingMinMaxAndCrossFieldWriteOrders() {
        // Clamp below min & above max for minWait
        prefs.minWaitBeforeHeuristicCloseSec = 0
        assertEquals(3, prefs.minWaitBeforeHeuristicCloseSec)
        prefs.minWaitBeforeHeuristicCloseSec = 100
        assertEquals(60, prefs.minWaitBeforeHeuristicCloseSec)
        assertEquals(65, prefs.fallbackBackTimeoutSec)
        assertEquals(90, prefs.maxFailsafeTimeoutSec)

        // Cascade nudge all the way through failsafe when minWait increases
        prefs.minWaitBeforeHeuristicCloseSec = 15
        prefs.fallbackBackTimeoutSec = 38
        prefs.maxFailsafeTimeoutSec = 60
        prefs.minWaitBeforeHeuristicCloseSec = 60
        assertEquals(60, prefs.minWaitBeforeHeuristicCloseSec)
        assertEquals(65, prefs.fallbackBackTimeoutSec)
        assertEquals(75, prefs.maxFailsafeTimeoutSec)

        // Increasing fallbackBack nudges failsafe
        prefs.fallbackBackTimeoutSec = 110
        assertEquals(110, prefs.fallbackBackTimeoutSec)
        assertEquals(120, prefs.maxFailsafeTimeoutSec)

        prefs.fallbackBackTimeoutSec = 500
        assertEquals(120, prefs.fallbackBackTimeoutSec)
        assertEquals(130, prefs.maxFailsafeTimeoutSec)

        // Decreasing fallbackBack below minWait + 5 clamps without overwriting minWait
        prefs.minWaitBeforeHeuristicCloseSec = 30
        prefs.fallbackBackTimeoutSec = 20
        assertEquals(30, prefs.minWaitBeforeHeuristicCloseSec)
        assertEquals(35, prefs.fallbackBackTimeoutSec)

        // Decreasing failsafe below fallbackBack + 10 clamps without overwriting fallbackBack
        prefs.maxFailsafeTimeoutSec = 25
        assertEquals(35, prefs.fallbackBackTimeoutSec)
        assertEquals(45, prefs.maxFailsafeTimeoutSec)

        // Exceeding max failsafe clamps to 300
        prefs.maxFailsafeTimeoutSec = 999
        assertEquals(300, prefs.maxFailsafeTimeoutSec)

        // Reach exact minimums (3, 10, 20) from maximums (60, 120, 300)
        prefs.minWaitBeforeHeuristicCloseSec = 60
        prefs.fallbackBackTimeoutSec = 120
        prefs.maxFailsafeTimeoutSec = 300
        assertEquals(Triple(60, 120, 300), Triple(prefs.minWaitBeforeHeuristicCloseSec, prefs.fallbackBackTimeoutSec, prefs.maxFailsafeTimeoutSec))

        prefs.minWaitBeforeHeuristicCloseSec = 3
        assertEquals(Triple(3, 120, 300), Triple(prefs.minWaitBeforeHeuristicCloseSec, prefs.fallbackBackTimeoutSec, prefs.maxFailsafeTimeoutSec))
        prefs.fallbackBackTimeoutSec = 10
        assertEquals(Triple(3, 10, 300), Triple(prefs.minWaitBeforeHeuristicCloseSec, prefs.fallbackBackTimeoutSec, prefs.maxFailsafeTimeoutSec))
        prefs.maxFailsafeTimeoutSec = 20
        assertEquals(Triple(3, 10, 20), Triple(prefs.minWaitBeforeHeuristicCloseSec, prefs.fallbackBackTimeoutSec, prefs.maxFailsafeTimeoutSec))
    }

    @Test
    fun timingBounds_corruptedRawPreferencesAreClampedOnReadAndSelfHealedOnWrite() {
        val corruptedCases = listOf(
            Triple(-5, -10, -20) to Triple(3, 10, 20),
            Triple(999, 10, 20) to Triple(60, 65, 75),
            Triple(50, 20, 25) to Triple(50, 55, 65),
            Triple(15, 120, 90) to Triple(15, 120, 130)
        )

        corruptedCases.forEach { (raw, expected) ->
            rawPrefs.edit()
                .putInt("min_wait_heuristic_sec", raw.first)
                .putInt("fallback_back_timeout_sec", raw.second)
                .putInt("max_failsafe_timeout_sec", raw.third)
                .commit()

            assertEquals(expected.first, prefs.minWaitBeforeHeuristicCloseSec)
            assertEquals(expected.second, prefs.fallbackBackTimeoutSec)
            assertEquals(expected.third, prefs.maxFailsafeTimeoutSec)

            val cfg = prefs.getAutomationConfig()
            assertEquals(expected.first, cfg.minWaitBeforeHeuristicCloseSec)
            assertEquals(expected.second, cfg.fallbackBackTimeoutSec)
            assertEquals(expected.third, cfg.maxFailsafeTimeoutSec)
            assertTrue(cfg.minWaitBeforeHeuristicCloseSec in 3..60)
            assertTrue(cfg.fallbackBackTimeoutSec in 10..120)
            assertTrue(cfg.maxFailsafeTimeoutSec in 20..300)
            assertTrue(cfg.fallbackBackTimeoutSec >= cfg.minWaitBeforeHeuristicCloseSec + 5)
            assertTrue(cfg.maxFailsafeTimeoutSec >= cfg.fallbackBackTimeoutSec + 10)
        }

        // Wrong-type corruption across keys must never throw ClassCastException
        rawPrefs.edit()
            .putString("master_enabled", "not_a_boolean")
            .putString("app_filter_mode", "UNKNOWN_MODE")
            .putInt("excluded_packages", 123)
            .putBoolean("allowlisted_packages", true)
            .putString("min_wait_heuristic_sec", "bad_int")
            .putString("fallback_back_timeout_sec", "bad_int")
            .putString("max_failsafe_timeout_sec", "bad_int")
            .putInt("custom_trigger_keywords", 42)
            .putLong("stats_ads_hidden", -10L)
            .putString("stats_total_seconds", "bad_long")
            .putInt("simulator_coins", -500)
            .commit()

        assertTrue(prefs.isEnabled)
        assertEquals(AppFilterMode.ALL_EXCEPT_EXCLUDED, prefs.appFilterMode)
        assertEquals(emptySet<String>(), prefs.excludedPackages)
        assertEquals(emptySet<String>(), prefs.allowlistedPackages)
        assertEquals(15, prefs.minWaitBeforeHeuristicCloseSec)
        assertEquals(38, prefs.fallbackBackTimeoutSec)
        assertEquals(90, prefs.maxFailsafeTimeoutSec)
        assertEquals(emptyList<String>(), prefs.customTriggerKeywords)
        assertEquals(0L, prefs.adsHiddenCount)
        assertEquals(0L, prefs.totalSecondsHidden)
        assertEquals(0, prefs.simulatorCoins)

        // Writing heals raw preferences cleanly
        prefs.minWaitBeforeHeuristicCloseSec = 20
        assertEquals(20, rawPrefs.getInt("min_wait_heuristic_sec", -1))
        assertEquals(38, rawPrefs.getInt("fallback_back_timeout_sec", -1))
        assertEquals(90, rawPrefs.getInt("max_failsafe_timeout_sec", -1))
    }

    @Test
    fun shouldMonitorPackage_fullDecisionMatrix() {
        val gamePkg = "com.example.game"
        val otherPkg = "com.example.other"

        // Master disabled blocks EVERYTHING including simulator
        prefs.isEnabled = false
        prefs.appFilterMode = AppFilterMode.ONLY_ALLOWLISTED
        prefs.allowlistedPackages = setOf(gamePkg)
        assertFalse(prefs.shouldMonitorPackage(gamePkg))
        assertFalse(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, AppConstants.SIMULATED_AD_PLAYER_CLASS))
        assertFalse(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, AppConstants.SIMULATED_AD_HOST_CLASS))

        // Re-enable master
        prefs.isEnabled = true

        // Blank/whitespace package is always false
        prefs.appFilterMode = AppFilterMode.ALL_EXCEPT_EXCLUDED
        assertFalse(prefs.shouldMonitorPackage(""))
        assertFalse(prefs.shouldMonitorPackage("   "))

        // Built-in simulator player & host are ALWAYS monitored regardless of mode or exclusion sets
        prefs.excludedPackages = setOf(AppConstants.ADVEIL_PACKAGE)
        prefs.allowlistedPackages = emptySet()
        assertTrue(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, AppConstants.SIMULATED_AD_PLAYER_CLASS))
        assertTrue(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, AppConstants.SIMULATED_AD_HOST_CLASS))

        prefs.appFilterMode = AppFilterMode.ONLY_ALLOWLISTED
        assertTrue(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, AppConstants.SIMULATED_AD_PLAYER_CLASS))
        assertTrue(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, AppConstants.SIMULATED_AD_HOST_CLASS))

        // Other AdVeil activities & null class are NEVER monitored even if ADVEIL_PACKAGE is allowlisted
        prefs.allowlistedPackages = setOf(AppConstants.ADVEIL_PACKAGE)
        assertFalse(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, null))
        assertFalse(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, "com.adveil.app.ui.MainActivity"))
        assertFalse(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, "com.adveil.app.ui.SettingsActivity"))
        assertFalse(prefs.shouldMonitorPackage(AppConstants.ADVEIL_PACKAGE, "com.adveil.app.ui.AppFilterActivity"))

        // Protected system packages are NEVER monitored even if allowlisted
        val protectedSamples = setOf(
            "com.android.systemui",
            "com.android.settings",
            "android",
            "com.google.android.apps.nexuslauncher",
            "com.google.android.inputmethod.latin",
            "com.android.permissioncontroller",
            "com.android.packageinstaller"
        )
        prefs.allowlistedPackages = protectedSamples
        protectedSamples.forEach { pkg ->
            assertFalse("Protected pkg $pkg must not be monitored in ONLY_ALLOWLISTED", prefs.shouldMonitorPackage(pkg))
        }
        prefs.appFilterMode = AppFilterMode.ALL_EXCEPT_EXCLUDED
        protectedSamples.forEach { pkg ->
            assertFalse("Protected pkg $pkg must not be monitored in ALL_EXCEPT_EXCLUDED", prefs.shouldMonitorPackage(pkg))
        }

        // Normal apps in ALL_EXCEPT_EXCLUDED
        prefs.excludedPackages = setOf(otherPkg)
        assertTrue(prefs.shouldMonitorPackage(gamePkg))
        assertFalse(prefs.shouldMonitorPackage(otherPkg))

        // Normal apps in ONLY_ALLOWLISTED
        prefs.appFilterMode = AppFilterMode.ONLY_ALLOWLISTED
        prefs.allowlistedPackages = setOf(gamePkg)
        assertTrue(prefs.shouldMonitorPackage(gamePkg))
        assertFalse(prefs.shouldMonitorPackage(otherPkg))
    }

    @Test
    fun modeAwareAppFilterHelpers_setAppActiveAndIsAppActiveInFilter() {
        val gamePkg = "com.example.game"
        val otherPkg = "com.example.other"

        // ALL_EXCEPT_EXCLUDED mode
        prefs.appFilterMode = AppFilterMode.ALL_EXCEPT_EXCLUDED
        assertTrue(prefs.isAppActiveInFilter(gamePkg))
        prefs.setAppActive(gamePkg, false)
        assertFalse(prefs.isAppActiveInFilter(gamePkg))
        assertTrue(gamePkg in prefs.excludedPackages)
        assertTrue(prefs.allowlistedPackages.isEmpty())

        prefs.setAppActive(gamePkg, true)
        assertTrue(prefs.isAppActiveInFilter(gamePkg))
        assertFalse(gamePkg in prefs.excludedPackages)

        // ONLY_ALLOWLISTED mode keeps excludedPackages isolated
        prefs.setAppActive(otherPkg, false)
        prefs.appFilterMode = AppFilterMode.ONLY_ALLOWLISTED
        assertFalse(prefs.isAppActiveInFilter(gamePkg))
        prefs.setAppActive(gamePkg, true)
        assertTrue(prefs.isAppActiveInFilter(gamePkg))
        assertEquals(setOf(gamePkg), prefs.allowlistedPackages)
        assertEquals(setOf(otherPkg), prefs.excludedPackages)

        prefs.setAppActive(gamePkg, false)
        assertFalse(prefs.isAppActiveInFilter(gamePkg))
        assertTrue(prefs.allowlistedPackages.isEmpty())

        // Independent of master isEnabled
        prefs.isEnabled = false
        prefs.setAppActive(gamePkg, true)
        assertTrue(prefs.isAppActiveInFilter(gamePkg))

        // Always false for blank, ADVEIL_PACKAGE, and protected system packages
        assertFalse(prefs.isAppActiveInFilter(""))
        assertFalse(prefs.isAppActiveInFilter("   "))
        assertFalse(prefs.isAppActiveInFilter(AppConstants.ADVEIL_PACKAGE))
        assertFalse(prefs.isAppActiveInFilter("com.android.systemui"))

        // Blank setAppActive is a no-op
        prefs.setAppActive("   ", true)
        assertEquals(setOf(gamePkg), prefs.allowlistedPackages)
    }

    @Test
    fun stringSetDefensiveCopy_mutationsDoNotCorruptStoredPrefs() {
        val mutableExcluded = mutableSetOf("com.example.a", "  ", " com.example.b ")
        prefs.excludedPackages = mutableExcluded
        mutableExcluded.add("com.example.mutated")

        assertEquals(setOf("com.example.a", "com.example.b"), prefs.excludedPackages)

        val mutableAllowlisted = mutableSetOf("com.example.x")
        prefs.allowlistedPackages = mutableAllowlisted
        mutableAllowlisted.clear()

        val reloaded = AppPreferences.from(context)
        assertEquals(setOf("com.example.x"), reloaded.allowlistedPackages)

        // Successive updates persist reliably
        reloaded.excludedPackages = reloaded.excludedPackages + "com.example.c"
        assertEquals(
            setOf("com.example.a", "com.example.b", "com.example.c"),
            AppPreferences.from(context).excludedPackages
        )
    }

    @Test
    fun sanitizeKeywords_delimitersTrimLocaleLengthDistinctAndCap() {
        assertEquals(emptyList<String>(), AppPreferences.sanitizeKeywords(""))
        assertEquals(emptyList<String>(), AppPreferences.sanitizeKeywords("   , \n \r\n , "))

        // Delimiters, trim, lowercase, length bounds (3..64), dedup preserving order
        val exactly64 = "a".repeat(64)
        val tooLong65 = "b".repeat(65)
        val raw = "  ab  ,  ABC , Watch Ad\nwatch ad\r\n$exactly64, $tooLong65,  xy , Free Gems "
        assertEquals(
            listOf("abc", "watch ad", exactly64, "free gems"),
            AppPreferences.sanitizeKeywords(raw)
        )

        // Turkish locale resilience (Locale.ROOT must map 'I' -> 'i', not dotless 'ı')
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(listOf("watch_i"), AppPreferences.sanitizeKeywords("WATCH_I"))
        } finally {
            Locale.setDefault(previousLocale)
        }

        // Distinct runs before take(30) so duplicates and short tokens do not steal cap slots
        val manyWithDups = buildString {
            repeat(10) { append("dup, ab, ") }
            for (i in 1..35) {
                append("kw_$i, ")
            }
        }
        val capped = AppPreferences.sanitizeKeywords(manyWithDups)
        assertEquals(30, capped.size)
        assertEquals("dup", capped.first())
        assertEquals("kw_29", capped.last())

        // Setter/getter round-trip and raw corruption sanitization on read
        prefs.customTriggerKeywords = listOf("  Bonus Spin ", "ab", "BONUS SPIN", "Claim Video")
        assertEquals(listOf("bonus spin", "claim video"), prefs.customTriggerKeywords)

        rawPrefs.edit().putString("custom_trigger_keywords", "x,  FREE COINS \r\n free coins , ok").commit()
        assertEquals(listOf("free coins"), prefs.customTriggerKeywords)
    }

    @Test
    fun statsAndSimulatorCoins_monotonicAndNonNegative() {
        prefs.recordAdHidden(30L)
        prefs.recordAdHidden(45L)
        assertEquals(2L, prefs.adsHiddenCount)
        assertEquals(75L, prefs.totalSecondsHidden)

        // Zero and negative durations still increment count by 1 and add 0 seconds
        prefs.recordAdHidden(0L)
        prefs.recordAdHidden(-20L)
        assertEquals(4L, prefs.adsHiddenCount)
        assertEquals(75L, prefs.totalSecondsHidden)

        prefs.simulatorCoins = 100
        assertEquals(100, prefs.simulatorCoins)
        prefs.simulatorCoins = -50
        assertEquals(0, prefs.simulatorCoins)
    }

    @Test
    fun resetAutomationDefaults_resetsOnlyAutomationKeysAndPreservesUserState() {
        // Mutate all 14 persisted properties away from defaults
        prefs.isEnabled = false
        prefs.appFilterMode = AppFilterMode.ONLY_ALLOWLISTED
        prefs.excludedPackages = setOf("com.example.excl")
        prefs.allowlistedPackages = setOf("com.example.allow")
        prefs.detectWatchAdClicks = false
        prefs.customTriggerKeywords = listOf("bonus spin", "free gems")
        prefs.minWaitBeforeHeuristicCloseSec = 40
        prefs.fallbackBackTimeoutSec = 70
        prefs.maxFailsafeTimeoutSec = 150
        prefs.enableCornerFallback = false
        prefs.enableStoreRedirectGuard = false
        prefs.recordAdHidden(42L)
        prefs.simulatorCoins = 300

        prefs.resetAutomationDefaults()

        // 7 automation settings reset to exact defaults
        assertTrue(prefs.detectWatchAdClicks)
        assertEquals(emptyList<String>(), prefs.customTriggerKeywords)
        assertEquals(15, prefs.minWaitBeforeHeuristicCloseSec)
        assertEquals(38, prefs.fallbackBackTimeoutSec)
        assertEquals(90, prefs.maxFailsafeTimeoutSec)
        assertTrue(prefs.enableCornerFallback)
        assertTrue(prefs.enableStoreRedirectGuard)

        // 7 non-automation properties strictly preserved
        assertFalse(prefs.isEnabled)
        assertEquals(AppFilterMode.ONLY_ALLOWLISTED, prefs.appFilterMode)
        assertEquals(setOf("com.example.excl"), prefs.excludedPackages)
        assertEquals(setOf("com.example.allow"), prefs.allowlistedPackages)
        assertEquals(1L, prefs.adsHiddenCount)
        assertEquals(42L, prefs.totalSecondsHidden)
        assertEquals(300, prefs.simulatorCoins)
    }
}
