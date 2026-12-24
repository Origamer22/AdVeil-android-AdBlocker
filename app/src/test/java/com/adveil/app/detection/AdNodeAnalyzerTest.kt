package com.adveil.app.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AdNodeAnalyzerTest {

    private val analyzer = AdNodeAnalyzer()
    private val screenW = 1080
    private val screenH = 2400

    private fun topRightBounds() = NodeBounds(960, 40, 1040, 120)
    private fun topLeftBounds() = NodeBounds(40, 40, 120, 120)

    @Test
    fun safeGuards_emptyListAndNonPositiveScreenDimensions_returnEmptyResult() {
        val sampleNode = UiNodeSnapshot(
            nodeId = 1,
            text = "Close",
            bounds = topRightBounds(),
            isClickable = true
        )
        assertEquals(AdAnalysisResult(), analyzer.analyze(emptyList(), screenW, screenH))
        assertEquals(AdAnalysisResult(), analyzer.analyze(listOf(sampleNode), 0, screenH))
        assertEquals(AdAnalysisResult(), analyzer.analyze(listOf(sampleNode), -100, screenH))
        assertEquals(AdAnalysisResult(), analyzer.analyze(listOf(sampleNode), screenW, 0))
        assertEquals(AdAnalysisResult(), analyzer.analyze(listOf(sampleNode), screenW, -50))
    }

    @Test
    fun nodeBounds_computedPropertiesHandleValidZeroAndInvertedBounds() {
        val valid = NodeBounds(100, 200, 300, 500)
        assertEquals(200, valid.width)
        assertEquals(300, valid.height)
        assertEquals(200f, valid.centerX, 0.001f)
        assertEquals(350f, valid.centerY, 0.001f)
        assertTrue(valid.isValid)

        val zeroW = NodeBounds(100, 200, 100, 500)
        assertEquals(0, zeroW.width)
        assertFalse(zeroW.isValid)

        val zeroH = NodeBounds(100, 200, 300, 200)
        assertEquals(0, zeroH.height)
        assertFalse(zeroH.isValid)

        val inverted = NodeBounds(300, 500, 100, 200)
        assertEquals(0, inverted.width)
        assertEquals(0, inverted.height)
        assertFalse(inverted.isValid)
    }

    @Test
    fun hasFullscreenWebView_exact70PercentBoundaryAndVisibilityChecks() {
        // Exact 70% W (756) x 70% H (1680) -> true
        val exact70 = UiNodeSnapshot(
            className = "android.webkit.WebView",
            bounds = NodeBounds(0, 0, 756, 1680),
            isVisibleToUser = true
        )
        assertTrue(analyzer.analyze(listOf(exact70), screenW, screenH).hasFullscreenWebView)

        // Custom WebView subclass 100% -> true
        val customWebView = UiNodeSnapshot(
            className = "com.applovin.impl.adview.AppLovinWebView",
            bounds = NodeBounds(0, 0, screenW, screenH),
            isVisibleToUser = true
        )
        assertTrue(analyzer.analyze(listOf(customWebView), screenW, screenH).hasFullscreenWebView)

        // 69% W (755) -> false
        val narrow = exact70.copy(bounds = NodeBounds(0, 0, 755, 1680))
        assertFalse(analyzer.analyze(listOf(narrow), screenW, screenH).hasFullscreenWebView)

        // 69% H (1679) -> false
        val short = exact70.copy(bounds = NodeBounds(0, 0, 756, 1679))
        assertFalse(analyzer.analyze(listOf(short), screenW, screenH).hasFullscreenWebView)

        // Invisible -> false
        val invisible = exact70.copy(isVisibleToUser = false)
        assertFalse(analyzer.analyze(listOf(invisible), screenW, screenH).hasFullscreenWebView)

        // Non-WebView 100% -> false
        val frameLayout = UiNodeSnapshot(
            className = "android.widget.FrameLayout",
            bounds = NodeBounds(0, 0, screenW, screenH),
            isVisibleToUser = true
        )
        assertFalse(analyzer.analyze(listOf(frameLayout), screenW, screenH).hasFullscreenWebView)

        // Off-screen WebView clamped visible area < 70% -> false
        val offscreen = UiNodeSnapshot(
            className = "android.webkit.WebView",
            bounds = NodeBounds(900, 0, 1980, 2400),
            isVisibleToUser = true
        )
        assertFalse(analyzer.analyze(listOf(offscreen), screenW, screenH).hasFullscreenWebView)
    }

    @Test
    fun countdownParsing_allFourTiersPositiveCasesAndTimerViewIdAllowed() {
        val cases = listOf(
            UiNodeSnapshot(text = "Reward in 12s") to 12,
            UiNodeSnapshot(text = "Reward in 5s") to 5,
            UiNodeSnapshot(text = "Reward granted in 5s") to 5,
            UiNodeSnapshot(text = "Closing in 2s") to 2,
            UiNodeSnapshot(text = "Skip in 5") to 5,
            UiNodeSnapshot(text = "Skip in 5s") to 5,
            UiNodeSnapshot(text = "Ad ends in 8s") to 8,
            UiNodeSnapshot(text = "Remaining: 10s") to 10,
            UiNodeSnapshot(text = "10 seconds left") to 10,
            UiNodeSnapshot(text = "5s remaining") to 5,
            UiNodeSnapshot(text = "Reward in 0:15") to 15,
            UiNodeSnapshot(text = "0:15 left") to 15,
            UiNodeSnapshot(text = "0:01") to 1,
            UiNodeSnapshot(text = "0:15") to 15,
            UiNodeSnapshot(text = "00:15") to 15,
            UiNodeSnapshot(text = "1:30") to 90,
            UiNodeSnapshot(text = "1s") to 1,
            UiNodeSnapshot(text = "15s") to 15,
            UiNodeSnapshot(text = "15 sec") to 15,
            UiNodeSnapshot(text = "90s") to 90,
            // Tier 4 compact top-18% bare integer (including ad_timer ID!)
            UiNodeSnapshot(
                text = "15",
                viewIdResourceName = "com.ad.sdk:id/ad_timer",
                bounds = NodeBounds(920, 60, 1020, 140)
            ) to 15,
            UiNodeSnapshot(
                text = "1",
                bounds = NodeBounds(40, 40, 120, 120)
            ) to 1,
            UiNodeSnapshot(
                text = "60",
                bounds = NodeBounds(40, 40, 120, 120)
            ) to 60
        )

        for ((node, expectedSec) in cases) {
            val result = analyzer.analyze(listOf(node), screenW, screenH)
            assertTrue("Expected countdown for '${node.text}'", result.hasActiveCountdown)
            assertEquals("Wrong seconds for '${node.text}'", expectedSec, result.remainingSeconds)
            assertFalse("Must NOT mark rewardGranted for '${node.text}'", result.rewardGranted)
        }
    }

    @Test
    fun countdownParsing_rejectsZeroOverMaxPercentagesClocksHudAndOutOfBoundsBareNumbers() {
        val rejectedNodes = listOf(
            UiNodeSnapshot(text = "0s"),
            UiNodeSnapshot(text = "0:00"),
            UiNodeSnapshot(text = "00:00"),
            UiNodeSnapshot(text = "Reward in 0s"),
            UiNodeSnapshot(text = "Reward in 91s"),
            UiNodeSnapshot(text = "91s"),
            UiNodeSnapshot(text = "1:31"),
            UiNodeSnapshot(text = "999s"),
            UiNodeSnapshot(text = "85%"),
            UiNodeSnapshot(text = "Remaining: 85%"),
            UiNodeSnapshot(text = "Remaining: 12:45"),
            UiNodeSnapshot(text = "Reward in 12:05"),
            UiNodeSnapshot(text = "14:35"),
            UiNodeSnapshot(text = "12:05"),
            UiNodeSnapshot(text = "2:00"),
            UiNodeSnapshot(text = "01:02:03"),
            UiNodeSnapshot(text = "Score: 25"),
            UiNodeSnapshot(text = "Coins: 15"),
            UiNodeSnapshot(text = "Level 10"),
            UiNodeSnapshot(text = "2026-12-24"),
            UiNodeSnapshot(text = "$15"),
            // Bare integer invalid cases
            UiNodeSnapshot(text = "0", bounds = NodeBounds(40, 40, 120, 120)),
            UiNodeSnapshot(text = "61", bounds = NodeBounds(40, 40, 120, 120)),
            UiNodeSnapshot(text = "100", bounds = NodeBounds(40, 40, 120, 120)),
            // Bare integer with default invalid (0,0,0,0) bounds
            UiNodeSnapshot(text = "15"),
            // Bare integer below top 18% (18% of 2400 = 432)
            UiNodeSnapshot(text = "15", bounds = NodeBounds(40, 450, 120, 530)),
            // Bare integer too wide (> 25% of 1080 = 270)
            UiNodeSnapshot(text = "15", bounds = NodeBounds(40, 40, 320, 120)),
            // Bare integer too tall (> 12% of 2400 = 288)
            UiNodeSnapshot(text = "15", bounds = NodeBounds(40, 40, 120, 340)),
            // Bare integer with HUD ID or HUD contentDescription
            UiNodeSnapshot(
                text = "15",
                viewIdResourceName = "com.game:id/tv_coin_count",
                bounds = NodeBounds(40, 40, 120, 120)
            ),
            UiNodeSnapshot(
                text = "15",
                contentDescription = "15% battery",
                bounds = NodeBounds(40, 40, 120, 120)
            ),
            // Invisible countdown node
            UiNodeSnapshot(text = "Reward in 10s", isVisibleToUser = false)
        )

        for (node in rejectedNodes) {
            val result = analyzer.analyze(listOf(node), screenW, screenH)
            assertFalse("Expected NO countdown for '${node.text}' (${node.viewIdResourceName})", result.hasActiveCountdown)
            assertNull("Expected null remainingSeconds for '${node.text}'", result.remainingSeconds)
        }
    }

    @Test
    fun countdownPrecedence_moreSpecificTierWinsAndMaxWinsWithinSameTier() {
        // Tier 1 ("Reward in 12s") beats Tier 4 (bare "5" in top bar)
        val tier1VsTier4 = analyzer.analyze(
            listOf(
                UiNodeSnapshot(nodeId = 1, text = "5", bounds = NodeBounds(40, 40, 120, 120)),
                UiNodeSnapshot(nodeId = 2, text = "Reward in 12s")
            ),
            screenW,
            screenH
        )
        assertTrue(tier1VsTier4.hasActiveCountdown)
        assertEquals(12, tier1VsTier4.remainingSeconds)

        // Same Tier 1: max seconds wins conservatively ("Reward in 12s" beats "Skip in 3s")
        val sameTier = analyzer.analyze(
            listOf(
                UiNodeSnapshot(nodeId = 1, text = "Skip in 3s"),
                UiNodeSnapshot(nodeId = 2, text = "Reward in 12s")
            ),
            screenW,
            screenH
        )
        assertTrue(sameTier.hasActiveCountdown)
        assertEquals(12, sameTier.remainingSeconds)
    }

    @Test
    fun rewardGranted_overridesStaleCountdownAndRejectsFutureOrNegatedPhrases() {
        val grantedPhrases = listOf(
            "Reward granted",
            "Reward earned",
            "Reward unlocked",
            "You can now close",
            "Ad complete",
            "Thanks for watching"
        )
        for (phrase in grantedPhrases) {
            val result = analyzer.analyze(
                listOf(
                    UiNodeSnapshot(nodeId = 1, text = phrase),
                    UiNodeSnapshot(nodeId = 2, text = "Closing in 2s")
                ),
                screenW,
                screenH
            )
            assertTrue("Expected rewardGranted for '$phrase'", result.rewardGranted)
            assertFalse("Expected countdown overridden for '$phrase'", result.hasActiveCountdown)
            assertNull(result.remainingSeconds)
        }

        // "Reward granted in 5s" is an ACTIVE countdown, NOT rewardGranted
        val futureReward = analyzer.analyze(
            listOf(UiNodeSnapshot(text = "Reward granted in 5s")),
            screenW,
            screenH
        )
        assertFalse(futureReward.rewardGranted)
        assertTrue(futureReward.hasActiveCountdown)
        assertEquals(5, futureReward.remainingSeconds)

        // Negated reward phrase does NOT mark rewardGranted
        val negated = analyzer.analyze(
            listOf(UiNodeSnapshot(text = "You will not receive a reward")),
            screenW,
            screenH
        )
        assertFalse(negated.rewardGranted)
    }

    @Test
    fun loseRewardDialogGuard_selectsResumeOrCancelAndSuppressesCloseCandidates() {
        val closeBtn = UiNodeSnapshot(
            nodeId = 1,
            text = "Close",
            viewIdResourceName = "com.game:id/ad_close",
            bounds = topRightBounds(),
            isClickable = true
        )
        val resumeBtn = UiNodeSnapshot(
            nodeId = 2,
            text = "Resume",
            bounds = NodeBounds(560, 1200, 960, 1320),
            isClickable = true
        )
        val installBait = UiNodeSnapshot(
            nodeId = 3,
            text = "Install Now",
            bounds = NodeBounds(100, 2000, 980, 2150),
            isClickable = true
        )
        val dialogText = UiNodeSnapshot(
            nodeId = 4,
            text = "You will lose your reward if you close now."
        )

        val result = analyzer.analyze(
            listOf(dialogText, closeBtn, resumeBtn, installBait),
            screenW,
            screenH
        )
        assertEquals(resumeBtn, result.resumeDialogButton)
        assertNull("Close candidate MUST be suppressed during Lose Reward dialog", result.bestCloseCandidate)

        // Cancel variant: "Close video? You will lose your reward" [Close Anyway] [Cancel]
        val closeAnyway = UiNodeSnapshot(nodeId = 10, text = "Close Anyway", bounds = NodeBounds(100, 1200, 480, 1320), isClickable = true)
        val cancelBtn = UiNodeSnapshot(nodeId = 11, text = "Cancel", bounds = NodeBounds(560, 1200, 960, 1320), isClickable = true)
        val cancelResult = analyzer.analyze(
            listOf(
                UiNodeSnapshot(nodeId = 9, text = "Close video? You will lose your reward"),
                closeAnyway,
                cancelBtn,
                closeBtn
            ),
            screenW,
            screenH
        )
        assertEquals(cancelBtn, cancelResult.resumeDialogButton)
        assertNull(cancelResult.bestCloseCandidate)

        // "Keep watching" outranks "Cancel", and negative buttons ("Exit", "Leave", "Confirm") are never picked
        val keepWatching = UiNodeSnapshot(nodeId = 20, text = "Keep watching", bounds = NodeBounds(560, 1200, 960, 1320), isClickable = true)
        val exitBtn = UiNodeSnapshot(nodeId = 21, text = "Exit", bounds = NodeBounds(100, 1200, 480, 1320), isClickable = true)
        val leaveBtn = UiNodeSnapshot(nodeId = 22, text = "Leave", bounds = NodeBounds(100, 1350, 480, 1450), isClickable = true)
        val confirmBtn = UiNodeSnapshot(nodeId = 23, text = "Confirm", bounds = NodeBounds(100, 1500, 480, 1600), isClickable = true)
        val keepResult = analyzer.analyze(
            listOf(
                UiNodeSnapshot(nodeId = 19, text = "Are you sure you want to close?"),
                exitBtn, leaveBtn, confirmBtn, cancelBtn, keepWatching
            ),
            screenW,
            screenH
        )
        assertEquals(keepWatching, keepResult.resumeDialogButton)
        assertNull(keepResult.bestCloseCandidate)

        // Dialog with ONLY negative buttons -> resumeDialogButton is null AND bestCloseCandidate is still suppressed
        val onlyNegativeResult = analyzer.analyze(
            listOf(
                UiNodeSnapshot(nodeId = 30, text = "Lose reward?"),
                exitBtn, leaveBtn, confirmBtn, closeBtn
            ),
            screenW,
            screenH
        )
        assertNull(onlyNegativeResult.resumeDialogButton)
        assertNull(onlyNegativeResult.bestCloseCandidate)
    }

    @Test
    fun tier1SdkIds_detectCloseSkipForwardAndIgnorePackagePrefixCtaWords() {
        val sdkCases = listOf(
            "com.applovin.sdk:id/al_close" to CloseKind.CLOSE,
            "com.applovin.sdk:id/al_skip" to CloseKind.SKIP,
            "com.fyber:id/ia_tv_close_button" to CloseKind.CLOSE,
            "com.ad:id/mraid_close" to CloseKind.CLOSE,
            "com.pangle:id/tt_video_ad_close" to CloseKind.CLOSE,
            "com.mbridge:id/mbridge_iv_close" to CloseKind.CLOSE,
            "com.vungle:id/vungle_close" to CloseKind.CLOSE,
            "com.adveil.app:id/ad_close" to CloseKind.CLOSE,
            "com.adveil.app:id/sim_ad_close_btn" to CloseKind.CLOSE,
            "com.adveil.app:id/sim_ad_forward_btn" to CloseKind.FORWARD,
            "com.ad.sdk:id/skip_button" to CloseKind.SKIP,
            // Package prefix contains "open" & "play" -> MUST NOT trigger CTA rejection!
            "com.openworld.playgame:id/ad_close" to CloseKind.CLOSE,
            // "player" token in ID -> MUST NOT trigger "play" CTA token rejection!
            "com.game:id/video_player_close" to CloseKind.CLOSE
        )

        for ((resId, expectedKind) in sdkCases) {
            val node = UiNodeSnapshot(
                nodeId = 1,
                viewIdResourceName = resId,
                bounds = topRightBounds(),
                isClickable = true
            )
            val candidate = analyzer.analyze(listOf(node), screenW, screenH).bestCloseCandidate
            assertNotNull("Expected candidate for $resId", candidate)
            assertEquals("Wrong kind for $resId", expectedKind, candidate!!.kind)
            assertTrue("Expected score >= 100 for $resId, got ${candidate.score}", candidate.score >= 100)
        }
    }

    @Test
    fun tier2AccessibleLabels_scoreCorrectlyAndRejectPromotionalCopy() {
        val labelCases = listOf(
            "Close" to CloseKind.CLOSE,
            "Close ad" to CloseKind.CLOSE,
            "Dismiss" to CloseKind.CLOSE,
            "Done" to CloseKind.CLOSE,
            "X" to CloseKind.CLOSE,
            "✕" to CloseKind.CLOSE,
            "×" to CloseKind.CLOSE,
            "✖" to CloseKind.CLOSE,
            "Skip" to CloseKind.SKIP,
            "Skip ad" to CloseKind.SKIP,
            "Skip >>" to CloseKind.SKIP,
            ">>" to CloseKind.FORWARD,
            "»" to CloseKind.FORWARD,
            "Next" to CloseKind.FORWARD,
            "Forward" to CloseKind.FORWARD,
            "Tap to close" to CloseKind.CLOSE
        )

        for ((label, expectedKind) in labelCases) {
            val node = UiNodeSnapshot(
                nodeId = 1,
                text = label,
                bounds = topRightBounds(),
                isClickable = true
            )
            val candidate = analyzer.analyze(listOf(node), screenW, screenH).bestCloseCandidate
            assertNotNull("Expected candidate for label '$label'", candidate)
            assertEquals("Wrong kind for label '$label'", expectedKind, candidate!!.kind)
            assertTrue("Score should be 70..90 for '$label', got ${candidate.score}", candidate.score in 70..90)
        }

        // Promotional copy must NOT match Tier 2
        val promoCopy = listOf("Close the deal!", "Next level!", "Done shopping?")
        for (promo in promoCopy) {
            val node = UiNodeSnapshot(
                nodeId = 1,
                text = promo,
                bounds = NodeBounds(300, 1000, 600, 1100),
                isClickable = true
            )
            assertNull("Promo '$promo' must not match close", analyzer.analyze(listOf(node), screenW, screenH).bestCloseCandidate)
        }
    }

    @Test
    fun tier3HeuristicCorner_exactGeometryBoundariesAndCountdownSuppression() {
        // Exact top-right (centerX = 960 >= 864, centerY = 336 <= 336, bottom = 384 <= 384, w=100, h=96)
        val topRight = UiNodeSnapshot(
            nodeId = 1,
            className = "android.widget.ImageView",
            bounds = NodeBounds(910, 288, 1010, 384),
            isClickable = true
        )
        val rightCandidate = analyzer.analyze(listOf(topRight), screenW, screenH).bestCloseCandidate
        assertNotNull(rightCandidate)
        assertEquals(CloseKind.HEURISTIC_CORNER, rightCandidate!!.kind)
        assertEquals(65, rightCandidate.score)

        // Exact top-left (centerX = 216 <= 216, centerY = 336 <= 336)
        val topLeft = UiNodeSnapshot(
            nodeId = 2,
            className = "android.widget.ImageButton",
            bounds = NodeBounds(166, 288, 266, 384),
            isClickable = true
        )
        val leftCandidate = analyzer.analyze(listOf(topLeft), screenW, screenH).bestCloseCandidate
        assertNotNull(leftCandidate)
        assertEquals(CloseKind.HEURISTIC_CORNER, leftCandidate!!.kind)
        assertEquals(55, leftCandidate.score)

        // Top-right (65) beats top-left (55)
        val both = analyzer.analyze(listOf(topLeft, topRight), screenW, screenH).bestCloseCandidate
        assertEquals(topRight, both?.node)

        // Rejected boundaries:
        // centerY > 14% H (360 > 336)
        val tooLow = topRight.copy(bounds = NodeBounds(910, 320, 1010, 400))
        assertNull(analyzer.analyze(listOf(tooLow), screenW, screenH).bestCloseCandidate)

        // centerX in middle (270 > 216 and < 864)
        val middle = topRight.copy(bounds = NodeBounds(220, 40, 320, 120))
        assertNull(analyzer.analyze(listOf(middle), screenW, screenH).bestCloseCandidate)

        // width < 16px
        val tooSmall = topRight.copy(bounds = NodeBounds(1000, 40, 1015, 70))
        assertNull(analyzer.analyze(listOf(tooSmall), screenW, screenH).bestCloseCandidate)

        // width > 18% W (195 > 194.4)
        val tooWide = topRight.copy(bounds = NodeBounds(880, 40, 1075, 140))
        assertNull(analyzer.analyze(listOf(tooWide), screenW, screenH).bestCloseCandidate)

        // aspect ratio < 0.4 or > 2.5
        val tooTallRatio = topRight.copy(bounds = NodeBounds(980, 40, 1010, 120)) // 30/80 = 0.375
        assertNull(analyzer.analyze(listOf(tooTallRatio), screenW, screenH).bestCloseCandidate)
        val tooWideRatio = topRight.copy(bounds = NodeBounds(880, 40, 1040, 100)) // 160/60 = 2.667
        assertNull(analyzer.analyze(listOf(tooWideRatio), screenW, screenH).bestCloseCandidate)

        // Non-clickable rejected for heuristic
        assertNull(analyzer.analyze(listOf(topRight.copy(isClickable = false)), screenW, screenH).bestCloseCandidate)

        // Suppressed while countdown is active
        val duringCountdown = analyzer.analyze(
            listOf(topRight, UiNodeSnapshot(nodeId = 99, text = "Reward in 10s")),
            screenW,
            screenH
        )
        assertTrue(duringCountdown.hasActiveCountdown)
        assertNull(duringCountdown.bestCloseCandidate)

        // Permitted when rewardGranted overrides countdown
        val afterReward = analyzer.analyze(
            listOf(
                topRight,
                UiNodeSnapshot(nodeId = 99, text = "Reward in 10s"),
                UiNodeSnapshot(nodeId = 100, text = "Reward granted")
            ),
            screenW,
            screenH
        )
        assertTrue(afterReward.rewardGranted)
        assertFalse(afterReward.hasActiveCountdown)
        assertEquals(topRight, afterReward.bestCloseCandidate?.node)
    }

    @Test
    fun strictNegativeFilters_rejectCtasMuteInfoAdChoicesOversizedAndInvalidNodes() {
        val rejectedCloseNodes = listOf(
            // CTAs
            UiNodeSnapshot(text = "Install Now", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Download", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Get", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Open", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Play Now", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Try Now", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Learn More", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Shop Now", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Buy Now", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Google Play", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "App Store", bounds = topRightBounds(), isClickable = true),
            // CTA masquerading as close
            UiNodeSnapshot(text = "Install X", viewIdResourceName = "com.ad:id/ad_close", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "X", viewIdResourceName = "com.ad:id/ad_call_to_action", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "X", viewIdResourceName = "com.ad:id/install_button", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "X", viewIdResourceName = "com.ad:id/download_btn", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "X", viewIdResourceName = "com.ad:id/store_badge", bounds = topRightBounds(), isClickable = true),
            // Mute / Info / AdChoices / Privacy / Report / Replay
            UiNodeSnapshot(viewIdResourceName = "com.pangle:id/tt_top_mute", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(viewIdResourceName = "com.pangle:id/tt_top_dislike", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(contentDescription = "AdChoices", bounds = topLeftBounds(), isClickable = true),
            UiNodeSnapshot(contentDescription = "Why this ad", bounds = topLeftBounds(), isClickable = true),
            UiNodeSnapshot(contentDescription = "Mute", bounds = topRightBounds(), isClickable = true),
            UiNodeSnapshot(text = "Info", bounds = topLeftBounds(), isClickable = true),
            UiNodeSnapshot(text = "i", bounds = topLeftBounds(), isClickable = true),
            UiNodeSnapshot(text = "Privacy", bounds = topLeftBounds(), isClickable = true),
            UiNodeSnapshot(text = "Report", bounds = topLeftBounds(), isClickable = true),
            UiNodeSnapshot(text = "Replay", bounds = topRightBounds(), isClickable = true),
            // Oversized click-trap (>35% W = 379px or >20% H = 481px on 1080x2400)
            UiNodeSnapshot(text = "Close", bounds = NodeBounds(0, 0, 379, 100), isClickable = true),
            UiNodeSnapshot(text = "Close", bounds = NodeBounds(0, 0, 100, 481), isClickable = true),
            // Invisible, disabled, invalid bounds
            UiNodeSnapshot(text = "Close", bounds = topRightBounds(), isClickable = true, isVisibleToUser = false),
            UiNodeSnapshot(text = "Close", bounds = topRightBounds(), isClickable = true, isEnabled = false),
            UiNodeSnapshot(text = "Close", bounds = NodeBounds(0, 0, 0, 0), isClickable = true)
        )

        for (node in rejectedCloseNodes) {
            assertNull(
                "Node must be rejected: text='${node.text}', desc='${node.contentDescription}', id='${node.viewIdResourceName}'",
                analyzer.analyze(listOf(node), screenW, screenH).bestCloseCandidate
            )
        }

        // Exact oversized boundary (378px W, 480px H) is allowed
        val maxAllowedClose = UiNodeSnapshot(text = "Close", bounds = NodeBounds(0, 0, 378, 480), isClickable = true)
        assertNotNull(analyzer.analyze(listOf(maxAllowedClose), screenW, screenH).bestCloseCandidate)

        // When paired with genuine ad_close, ONLY ad_close is selected
        val genuineClose = UiNodeSnapshot(
            nodeId = 999,
            viewIdResourceName = "com.adveil.app:id/ad_close",
            bounds = topRightBounds(),
            isClickable = true
        )
        val combined = analyzer.analyze(rejectedCloseNodes + genuineClose, screenW, screenH)
        assertEquals(genuineClose, combined.bestCloseCandidate?.node)
    }

    @Test
    fun tieBreakingAndTurkishLocaleIndependence() {
        val tier1 = UiNodeSnapshot(nodeId = 1, viewIdResourceName = "com.ad:id/ad_close", bounds = topLeftBounds(), isClickable = true)
        val tier2 = UiNodeSnapshot(nodeId = 2, text = "Close", bounds = topRightBounds(), isClickable = true)
        val tier3 = UiNodeSnapshot(nodeId = 3, className = "android.widget.ImageView", bounds = topRightBounds(), isClickable = true)

        assertEquals(tier1, analyzer.analyze(listOf(tier3, tier2, tier1), screenW, screenH).bestCloseCandidate?.node)
        assertEquals(tier2, analyzer.analyze(listOf(tier3, tier2), screenW, screenH).bestCloseCandidate?.node)

        // Equal score: CLOSE > SKIP > FORWARD
        val closeLabel = UiNodeSnapshot(nodeId = 10, text = "Close", bounds = topLeftBounds(), isClickable = true)
        val skipLabel = UiNodeSnapshot(nodeId = 11, text = "Skip", bounds = topRightBounds(), isClickable = true)
        val forwardLabel = UiNodeSnapshot(nodeId = 12, text = ">>", bounds = topRightBounds(), isClickable = true)
        assertEquals(closeLabel, analyzer.analyze(listOf(forwardLabel, skipLabel, closeLabel), screenW, screenH).bestCloseCandidate?.node)
        assertEquals(skipLabel, analyzer.analyze(listOf(forwardLabel, skipLabel), screenW, screenH).bestCloseCandidate?.node)

        // Turkish locale check
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            // "INSTALL" must still be rejected as CTA under Turkish locale
            val installUpper = UiNodeSnapshot(text = "INSTALL", bounds = topRightBounds(), isClickable = true)
            assertNull(analyzer.analyze(listOf(installUpper), screenW, screenH).bestCloseCandidate)
            // "INFO" must still be rejected under Turkish locale
            val infoUpper = UiNodeSnapshot(text = "INFO", bounds = topLeftBounds(), isClickable = true)
            assertNull(analyzer.analyze(listOf(infoUpper), screenW, screenH).bestCloseCandidate)
            // "SKIP" and "DISMISS" must still match under Turkish locale
            val skipUpper = UiNodeSnapshot(text = "SKIP", bounds = topRightBounds(), isClickable = true)
            assertEquals(CloseKind.SKIP, analyzer.analyze(listOf(skipUpper), screenW, screenH).bestCloseCandidate?.kind)
            val dismissUpper = UiNodeSnapshot(text = "DISMISS", bounds = topRightBounds(), isClickable = true)
            assertEquals(CloseKind.CLOSE, analyzer.analyze(listOf(dismissUpper), screenW, screenH).bestCloseCandidate?.kind)
        } finally {
            Locale.setDefault(original)
        }
    }
}
