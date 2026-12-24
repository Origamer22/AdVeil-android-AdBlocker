package com.adveil.app.session

import com.adveil.app.data.AutomationConfig
import com.adveil.app.detection.AdAnalysisResult
import com.adveil.app.detection.CloseKind
import com.adveil.app.detection.UiNodeSnapshot
import java.util.Locale

enum class AdSessionState {
    IDLE,
    ARMED,
    AD_PLAYING,
    CLOSING_AD
}

sealed class AdSessionEvent {
    data class WatchAdClicked(
        val packageName: String,
        val isAppAllowed: Boolean,
        val nowMs: Long
    ) : AdSessionEvent()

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

/**
 * Pure-Kotlin deterministic Finite State Machine managing AdVeil's ad blackout, muting,
 * multi-stage dismissal, redirect recovery, escape hatch suppression, and failsafe lifecycle.
 *
 * Strictly enforces 1:1 pairing between `[MuteAudio, ShowOverlay]` (on inactive -> active)
 * and `[HideOverlay, RestoreAudio]` (on active -> inactive).
 */
class AdSessionStateMachine(
    private val configProvider: () -> AutomationConfig
) {
    var currentState: AdSessionState = AdSessionState.IDLE
        private set

    var currentHostPackage: String? = null
        private set

    var currentAdActivityClass: String? = null
        private set

    private var armedHostPackage: String? = null
    private var armedAtMs: Long = 0L

    private var currentAdPackage: String? = null
    private var adStartedAtMs: Long = 0L
    private var closingEnteredAtMs: Long = 0L

    private var lastCloseActionAtMs: Long? = null
    private var lastResumeDialogAtMs: Long? = null
    private var lastRedirectBackAtMs: Long? = null
    private var canvasBackSentAtMs: Long = 0L

    private var closeAttempts: Int = 0
    private var redirectBackAttempts: Int = 0
    private var canvasFallbackStage: Int = 0

    private var sawRewardGranted: Boolean = false
    private var lastRemainingSec: Int? = null
    private var currentStatusText: String = INITIAL_OVERLAY_STATUS

    private var escapedSessionKey: String? = null
    private var escapedAtMs: Long = 0L

    fun onEvent(event: AdSessionEvent): List<AdSessionCommand> {
        val config = configProvider()
        return when (event) {
            is AdSessionEvent.WatchAdClicked -> handleWatchAdClicked(event, config)
            is AdSessionEvent.WindowStateChanged -> handleWindowStateChanged(event, config)
            is AdSessionEvent.UiSnapshotAnalyzed -> handleUiSnapshotAnalyzed(event, config)
            is AdSessionEvent.Tick -> handleTick(event, config)
            is AdSessionEvent.UserClickedShowAd -> handleUserClickedShowAd(event)
            is AdSessionEvent.MasterToggleChanged -> handleMasterToggleChanged(event)
            is AdSessionEvent.AppFilterChanged -> handleAppFilterChanged(event)
            is AdSessionEvent.ServiceInterruptedOrDestroyed -> handleServiceInterruptedOrDestroyed()
        }
    }

    // region Event Handlers

    private fun handleWatchAdClicked(
        event: AdSessionEvent.WatchAdClicked,
        config: AutomationConfig
    ): List<AdSessionCommand> {
        val guardPassed = config.isEnabled &&
            config.detectWatchAdClicks &&
            event.isAppAllowed &&
            event.packageName.isNotBlank()

        when (currentState) {
            AdSessionState.IDLE -> {
                if (guardPassed) {
                    currentState = AdSessionState.ARMED
                    armedHostPackage = event.packageName
                    currentHostPackage = event.packageName
                    armedAtMs = event.nowMs
                    clearSuppression()
                }
            }
            AdSessionState.ARMED -> {
                if (guardPassed) {
                    armedHostPackage = event.packageName
                    currentHostPackage = event.packageName
                    armedAtMs = event.nowMs
                    clearSuppression()
                } else if (!config.isEnabled || (event.nowMs - armedAtMs) >= ARMED_TTL_MS) {
                    disarmToIdle()
                }
            }
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> {
                // Ignore WatchAd clicks while an ad session is already active
            }
        }
        return emptyList()
    }

    private fun handleWindowStateChanged(
        event: AdSessionEvent.WindowStateChanged,
        config: AutomationConfig
    ): List<AdSessionCommand> {
        return when (currentState) {
            AdSessionState.IDLE,
            AdSessionState.ARMED -> handleWindowStateWhileInactive(event, config)
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> handleWindowStateWhileActive(event, config)
        }
    }

    private fun handleWindowStateWhileInactive(
        event: AdSessionEvent.WindowStateChanged,
        config: AutomationConfig
    ): List<AdSessionCommand> {
        if (currentState == AdSessionState.ARMED && (event.nowMs - armedAtMs) >= ARMED_TTL_MS) {
            disarmToIdle()
        }

        // Precedence 1: Home launcher or store/browser redirect cancels ARMED and never starts ad
        if (event.isLauncher || event.isRedirectTarget) {
            if (currentState == AdSessionState.ARMED) {
                disarmToIdle()
            }
            return emptyList()
        }

        // Precedence 2: Transient non-launcher SystemUI / dialog / IME ignored
        if (event.isSystemExcluded) {
            return emptyList()
        }

        // Precedence 3: Known Ad Activity
        if (event.isKnownAd) {
            if (!config.isEnabled || !event.isAppAllowed) {
                if (currentState == AdSessionState.ARMED && !config.isEnabled) {
                    disarmToIdle()
                }
                return emptyList()
            }

            val key = sessionKey(event.packageName, event.className)
            if (isSuppressed(key, event.nowMs)) {
                if (currentState == AdSessionState.ARMED) {
                    disarmToIdle()
                }
                return emptyList()
            }

            val hostPkg = if (currentState == AdSessionState.ARMED) {
                armedHostPackage ?: event.packageName
            } else {
                event.packageName
            }
            return enterAdPlaying(
                hostPackage = hostPkg,
                adPackage = event.packageName,
                adActivityClass = event.className,
                nowMs = event.nowMs
            )
        }

        // Precedence 4: Normal non-ad app window clears any prior escape/failsafe suppression
        clearSuppression()
        if (currentState == AdSessionState.ARMED &&
            armedHostPackage != null &&
            event.packageName != armedHostPackage
        ) {
            disarmToIdle()
        }
        return emptyList()
    }

    private fun handleWindowStateWhileActive(
        event: AdSessionEvent.WindowStateChanged,
        config: AutomationConfig
    ): List<AdSessionCommand> {
        // Precedence 1: Home Launcher MUST be checked before isSystemExcluded
        if (event.isLauncher) {
            return exitActiveToIdle()
        }

        // Precedence 2: Transient SystemUI (non-launcher) does not tear down active session
        if (event.isSystemExcluded) {
            return emptyList()
        }

        // Precedence 3: Store / Browser Redirect Target
        if (event.isRedirectTarget) {
            if (!config.enableStoreRedirectGuard) {
                return exitActiveToIdle()
            }
            if (redirectBackAttempts >= MAX_REDIRECT_BACK_ATTEMPTS) {
                return exitActiveToIdle()
            }
            currentState = AdSessionState.AD_PLAYING
            return if (isCooldownReady(event.nowMs, lastRedirectBackAtMs, REDIRECT_BACK_COOLDOWN_MS)) {
                redirectBackAttempts += 1
                lastRedirectBackAtMs = event.nowMs
                listOf(AdSessionCommand.PerformBack("store_redirect"))
            } else {
                emptyList()
            }
        }

        // Precedence 4: Same or another Known Ad Activity
        if (event.isKnownAd) {
            if (!config.isEnabled) {
                return exitActiveToIdle()
            }
            val previousClass = currentAdActivityClass
            currentAdPackage = event.packageName
            currentAdActivityClass = event.className

            if (currentState == AdSessionState.CLOSING_AD) {
                currentState = AdSessionState.AD_PLAYING
                if (event.className != null && event.className != previousClass) {
                    sawRewardGranted = false
                    canvasFallbackStage = 0
                }
                currentStatusText = INITIAL_OVERLAY_STATUS
                return listOf(
                    AdSessionCommand.UpdateOverlay(
                        statusText = INITIAL_OVERLAY_STATUS,
                        elapsedSec = computeElapsedSec(event.nowMs)
                    )
                )
            }
            return emptyList()
        }

        // Precedence 5: Returned to Non-Ad Host App — session complete
        val durationSec = computeElapsedSec(event.nowMs)
        val hostPkg = currentHostPackage
        clearSuppression()
        val exitCommands = exitActiveToIdle()
        return if (durationSec >= MIN_RECORDED_AD_DURATION_SEC) {
            exitCommands + AdSessionCommand.RecordAdCompleted(
                durationSec = durationSec,
                hostPackage = hostPkg
            )
        } else {
            exitCommands
        }
    }

    private fun handleUiSnapshotAnalyzed(
        event: AdSessionEvent.UiSnapshotAnalyzed,
        config: AutomationConfig
    ): List<AdSessionCommand> {
        return when (currentState) {
            AdSessionState.IDLE -> emptyList()
            AdSessionState.ARMED -> handleUiSnapshotWhileArmed(event, config)
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> handleUiSnapshotWhileActive(event, config)
        }
    }

    private fun handleUiSnapshotWhileArmed(
        event: AdSessionEvent.UiSnapshotAnalyzed,
        config: AutomationConfig
    ): List<AdSessionCommand> {
        if (!config.isEnabled || (event.nowMs - armedAtMs) >= ARMED_TTL_MS) {
            disarmToIdle()
            return emptyList()
        }

        if (!event.analysis.hasFullscreenWebView) {
            return emptyList()
        }

        val hostPkg = armedHostPackage
        val key = sessionKey(hostPkg, null)
        if (isSuppressed(key, event.nowMs)) {
            disarmToIdle()
            return emptyList()
        }

        val commands = enterAdPlaying(
            hostPackage = hostPkg,
            adPackage = hostPkg,
            adActivityClass = null,
            nowMs = event.nowMs
        )
        sawRewardGranted = event.analysis.rewardGranted
        lastRemainingSec = event.analysis.remainingSeconds
        return commands
    }

    private fun handleUiSnapshotWhileActive(
        event: AdSessionEvent.UiSnapshotAnalyzed,
        config: AutomationConfig
    ): List<AdSessionCommand> {
        if (!config.isEnabled) {
            return exitActiveToIdle()
        }

        val elapsedSec = computeElapsedSec(event.nowMs)
        if (elapsedSec >= config.maxFailsafeTimeoutSec) {
            return failsafeExitToIdle(event.nowMs)
        }

        val analysis = event.analysis
        if (analysis.rewardGranted) {
            sawRewardGranted = true
        }
        lastRemainingSec = analysis.remainingSeconds

        // Priority 1: Premature-Close "Lose Reward?" Dialog Guard
        val resumeButton = analysis.resumeDialogButton
        if (resumeButton != null) {
            currentState = AdSessionState.AD_PLAYING
            return if (isCooldownReady(event.nowMs, lastResumeDialogAtMs, RESUME_DIALOG_COOLDOWN_MS)) {
                lastResumeDialogAtMs = event.nowMs
                lastCloseActionAtMs = event.nowMs
                currentStatusText = RESUMING_AD_STATUS
                listOf(
                    AdSessionCommand.ClickNode(resumeButton, "resume_reward_dialog"),
                    AdSessionCommand.UpdateOverlay(currentStatusText, elapsedSec)
                )
            } else {
                emptyList()
            }
        }

        // Priority 2: Active Countdown Wait (including new Stage-2 countdown after CLOSING_AD)
        if (analysis.hasActiveCountdown && !analysis.rewardGranted && currentState == AdSessionState.CLOSING_AD) {
            sawRewardGranted = false
            currentState = AdSessionState.AD_PLAYING
            currentStatusText = formatCountdownStatus(analysis.remainingSeconds)
            return listOf(AdSessionCommand.UpdateOverlay(currentStatusText, elapsedSec))
        }
        if (analysis.hasActiveCountdown && !sawRewardGranted) {
            currentStatusText = formatCountdownStatus(analysis.remainingSeconds)
            return listOf(AdSessionCommand.UpdateOverlay(currentStatusText, elapsedSec))
        }

        // Priority 3: Safe Close / Skip / Forward / Corner Candidate
        val candidate = analysis.bestCloseCandidate
        if (candidate != null) {
            if (candidate.kind == CloseKind.HEURISTIC_CORNER &&
                !sawRewardGranted &&
                elapsedSec < config.minWaitBeforeHeuristicCloseSec
            ) {
                return emptyList()
            }
            if (!isCooldownReady(event.nowMs, lastCloseActionAtMs, CLOSE_CLICK_COOLDOWN_MS)) {
                return emptyList()
            }

            lastCloseActionAtMs = event.nowMs
            closingEnteredAtMs = event.nowMs
            closeAttempts += 1
            currentState = AdSessionState.CLOSING_AD
            currentStatusText = CLOSING_AD_STATUS
            return listOf(
                AdSessionCommand.ClickNode(
                    node = candidate.node,
                    reason = "close_${candidate.kind.name.lowercase(Locale.ROOT)}"
                ),
                AdSessionCommand.UpdateOverlay(currentStatusText, elapsedSec)
            )
        }

        // Priority 4: Canvas / Playable Ad Fallback (no close candidate found)
        if (!analysis.hasActiveCountdown &&
            (sawRewardGranted || elapsedSec >= config.fallbackBackTimeoutSec)
        ) {
            if (canvasFallbackStage == 0) {
                if (isCooldownReady(event.nowMs, lastCloseActionAtMs, CANVAS_BACK_COOLDOWN_MS)) {
                    canvasFallbackStage = 1
                    lastCloseActionAtMs = event.nowMs
                    canvasBackSentAtMs = event.nowMs
                    closingEnteredAtMs = event.nowMs
                    currentState = AdSessionState.CLOSING_AD
                    currentStatusText = CLOSING_AD_STATUS
                    return listOf(AdSessionCommand.PerformBack("post_countdown_back_fallback"))
                }
            } else if (canvasFallbackStage == 1) {
                if (config.enableCornerFallback &&
                    (event.nowMs - canvasBackSentAtMs) >= CANVAS_CORNER_DELAY_MS &&
                    event.screenWidth > 0 &&
                    event.screenHeight > 0
                ) {
                    canvasFallbackStage = 2
                    lastCloseActionAtMs = event.nowMs
                    closingEnteredAtMs = event.nowMs
                    currentState = AdSessionState.CLOSING_AD
                    currentStatusText = CLOSING_AD_STATUS
                    return listOf(
                        AdSessionCommand.TapCornerFallback(
                            x = event.screenWidth * CORNER_FALLBACK_X_RATIO,
                            y = event.screenHeight * CORNER_FALLBACK_Y_RATIO,
                            reason = "canvas_corner_fallback"
                        )
                    )
                }
            }
        }

        return emptyList()
    }

    private fun handleTick(
        event: AdSessionEvent.Tick,
        config: AutomationConfig
    ): List<AdSessionCommand> {
        return when (currentState) {
            AdSessionState.IDLE -> {
                if (escapedSessionKey != null && (event.nowMs - escapedAtMs) >= ESCAPED_SUPPRESSION_TTL_MS) {
                    clearSuppression()
                }
                emptyList()
            }
            AdSessionState.ARMED -> {
                if (!config.isEnabled || (event.nowMs - armedAtMs) >= ARMED_TTL_MS) {
                    disarmToIdle()
                }
                emptyList()
            }
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> {
                if (!config.isEnabled) {
                    return exitActiveToIdle()
                }
                val elapsedSec = computeElapsedSec(event.nowMs)
                if (elapsedSec >= config.maxFailsafeTimeoutSec) {
                    return failsafeExitToIdle(event.nowMs)
                }
                if (currentState == AdSessionState.CLOSING_AD &&
                    (event.nowMs - closingEnteredAtMs) >= CLOSING_RECOVERY_TIMEOUT_MS
                ) {
                    currentState = AdSessionState.AD_PLAYING
                    currentStatusText = INITIAL_OVERLAY_STATUS
                    return listOf(AdSessionCommand.UpdateOverlay(INITIAL_OVERLAY_STATUS, elapsedSec))
                }
                listOf(AdSessionCommand.UpdateOverlay(currentStatusText, elapsedSec))
            }
        }
    }

    private fun handleUserClickedShowAd(
        event: AdSessionEvent.UserClickedShowAd
    ): List<AdSessionCommand> {
        return when (currentState) {
            AdSessionState.IDLE -> emptyList()
            AdSessionState.ARMED -> {
                disarmToIdle()
                emptyList()
            }
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> {
                recordSuppression(event.nowMs)
                exitActiveToIdle()
            }
        }
    }

    private fun handleMasterToggleChanged(
        event: AdSessionEvent.MasterToggleChanged
    ): List<AdSessionCommand> {
        if (event.enabled) return emptyList()
        return when (currentState) {
            AdSessionState.IDLE -> emptyList()
            AdSessionState.ARMED -> {
                disarmToIdle()
                emptyList()
            }
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> exitActiveToIdle()
        }
    }

    private fun handleAppFilterChanged(
        event: AdSessionEvent.AppFilterChanged
    ): List<AdSessionCommand> {
        if (event.isCurrentAppAllowed) return emptyList()
        return when (currentState) {
            AdSessionState.IDLE -> emptyList()
            AdSessionState.ARMED -> {
                disarmToIdle()
                emptyList()
            }
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> exitActiveToIdle()
        }
    }

    private fun handleServiceInterruptedOrDestroyed(): List<AdSessionCommand> {
        clearSuppression()
        return when (currentState) {
            AdSessionState.IDLE -> emptyList()
            AdSessionState.ARMED -> {
                disarmToIdle()
                emptyList()
            }
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> exitActiveToIdle()
        }
    }

    // endregion

    // region State Transition & Helper Primitives

    private fun enterAdPlaying(
        hostPackage: String?,
        adPackage: String?,
        adActivityClass: String?,
        nowMs: Long
    ): List<AdSessionCommand> {
        clearArmedFields()
        clearActiveSessionFields()
        currentState = AdSessionState.AD_PLAYING
        currentHostPackage = hostPackage
        currentAdPackage = adPackage
        currentAdActivityClass = adActivityClass
        adStartedAtMs = nowMs
        currentStatusText = INITIAL_OVERLAY_STATUS
        return listOf(
            AdSessionCommand.MuteAudio,
            AdSessionCommand.ShowOverlay(INITIAL_OVERLAY_STATUS, 0)
        )
    }

    private fun exitActiveToIdle(): List<AdSessionCommand> {
        currentState = AdSessionState.IDLE
        clearActiveSessionFields()
        return listOf(
            AdSessionCommand.HideOverlay,
            AdSessionCommand.RestoreAudio
        )
    }

    private fun failsafeExitToIdle(nowMs: Long): List<AdSessionCommand> {
        recordSuppression(nowMs)
        return exitActiveToIdle()
    }

    private fun disarmToIdle() {
        clearArmedFields()
        currentHostPackage = null
        currentState = AdSessionState.IDLE
    }

    private fun clearArmedFields() {
        armedHostPackage = null
        armedAtMs = 0L
    }

    private fun clearActiveSessionFields() {
        currentHostPackage = null
        currentAdPackage = null
        currentAdActivityClass = null
        adStartedAtMs = 0L
        closingEnteredAtMs = 0L
        lastCloseActionAtMs = null
        lastResumeDialogAtMs = null
        lastRedirectBackAtMs = null
        canvasBackSentAtMs = 0L
        closeAttempts = 0
        redirectBackAttempts = 0
        canvasFallbackStage = 0
        sawRewardGranted = false
        lastRemainingSec = null
        currentStatusText = INITIAL_OVERLAY_STATUS
    }

    private fun recordSuppression(nowMs: Long) {
        escapedSessionKey = sessionKey(currentAdPackage ?: currentHostPackage, currentAdActivityClass)
        escapedAtMs = nowMs
    }

    private fun clearSuppression() {
        escapedSessionKey = null
        escapedAtMs = 0L
    }

    private fun isSuppressed(key: String, nowMs: Long): Boolean {
        val suppressedKey = escapedSessionKey ?: return false
        if (suppressedKey != key) return false
        if ((nowMs - escapedAtMs) < ESCAPED_SUPPRESSION_TTL_MS) {
            return true
        }
        clearSuppression()
        return false
    }

    private fun sessionKey(packageName: String?, className: String?): String {
        return "${packageName.orEmpty()}/${className.orEmpty()}"
    }

    private fun computeElapsedSec(nowMs: Long): Int {
        return ((nowMs - adStartedAtMs).coerceAtLeast(0L) / 1000L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }

    private fun isCooldownReady(nowMs: Long, lastAtMs: Long?, cooldownMs: Long): Boolean {
        return lastAtMs == null || (nowMs - lastAtMs) >= cooldownMs
    }

    private fun formatCountdownStatus(remainingSeconds: Int?): String {
        return if (remainingSeconds != null) {
            "Ad countdown: ${remainingSeconds}s"
        } else {
            "Waiting for ad to finish..."
        }
    }

    // endregion

    companion object {
        const val ARMED_TTL_MS = 6_000L
        const val ESCAPED_SUPPRESSION_TTL_MS = 120_000L
        const val RESUME_DIALOG_COOLDOWN_MS = 1_200L
        const val REDIRECT_BACK_COOLDOWN_MS = 1_200L
        const val MAX_REDIRECT_BACK_ATTEMPTS = 5
        const val CLOSE_CLICK_COOLDOWN_MS = 1_500L
        const val CANVAS_BACK_COOLDOWN_MS = 2_500L
        const val CANVAS_CORNER_DELAY_MS = 4_000L
        const val CLOSING_RECOVERY_TIMEOUT_MS = 3_000L
        const val MIN_RECORDED_AD_DURATION_SEC = 2
        const val CORNER_FALLBACK_X_RATIO = 0.93f
        const val CORNER_FALLBACK_Y_RATIO = 0.06f
        const val INITIAL_OVERLAY_STATUS = "Playing ad in background."
        private const val RESUMING_AD_STATUS = "Resuming ad for reward..."
        private const val CLOSING_AD_STATUS = "Closing ad..."
    }
}
