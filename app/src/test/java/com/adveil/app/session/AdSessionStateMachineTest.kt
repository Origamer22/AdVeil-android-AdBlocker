package com.adveil.app.session

import com.adveil.app.data.AutomationConfig
import com.adveil.app.detection.AdAnalysisResult
import com.adveil.app.detection.CloseCandidate
import com.adveil.app.detection.CloseKind
import com.adveil.app.detection.NodeBounds
import com.adveil.app.detection.UiNodeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AdSessionStateMachineTest {

    private val screenW = 1080
    private val screenH = 2400
    private val hostPkg = "com.example.game"
    private val adClass = "com.google.android.gms.ads.AdActivity"
    private val secondAdClass = "com.applovin.adview.AppLovinFullscreenActivity"

    private fun closeNode(id: Int = 1, label: String = "X") = UiNodeSnapshot(
        nodeId = id,
        text = label,
        bounds = NodeBounds(960, 40, 1040, 120),
        isClickable = true
    )

    private fun knownAdEvent(
        nowMs: Long,
        pkg: String = hostPkg,
        cls: String? = adClass,
        isAppAllowed: Boolean = true
    ) = AdSessionEvent.WindowStateChanged(
        packageName = pkg,
        className = cls,
        isKnownAd = true,
        isRedirectTarget = false,
        isSystemExcluded = false,
        isLauncher = false,
        isAppAllowed = isAppAllowed,
        nowMs = nowMs
    )

    private fun hostWindowEvent(nowMs: Long, pkg: String = hostPkg) = AdSessionEvent.WindowStateChanged(
        packageName = pkg,
        className = "$pkg.MainActivity",
        isKnownAd = false,
        isRedirectTarget = false,
        isSystemExcluded = false,
        isLauncher = false,
        isAppAllowed = true,
        nowMs = nowMs
    )

    private fun systemUiEvent(nowMs: Long) = AdSessionEvent.WindowStateChanged(
        packageName = "com.android.systemui",
        className = "com.android.systemui.StatusBar",
        isKnownAd = false,
        isRedirectTarget = false,
        isSystemExcluded = true,
        isLauncher = false,
        isAppAllowed = false,
        nowMs = nowMs
    )

    private fun launcherEvent(nowMs: Long) = AdSessionEvent.WindowStateChanged(
        packageName = "com.google.android.apps.nexuslauncher",
        className = "com.android.launcher3.Launcher",
        isKnownAd = false,
        isRedirectTarget = false,
        isSystemExcluded = true,
        isLauncher = true,
        isAppAllowed = false,
        nowMs = nowMs
    )

    private fun redirectEvent(nowMs: Long) = AdSessionEvent.WindowStateChanged(
        packageName = "com.android.vending",
        className = "com.android.vending.AssetBrowserActivity",
        isKnownAd = false,
        isRedirectTarget = true,
        isSystemExcluded = false,
        isLauncher = false,
        isAppAllowed = true,
        nowMs = nowMs
    )

    @Test
    fun armedLifecycle_watchAdGuards6sTtlAndWebViewTrigger() {
        var config = AutomationConfig()
        val fsm = AdSessionStateMachine { config }

        // Guard failures keep IDLE
        config = AutomationConfig(isEnabled = false)
        assertTrue(fsm.onEvent(AdSessionEvent.WatchAdClicked(hostPkg, true, 1000L)).isEmpty())
        assertEquals(AdSessionState.IDLE, fsm.currentState)

        config = AutomationConfig(detectWatchAdClicks = false)
        assertTrue(fsm.onEvent(AdSessionEvent.WatchAdClicked(hostPkg, true, 1000L)).isEmpty())
        assertEquals(AdSessionState.IDLE, fsm.currentState)

        config = AutomationConfig()
        assertTrue(fsm.onEvent(AdSessionEvent.WatchAdClicked(hostPkg, false, 1000L)).isEmpty())
        assertEquals(AdSessionState.IDLE, fsm.currentState)

        assertTrue(fsm.onEvent(AdSessionEvent.WatchAdClicked("  ", true, 1000L)).isEmpty())
        assertEquals(AdSessionState.IDLE, fsm.currentState)

        // Valid WatchAdClicked -> ARMED
        assertTrue(fsm.onEvent(AdSessionEvent.WatchAdClicked(hostPkg, true, 1000L)).isEmpty())
        assertEquals(AdSessionState.ARMED, fsm.currentState)
        assertEquals(hostPkg, fsm.currentHostPackage)

        // Tick at +5999ms stays ARMED
        assertTrue(fsm.onEvent(AdSessionEvent.Tick(6_999L)).isEmpty())
        assertEquals(AdSessionState.ARMED, fsm.currentState)

        // Tick at +6000ms expires ARMED -> IDLE with NO HideOverlay/RestoreAudio
        assertTrue(fsm.onEvent(AdSessionEvent.Tick(7_000L)).isEmpty())
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertNull(fsm.currentHostPackage)

        // Fullscreen WebView triggers AD_PLAYING at +5999ms
        fsm.onEvent(AdSessionEvent.WatchAdClicked(hostPkg, true, 10_000L))
        val enterCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(hasFullscreenWebView = true),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 15_999L
            )
        )
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        assertEquals(
            listOf(
                AdSessionCommand.MuteAudio,
                AdSessionCommand.ShowOverlay("Playing ad in background.", 0)
            ),
            enterCmds
        )

        // Exit cleanly, then verify WebView at exact +6000ms expires ARMED -> IDLE
        fsm.onEvent(hostWindowEvent(20_000L))
        fsm.onEvent(AdSessionEvent.WatchAdClicked(hostPkg, true, 30_000L))
        val expiredWebViewCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(hasFullscreenWebView = true),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 36_000L
            )
        )
        assertTrue(expiredWebViewCmds.isEmpty())
        assertEquals(AdSessionState.IDLE, fsm.currentState)
    }

    @Test
    fun directAdEntryAndHostReturn_durationThresholdAndRecording() {
        val fsm = AdSessionStateMachine { AutomationConfig() }

        // Entry from IDLE
        val startCmds = fsm.onEvent(knownAdEvent(1_000L))
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        assertEquals(hostPkg, fsm.currentHostPackage)
        assertEquals(adClass, fsm.currentAdActivityClass)
        assertEquals(
            listOf(
                AdSessionCommand.MuteAudio,
                AdSessionCommand.ShowOverlay("Playing ad in background.", 0)
            ),
            startCmds
        )

        // Return after 1.999s (durationSec = 1 < 2) -> NO RecordAdCompleted
        val shortExit = fsm.onEvent(hostWindowEvent(2_999L))
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.HideOverlay, AdSessionCommand.RestoreAudio), shortExit)

        // Re-enter and return after 2.000s (durationSec = 2 >= 2) -> emits RecordAdCompleted
        fsm.onEvent(knownAdEvent(5_000L))
        val normalExit = fsm.onEvent(hostWindowEvent(7_000L))
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertEquals(
            listOf(
                AdSessionCommand.HideOverlay,
                AdSessionCommand.RestoreAudio,
                AdSessionCommand.RecordAdCompleted(2, hostPkg)
            ),
            normalExit
        )
    }

    @Test
    fun activeWindowEvents_systemUiIgnoredLauncherExitsAndDuplicateAdDoesNotReEmitMute() {
        val fsm = AdSessionStateMachine { AutomationConfig() }
        fsm.onEvent(knownAdEvent(1_000L))

        // Transient SystemUI ignored
        assertTrue(fsm.onEvent(systemUiEvent(2_000L)).isEmpty())
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)

        // Duplicate ad activity stays active without re-emitting MuteAudio/ShowOverlay
        assertTrue(fsm.onEvent(knownAdEvent(3_000L, cls = secondAdClass)).isEmpty())
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        assertEquals(secondAdClass, fsm.currentAdActivityClass)

        // Home launcher (even though isSystemExcluded=true!) exits immediately with no RecordAdCompleted
        val launcherCmds = fsm.onEvent(launcherEvent(10_000L))
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.HideOverlay, AdSessionCommand.RestoreAudio), launcherCmds)
    }

    @Test
    fun storeRedirectGuard_throttlingImmediateAfterCloseMax5AttemptsAndDisabledMode() {
        var config = AutomationConfig(enableStoreRedirectGuard = true)
        val fsm = AdSessionStateMachine { config }
        fsm.onEvent(knownAdEvent(1_000L))

        // Click a close button at t=2000ms -> enters CLOSING_AD
        val node = closeNode()
        fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(bestCloseCandidate = CloseCandidate(node, 100, CloseKind.CLOSE, "sdk_id:ad_close")),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 2_000L
            )
        )
        assertEquals(AdSessionState.CLOSING_AD, fsm.currentState)

        // Immediate Play Store redirect 200ms later MUST fire PerformBack immediately (separate cooldown!)
        val back1 = fsm.onEvent(redirectEvent(2_200L))
        assertEquals(listOf(AdSessionCommand.PerformBack("store_redirect")), back1)
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)

        // Throttled at +1199ms
        assertTrue(fsm.onEvent(redirectEvent(3_399L)).isEmpty())

        // Attempts 2..5 succeed at +1200ms spacing
        var t = 3_400L
        for (attempt in 2..5) {
            val cmds = fsm.onEvent(redirectEvent(t))
            assertEquals("Attempt $attempt should emit PerformBack", listOf(AdSessionCommand.PerformBack("store_redirect")), cmds)
            t += 1_200L
        }

        // 6th redirect aborts safely to IDLE
        val abortCmds = fsm.onEvent(redirectEvent(t))
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.HideOverlay, AdSessionCommand.RestoreAudio), abortCmds)

        // When enableStoreRedirectGuard = false, redirect exits immediately without PerformBack
        config = AutomationConfig(enableStoreRedirectGuard = false)
        fsm.onEvent(knownAdEvent(20_000L))
        val disabledCmds = fsm.onEvent(redirectEvent(21_000L))
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.HideOverlay, AdSessionCommand.RestoreAudio), disabledCmds)
    }

    @Test
    fun priorityLadder_resumeDialogCountdownMultiStageForwardEndCardAndCloseCooldown() {
        val fsm = AdSessionStateMachine { AutomationConfig() }
        fsm.onEvent(knownAdEvent(1_000L))

        val forwardBtn = closeNode(1, ">>")
        val finalCloseBtn = closeNode(2, "X")
        val resumeBtn = closeNode(3, "Resume")

        // Stage 1: active countdown -> waits and updates overlay
        val countdownCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(
                    hasActiveCountdown = true,
                    remainingSeconds = 5,
                    bestCloseCandidate = CloseCandidate(forwardBtn, 100, CloseKind.FORWARD, "sdk_id:sim_ad_forward_btn")
                ),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 2_000L
            )
        )
        assertEquals(listOf(AdSessionCommand.UpdateOverlay("Ad countdown: 5s", 1)), countdownCmds)
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)

        // Stage 1 done: forward button clicks immediately (first action at any timestamp!)
        val forwardCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(
                    bestCloseCandidate = CloseCandidate(forwardBtn, 100, CloseKind.FORWARD, "sdk_id:sim_ad_forward_btn")
                ),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 6_000L
            )
        )
        assertEquals(AdSessionState.CLOSING_AD, fsm.currentState)
        assertEquals(
            listOf(
                AdSessionCommand.ClickNode(forwardBtn, "close_forward"),
                AdSessionCommand.UpdateOverlay("Closing ad...", 5)
            ),
            forwardCmds
        )

        // Premature-close dialog appears 200ms after click -> Resume MUST click immediately (separate cooldown)
        val resumeCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(
                    resumeDialogButton = resumeBtn,
                    bestCloseCandidate = null
                ),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 6_200L
            )
        )
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        assertEquals(
            listOf(
                AdSessionCommand.ClickNode(resumeBtn, "resume_reward_dialog"),
                AdSessionCommand.UpdateOverlay("Resuming ad for reward...", 5)
            ),
            resumeCmds
        )

        // Resume dialog throttled at +1199ms
        assertTrue(
            fsm.onEvent(
                AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = AdAnalysisResult(resumeDialogButton = resumeBtn),
                    screenWidth = screenW,
                    screenHeight = screenH,
                    nowMs = 7_399L
                )
            ).isEmpty()
        )

        // Click forward again after cooldown, then Stage 2 new countdown in CLOSING_AD resets to AD_PLAYING
        fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(
                    rewardGranted = true,
                    bestCloseCandidate = CloseCandidate(forwardBtn, 100, CloseKind.FORWARD, "sdk_id:sim_ad_forward_btn")
                ),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 8_000L
            )
        )
        assertEquals(AdSessionState.CLOSING_AD, fsm.currentState)

        // Stage 2 end-card countdown (hasActiveCountdown = true, rewardGranted = false) resets to AD_PLAYING
        val stage2Countdown = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(hasActiveCountdown = true, remainingSeconds = 2),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 8_500L
            )
        )
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.UpdateOverlay("Ad countdown: 2s", 7)), stage2Countdown)

        // Close cooldown enforced: +1499ms after 8000ms (9499ms) blocked, +1500ms (9500ms) allowed
        assertTrue(
            fsm.onEvent(
                AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = AdAnalysisResult(
                        bestCloseCandidate = CloseCandidate(finalCloseBtn, 100, CloseKind.CLOSE, "sdk_id:ad_close")
                    ),
                    screenWidth = screenW,
                    screenHeight = screenH,
                    nowMs = 9_499L
                )
            ).isEmpty()
        )
        val closeCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(
                    bestCloseCandidate = CloseCandidate(finalCloseBtn, 100, CloseKind.CLOSE, "sdk_id:ad_close")
                ),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 9_500L
            )
        )
        assertEquals(AdSessionState.CLOSING_AD, fsm.currentState)
        assertEquals(
            listOf(
                AdSessionCommand.ClickNode(finalCloseBtn, "close_close"),
                AdSessionCommand.UpdateOverlay("Closing ad...", 8)
            ),
            closeCmds
        )
    }

    @Test
    fun heuristicCornerGateAndCanvasFallbackStages() {
        var config = AutomationConfig(
            minWaitBeforeHeuristicCloseSec = 15,
            fallbackBackTimeoutSec = 38,
            enableCornerFallback = true
        )
        val fsm = AdSessionStateMachine { config }
        fsm.onEvent(knownAdEvent(0L))

        val corner = CloseCandidate(closeNode(10, ""), 65, CloseKind.HEURISTIC_CORNER, "heuristic_top_right")

        // Blocked at 14s
        assertTrue(
            fsm.onEvent(
                AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = AdAnalysisResult(bestCloseCandidate = corner),
                    screenWidth = screenW,
                    screenHeight = screenH,
                    nowMs = 14_999L
                )
            ).isEmpty()
        )

        // Allowed at 15s
        val cornerCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(bestCloseCandidate = corner),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 15_000L
            )
        )
        assertEquals(
            listOf(
                AdSessionCommand.ClickNode(corner.node, "close_heuristic_corner"),
                AdSessionCommand.UpdateOverlay("Closing ad...", 15)
            ),
            cornerCmds
        )

        // Canvas fallback: no close candidate at 37s -> nothing
        assertTrue(
            fsm.onEvent(
                AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = AdAnalysisResult(),
                    screenWidth = screenW,
                    screenHeight = screenH,
                    nowMs = 37_999L
                )
            ).isEmpty()
        )

        // At 38s: Stage 0 -> 1 emits PerformBack
        val backCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 38_000L
            )
        )
        assertEquals(listOf(AdSessionCommand.PerformBack("post_countdown_back_fallback")), backCmds)

        // At +3999ms: still waiting for Stage 1 -> 2
        assertTrue(
            fsm.onEvent(
                AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = AdAnalysisResult(),
                    screenWidth = screenW,
                    screenHeight = screenH,
                    nowMs = 41_999L
                )
            ).isEmpty()
        )

        // At +4000ms with zero screen dimensions: guarded!
        assertTrue(
            fsm.onEvent(
                AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = AdAnalysisResult(),
                    screenWidth = 0,
                    screenHeight = screenH,
                    nowMs = 42_000L
                )
            ).isEmpty()
        )

        // At +4000ms with valid dimensions: Stage 1 -> 2 emits TapCornerFallback
        val tapCmds = fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 42_000L
            )
        )
        assertEquals(
            listOf(AdSessionCommand.TapCornerFallback(screenW * 0.93f, screenH * 0.06f, "canvas_corner_fallback")),
            tapCmds
        )

        // Stage 2: no further fallback spam
        assertTrue(
            fsm.onEvent(
                AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = AdAnalysisResult(),
                    screenWidth = screenW,
                    screenHeight = screenH,
                    nowMs = 50_000L
                )
            ).isEmpty()
        )

        // Verify enableCornerFallback = false suppresses Stage 1 -> 2
        fsm.onEvent(hostWindowEvent(55_000L))
        config = AutomationConfig(fallbackBackTimeoutSec = 10, enableCornerFallback = false)
        fsm.onEvent(knownAdEvent(60_000L))
        assertEquals(
            listOf(AdSessionCommand.PerformBack("post_countdown_back_fallback")),
            fsm.onEvent(AdSessionEvent.UiSnapshotAnalyzed(AdAnalysisResult(), screenW, screenH, 70_000L))
        )
        assertTrue(
            fsm.onEvent(AdSessionEvent.UiSnapshotAnalyzed(AdAnalysisResult(), screenW, screenH, 76_000L)).isEmpty()
        )
    }

    @Test
    fun closingRecoveryTickFailsafeAndShowAdSuppressionLifecycle() {
        val fsm = AdSessionStateMachine { AutomationConfig(maxFailsafeTimeoutSec = 90) }
        fsm.onEvent(knownAdEvent(1_000L))

        // Enter CLOSING_AD at 5000ms
        fsm.onEvent(
            AdSessionEvent.UiSnapshotAnalyzed(
                analysis = AdAnalysisResult(bestCloseCandidate = CloseCandidate(closeNode(), 100, CloseKind.CLOSE, "sdk_id:ad_close")),
                screenWidth = screenW,
                screenHeight = screenH,
                nowMs = 5_000L
            )
        )
        assertEquals(AdSessionState.CLOSING_AD, fsm.currentState)

        // At +2999ms stays CLOSING_AD
        val tickBefore = fsm.onEvent(AdSessionEvent.Tick(7_999L))
        assertEquals(AdSessionState.CLOSING_AD, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.UpdateOverlay("Closing ad...", 6)), tickBefore)

        // At +3000ms recovers to AD_PLAYING
        val tickRecover = fsm.onEvent(AdSessionEvent.Tick(8_000L))
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.UpdateOverlay("Playing ad in background.", 7)), tickRecover)

        // Failsafe stays active at 89s (90_999ms), exits at 90s (91_000ms)
        fsm.onEvent(AdSessionEvent.Tick(90_999L))
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        val failsafeCmds = fsm.onEvent(AdSessionEvent.Tick(91_000L))
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.HideOverlay, AdSessionCommand.RestoreAudio), failsafeCmds)

        // Same ad suppressed at +119_999ms after failsafe
        assertTrue(fsm.onEvent(knownAdEvent(91_000L + 119_999L)).isEmpty())
        assertEquals(AdSessionState.IDLE, fsm.currentState)

        // Suppression expires at +120_000ms -> ad engages again
        val reEnter = fsm.onEvent(knownAdEvent(91_000L + 120_000L))
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        assertEquals(2, reEnter.size)

        // User clicks "Show Ad" escape hatch -> exits & suppresses same ad
        val escapeTime = 220_000L
        val escapeCmds = fsm.onEvent(AdSessionEvent.UserClickedShowAd(escapeTime))
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertEquals(listOf(AdSessionCommand.HideOverlay, AdSessionCommand.RestoreAudio), escapeCmds)
        assertTrue(fsm.onEvent(knownAdEvent(escapeTime + 5_000L)).isEmpty())
        assertEquals(AdSessionState.IDLE, fsm.currentState)

        // Returning to host app clears suppression early so next ad 10s later engages immediately
        assertTrue(fsm.onEvent(hostWindowEvent(escapeTime + 8_000L)).isEmpty())
        val nextAdCmds = fsm.onEvent(knownAdEvent(escapeTime + 10_000L))
        assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
        assertEquals(
            listOf(
                AdSessionCommand.MuteAudio,
                AdSessionCommand.ShowOverlay("Playing ad in background.", 0)
            ),
            nextAdCmds
        )
    }

    @Test
    fun controlAndTeardownEvents_maintainStrictOneToOnePairingInEveryState() {
        val fsm = AdSessionStateMachine { AutomationConfig() }

        // In IDLE: all teardown/control events emit []
        assertTrue(fsm.onEvent(AdSessionEvent.MasterToggleChanged(false, 100L)).isEmpty())
        assertTrue(fsm.onEvent(AdSessionEvent.AppFilterChanged(false, 200L)).isEmpty())
        assertTrue(fsm.onEvent(AdSessionEvent.ServiceInterruptedOrDestroyed(300L)).isEmpty())
        assertTrue(fsm.onEvent(AdSessionEvent.UserClickedShowAd(400L)).isEmpty())

        // In ARMED: all teardown/control events disarm to IDLE and emit [] (never HideOverlay/RestoreAudio!)
        for (ev in listOf(
            AdSessionEvent.MasterToggleChanged(false, 1_100L),
            AdSessionEvent.AppFilterChanged(false, 2_100L),
            AdSessionEvent.ServiceInterruptedOrDestroyed(3_100L),
            AdSessionEvent.UserClickedShowAd(4_100L)
        )) {
            fsm.onEvent(AdSessionEvent.WatchAdClicked(hostPkg, true, 1_000L))
            assertEquals(AdSessionState.ARMED, fsm.currentState)
            val cmds = fsm.onEvent(ev)
            assertTrue("ARMED -> IDLE must emit empty commands for $ev", cmds.isEmpty())
            assertEquals(AdSessionState.IDLE, fsm.currentState)
        }

        // In AD_PLAYING: MasterToggleChanged(false), AppFilterChanged(false), ServiceInterruptedOrDestroyed emit [HideOverlay, RestoreAudio]
        for (ev in listOf(
            AdSessionEvent.MasterToggleChanged(false, 10_500L),
            AdSessionEvent.AppFilterChanged(false, 20_500L),
            AdSessionEvent.ServiceInterruptedOrDestroyed(30_500L)
        )) {
            fsm.onEvent(knownAdEvent(10_000L))
            assertEquals(AdSessionState.AD_PLAYING, fsm.currentState)
            val cmds = fsm.onEvent(ev)
            assertEquals(listOf(AdSessionCommand.HideOverlay, AdSessionCommand.RestoreAudio), cmds)
            assertEquals(AdSessionState.IDLE, fsm.currentState)
        }
    }

    @Test
    fun adversarialRandomizedSequences_strictOneToOneMuteOverlayInvariantAndClockSkewSafety() {
        val rng = Random(20261224)
        var config = AutomationConfig()
        val fsm = AdSessionStateMachine { config }

        var muteCount = 0
        var showCount = 0
        var hideCount = 0
        var restoreCount = 0
        var nowMs = 1_000L

        val nodeA = closeNode(1, "X")
        val nodeResume = closeNode(2, "Resume")

        for (step in 0 until 2_000) {
            // Occasionally inject backwards clock skew or large forward jump
            nowMs = when (rng.nextInt(20)) {
                0 -> (nowMs - rng.nextLong(1, 5_000)).coerceAtLeast(0L)
                1 -> nowMs + rng.nextLong(10_000, 150_000)
                else -> nowMs + rng.nextLong(0, 2_500)
            }
            if (rng.nextInt(15) == 0) {
                config = config.copy(
                    isEnabled = rng.nextBoolean(),
                    enableCornerFallback = rng.nextBoolean(),
                    enableStoreRedirectGuard = rng.nextBoolean()
                )
            }

            val event: AdSessionEvent = when (rng.nextInt(12)) {
                0 -> AdSessionEvent.WatchAdClicked(hostPkg, rng.nextBoolean(), nowMs)
                1 -> knownAdEvent(nowMs, cls = if (rng.nextBoolean()) adClass else secondAdClass, isAppAllowed = rng.nextBoolean())
                2 -> hostWindowEvent(nowMs)
                3 -> systemUiEvent(nowMs)
                4 -> launcherEvent(nowMs)
                5 -> redirectEvent(nowMs)
                6 -> AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = AdAnalysisResult(
                        hasActiveCountdown = rng.nextBoolean(),
                        remainingSeconds = if (rng.nextBoolean()) rng.nextInt(1, 30) else null,
                        rewardGranted = rng.nextBoolean(),
                        resumeDialogButton = if (rng.nextInt(5) == 0) nodeResume else null,
                        bestCloseCandidate = if (rng.nextBoolean()) {
                            val kind = CloseKind.entries[rng.nextInt(CloseKind.entries.size)]
                            CloseCandidate(nodeA, 85, kind, "test")
                        } else {
                            null
                        },
                        hasFullscreenWebView = rng.nextBoolean()
                    ),
                    screenWidth = if (rng.nextInt(10) == 0) 0 else screenW,
                    screenHeight = screenH,
                    nowMs = nowMs
                )
                7 -> AdSessionEvent.Tick(nowMs)
                8 -> AdSessionEvent.UserClickedShowAd(nowMs)
                9 -> AdSessionEvent.MasterToggleChanged(rng.nextBoolean(), nowMs)
                10 -> AdSessionEvent.AppFilterChanged(rng.nextBoolean(), nowMs)
                else -> AdSessionEvent.ServiceInterruptedOrDestroyed(nowMs)
            }

            val cmds = fsm.onEvent(event)
            for (cmd in cmds) {
                when (cmd) {
                    is AdSessionCommand.MuteAudio -> muteCount++
                    is AdSessionCommand.ShowOverlay -> {
                        assertTrue("elapsedSec must be >= 0", cmd.elapsedSec >= 0)
                        showCount++
                    }
                    is AdSessionCommand.UpdateOverlay -> {
                        assertTrue("elapsedSec must be >= 0", cmd.elapsedSec >= 0)
                    }
                    is AdSessionCommand.HideOverlay -> hideCount++
                    is AdSessionCommand.RestoreAudio -> restoreCount++
                    is AdSessionCommand.RecordAdCompleted -> {
                        assertTrue("durationSec must be >= 2", cmd.durationSec >= 2)
                    }
                    else -> Unit
                }
            }

            val active = if (fsm.currentState == AdSessionState.AD_PLAYING || fsm.currentState == AdSessionState.CLOSING_AD) 1 else 0
            assertEquals("Step $step: #MuteAudio must equal #ShowOverlay", muteCount, showCount)
            assertEquals("Step $step: #RestoreAudio must equal #HideOverlay", restoreCount, hideCount)
            assertEquals("Step $step: #ShowOverlay - #HideOverlay must equal active indicator", active, showCount - hideCount)
        }

        // Final teardown restores exact equilibrium
        val finalCmds = fsm.onEvent(AdSessionEvent.ServiceInterruptedOrDestroyed(nowMs + 1_000L))
        for (cmd in finalCmds) {
            if (cmd is AdSessionCommand.HideOverlay) hideCount++
            if (cmd is AdSessionCommand.RestoreAudio) restoreCount++
        }
        assertEquals(AdSessionState.IDLE, fsm.currentState)
        assertEquals(muteCount, hideCount)
        assertEquals(showCount, restoreCount)
    }
}
