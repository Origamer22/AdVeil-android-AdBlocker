package com.adveil.app.data

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

class AppPreferences(private val prefs: SharedPreferences) {

    var isEnabled: Boolean
        get() = safeGetBoolean(KEY_MASTER_ENABLED, DEFAULT_IS_ENABLED)
        set(value) {
            prefs.edit().putBoolean(KEY_MASTER_ENABLED, value).apply()
        }

    var appFilterMode: AppFilterMode
        get() {
            val raw = safeGetString(KEY_APP_FILTER_MODE, AppFilterMode.ALL_EXCEPT_EXCLUDED.name)
            return AppFilterMode.entries.firstOrNull { it.name == raw }
                ?: AppFilterMode.ALL_EXCEPT_EXCLUDED
        }
        set(value) {
            prefs.edit().putString(KEY_APP_FILTER_MODE, value.name).apply()
        }

    var excludedPackages: Set<String>
        get() = safeGetStringSet(KEY_EXCLUDED_PACKAGES)
        set(value) {
            writeStringSet(KEY_EXCLUDED_PACKAGES, value)
        }

    var allowlistedPackages: Set<String>
        get() = safeGetStringSet(KEY_ALLOWLISTED_PACKAGES)
        set(value) {
            writeStringSet(KEY_ALLOWLISTED_PACKAGES, value)
        }

    var detectWatchAdClicks: Boolean
        get() = safeGetBoolean(KEY_DETECT_WATCH_AD_CLICKS, DEFAULT_DETECT_WATCH_AD_CLICKS)
        set(value) {
            prefs.edit().putBoolean(KEY_DETECT_WATCH_AD_CLICKS, value).apply()
        }

    var customTriggerKeywords: List<String>
        get() = sanitizeKeywords(safeGetString(KEY_CUSTOM_TRIGGER_KEYWORDS, ""))
        set(value) {
            val sanitized = sanitizeKeywords(value.joinToString("\n"))
            prefs.edit().putString(KEY_CUSTOM_TRIGGER_KEYWORDS, sanitized.joinToString(",")).apply()
        }

    var minWaitBeforeHeuristicCloseSec: Int
        get() = readNormalizedTimings().first
        set(value) {
            val (_, curFallback, curFailsafe) = readNormalizedTimings()
            val newMinWait = value.coerceIn(MIN_WAIT_MIN, MIN_WAIT_MAX)
            val newFallback = curFallback.coerceIn(
                maxOf(FALLBACK_MIN, newMinWait + MIN_WAIT_TO_FALLBACK_GAP),
                FALLBACK_MAX
            )
            val newFailsafe = curFailsafe.coerceIn(
                maxOf(FAILSAFE_MIN, newFallback + FALLBACK_TO_FAILSAFE_GAP),
                FAILSAFE_MAX
            )
            writeTimings(newMinWait, newFallback, newFailsafe)
        }

    var fallbackBackTimeoutSec: Int
        get() = readNormalizedTimings().second
        set(value) {
            val (curMinWait, _, curFailsafe) = readNormalizedTimings()
            val newFallback = value.coerceIn(
                maxOf(FALLBACK_MIN, curMinWait + MIN_WAIT_TO_FALLBACK_GAP),
                FALLBACK_MAX
            )
            val newFailsafe = curFailsafe.coerceIn(
                maxOf(FAILSAFE_MIN, newFallback + FALLBACK_TO_FAILSAFE_GAP),
                FAILSAFE_MAX
            )
            writeTimings(curMinWait, newFallback, newFailsafe)
        }

    var maxFailsafeTimeoutSec: Int
        get() = readNormalizedTimings().third
        set(value) {
            val (curMinWait, curFallback, _) = readNormalizedTimings()
            val newFailsafe = value.coerceIn(
                maxOf(FAILSAFE_MIN, curFallback + FALLBACK_TO_FAILSAFE_GAP),
                FAILSAFE_MAX
            )
            writeTimings(curMinWait, curFallback, newFailsafe)
        }

    var enableCornerFallback: Boolean
        get() = safeGetBoolean(KEY_ENABLE_CORNER_FALLBACK, DEFAULT_ENABLE_CORNER_FALLBACK)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLE_CORNER_FALLBACK, value).apply()
        }

    var enableStoreRedirectGuard: Boolean
        get() = safeGetBoolean(KEY_ENABLE_STORE_REDIRECT_GUARD, DEFAULT_ENABLE_STORE_REDIRECT_GUARD)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLE_STORE_REDIRECT_GUARD, value).apply()
        }

    val adsHiddenCount: Long
        get() = safeGetLong(KEY_STATS_ADS_HIDDEN, 0L).coerceAtLeast(0L)

    val totalSecondsHidden: Long
        get() = safeGetLong(KEY_STATS_TOTAL_SECONDS, 0L).coerceAtLeast(0L)

    var simulatorCoins: Int
        get() = safeGetInt(KEY_SIMULATOR_COINS, 0).coerceAtLeast(0)
        set(value) {
            prefs.edit().putInt(KEY_SIMULATOR_COINS, value.coerceAtLeast(0)).apply()
        }

    fun getAutomationConfig(): AutomationConfig {
        val (minWait, fallback, failsafe) = readNormalizedTimings()
        return AutomationConfig(
            isEnabled = isEnabled,
            appFilterMode = appFilterMode,
            excludedPackages = excludedPackages,
            allowlistedPackages = allowlistedPackages,
            detectWatchAdClicks = detectWatchAdClicks,
            customTriggerKeywords = customTriggerKeywords,
            minWaitBeforeHeuristicCloseSec = minWait,
            fallbackBackTimeoutSec = fallback,
            maxFailsafeTimeoutSec = failsafe,
            enableCornerFallback = enableCornerFallback,
            enableStoreRedirectGuard = enableStoreRedirectGuard
        )
    }

    fun shouldMonitorPackage(packageName: String, className: String? = null): Boolean {
        if (!isEnabled) return false
        if (packageName.isBlank()) return false
        if (packageName == AppConstants.ADVEIL_PACKAGE) {
            return className == AppConstants.SIMULATED_AD_PLAYER_CLASS ||
                className == AppConstants.SIMULATED_AD_HOST_CLASS
        }
        if (packageName in AppConstants.PROTECTED_SYSTEM_PACKAGES) return false
        return when (appFilterMode) {
            AppFilterMode.ALL_EXCEPT_EXCLUDED -> packageName !in excludedPackages
            AppFilterMode.ONLY_ALLOWLISTED -> packageName in allowlistedPackages
        }
    }

    fun isAppActiveInFilter(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        if (packageName == AppConstants.ADVEIL_PACKAGE) return false
        if (packageName in AppConstants.PROTECTED_SYSTEM_PACKAGES) return false
        return when (appFilterMode) {
            AppFilterMode.ALL_EXCEPT_EXCLUDED -> packageName !in excludedPackages
            AppFilterMode.ONLY_ALLOWLISTED -> packageName in allowlistedPackages
        }
    }

    fun setAppActive(packageName: String, active: Boolean) {
        val trimmed = packageName.trim()
        if (trimmed.isEmpty()) return
        when (appFilterMode) {
            AppFilterMode.ALL_EXCEPT_EXCLUDED -> {
                val updated = excludedPackages.toMutableSet()
                if (active) updated.remove(trimmed) else updated.add(trimmed)
                excludedPackages = updated
            }
            AppFilterMode.ONLY_ALLOWLISTED -> {
                val updated = allowlistedPackages.toMutableSet()
                if (active) updated.add(trimmed) else updated.remove(trimmed)
                allowlistedPackages = updated
            }
        }
    }

    fun recordAdHidden(durationSec: Long) {
        val nextCount = adsHiddenCount + 1L
        val nextSeconds = totalSecondsHidden + durationSec.coerceAtLeast(0L)
        prefs.edit()
            .putLong(KEY_STATS_ADS_HIDDEN, nextCount)
            .putLong(KEY_STATS_TOTAL_SECONDS, nextSeconds)
            .apply()
    }

    fun resetAutomationDefaults() {
        prefs.edit()
            .putBoolean(KEY_DETECT_WATCH_AD_CLICKS, DEFAULT_DETECT_WATCH_AD_CLICKS)
            .putString(KEY_CUSTOM_TRIGGER_KEYWORDS, "")
            .putInt(KEY_MIN_WAIT_HEURISTIC_SEC, DEFAULT_MIN_WAIT_SEC)
            .putInt(KEY_FALLBACK_BACK_TIMEOUT_SEC, DEFAULT_FALLBACK_BACK_SEC)
            .putInt(KEY_MAX_FAILSAFE_TIMEOUT_SEC, DEFAULT_MAX_FAILSAFE_SEC)
            .putBoolean(KEY_ENABLE_CORNER_FALLBACK, DEFAULT_ENABLE_CORNER_FALLBACK)
            .putBoolean(KEY_ENABLE_STORE_REDIRECT_GUARD, DEFAULT_ENABLE_STORE_REDIRECT_GUARD)
            .apply()
    }

    private fun readNormalizedTimings(): Triple<Int, Int, Int> {
        val rawMinWait = safeGetInt(KEY_MIN_WAIT_HEURISTIC_SEC, DEFAULT_MIN_WAIT_SEC)
        val rawFallback = safeGetInt(KEY_FALLBACK_BACK_TIMEOUT_SEC, DEFAULT_FALLBACK_BACK_SEC)
        val rawFailsafe = safeGetInt(KEY_MAX_FAILSAFE_TIMEOUT_SEC, DEFAULT_MAX_FAILSAFE_SEC)
        return normalizeTimings(rawMinWait, rawFallback, rawFailsafe)
    }

    private fun normalizeTimings(
        rawMinWait: Int,
        rawFallback: Int,
        rawFailsafe: Int
    ): Triple<Int, Int, Int> {
        val minWait = rawMinWait.coerceIn(MIN_WAIT_MIN, MIN_WAIT_MAX)
        val fallback = rawFallback.coerceIn(
            maxOf(FALLBACK_MIN, minWait + MIN_WAIT_TO_FALLBACK_GAP),
            FALLBACK_MAX
        )
        val failsafe = rawFailsafe.coerceIn(
            maxOf(FAILSAFE_MIN, fallback + FALLBACK_TO_FAILSAFE_GAP),
            FAILSAFE_MAX
        )
        return Triple(minWait, fallback, failsafe)
    }

    private fun writeTimings(minWait: Int, fallback: Int, failsafe: Int) {
        prefs.edit()
            .putInt(KEY_MIN_WAIT_HEURISTIC_SEC, minWait)
            .putInt(KEY_FALLBACK_BACK_TIMEOUT_SEC, fallback)
            .putInt(KEY_MAX_FAILSAFE_TIMEOUT_SEC, failsafe)
            .apply()
    }

    private fun safeGetBoolean(key: String, defaultValue: Boolean): Boolean {
        return try {
            prefs.getBoolean(key, defaultValue)
        } catch (_: ClassCastException) {
            defaultValue
        }
    }

    private fun safeGetInt(key: String, defaultValue: Int): Int {
        return try {
            prefs.getInt(key, defaultValue)
        } catch (_: ClassCastException) {
            defaultValue
        }
    }

    private fun safeGetLong(key: String, defaultValue: Long): Long {
        return try {
            prefs.getLong(key, defaultValue)
        } catch (_: ClassCastException) {
            defaultValue
        }
    }

    private fun safeGetString(key: String, defaultValue: String): String {
        return try {
            prefs.getString(key, defaultValue) ?: defaultValue
        } catch (_: ClassCastException) {
            defaultValue
        }
    }

    private fun safeGetStringSet(key: String): Set<String> {
        val raw = try {
            prefs.getStringSet(key, null)
        } catch (_: ClassCastException) {
            null
        } ?: return emptySet()
        return raw.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun writeStringSet(key: String, value: Set<String>) {
        val copy = value.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toCollection(LinkedHashSet())
        prefs.edit().putStringSet(key, copy).apply()
    }

    companion object {
        const val PREFS_NAME = "adveil_prefs"

        private const val KEY_MASTER_ENABLED = "master_enabled"
        private const val KEY_APP_FILTER_MODE = "app_filter_mode"
        private const val KEY_EXCLUDED_PACKAGES = "excluded_packages"
        private const val KEY_ALLOWLISTED_PACKAGES = "allowlisted_packages"
        private const val KEY_DETECT_WATCH_AD_CLICKS = "detect_watch_ad_clicks"
        private const val KEY_CUSTOM_TRIGGER_KEYWORDS = "custom_trigger_keywords"
        private const val KEY_MIN_WAIT_HEURISTIC_SEC = "min_wait_heuristic_sec"
        private const val KEY_FALLBACK_BACK_TIMEOUT_SEC = "fallback_back_timeout_sec"
        private const val KEY_MAX_FAILSAFE_TIMEOUT_SEC = "max_failsafe_timeout_sec"
        private const val KEY_ENABLE_CORNER_FALLBACK = "enable_corner_fallback"
        private const val KEY_ENABLE_STORE_REDIRECT_GUARD = "enable_store_redirect_guard"
        private const val KEY_STATS_ADS_HIDDEN = "stats_ads_hidden"
        private const val KEY_STATS_TOTAL_SECONDS = "stats_total_seconds"
        private const val KEY_SIMULATOR_COINS = "simulator_coins"

        private const val DEFAULT_IS_ENABLED = true
        private const val DEFAULT_DETECT_WATCH_AD_CLICKS = true
        private const val DEFAULT_ENABLE_CORNER_FALLBACK = true
        private const val DEFAULT_ENABLE_STORE_REDIRECT_GUARD = true

        private const val DEFAULT_MIN_WAIT_SEC = 15
        private const val DEFAULT_FALLBACK_BACK_SEC = 38
        private const val DEFAULT_MAX_FAILSAFE_SEC = 90

        private const val MIN_WAIT_MIN = 3
        private const val MIN_WAIT_MAX = 60
        private const val FALLBACK_MIN = 10
        private const val FALLBACK_MAX = 120
        private const val FAILSAFE_MIN = 20
        private const val FAILSAFE_MAX = 300
        private const val MIN_WAIT_TO_FALLBACK_GAP = 5
        private const val FALLBACK_TO_FAILSAFE_GAP = 10

        private const val KEYWORD_MIN_LENGTH = 3
        private const val KEYWORD_MAX_LENGTH = 64
        private const val MAX_CUSTOM_KEYWORDS = 30

        fun from(context: Context): AppPreferences {
            val appContext = context.applicationContext ?: context
            return AppPreferences(appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
        }

        fun sanitizeKeywords(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            return raw.split(',', '\n', '\r')
                .asSequence()
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.length in KEYWORD_MIN_LENGTH..KEYWORD_MAX_LENGTH }
                .distinct()
                .take(MAX_CUSTOM_KEYWORDS)
                .toList()
        }
    }
}
