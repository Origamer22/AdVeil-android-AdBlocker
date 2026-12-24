package com.adveil.app.data

data class AutomationConfig(
    val isEnabled: Boolean = true,
    val appFilterMode: AppFilterMode = AppFilterMode.ALL_EXCEPT_EXCLUDED,
    val excludedPackages: Set<String> = emptySet(),
    val allowlistedPackages: Set<String> = emptySet(),
    val detectWatchAdClicks: Boolean = true,
    val customTriggerKeywords: List<String> = emptyList(),
    val minWaitBeforeHeuristicCloseSec: Int = 15,
    val fallbackBackTimeoutSec: Int = 38,
    val maxFailsafeTimeoutSec: Int = 90,
    val enableCornerFallback: Boolean = true,
    val enableStoreRedirectGuard: Boolean = true
)
