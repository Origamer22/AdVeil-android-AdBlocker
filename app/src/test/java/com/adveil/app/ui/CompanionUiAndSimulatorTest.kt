package com.adveil.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.adveil.app.R
import com.adveil.app.data.AppConstants
import com.adveil.app.data.AppFilterMode
import com.adveil.app.data.AppPreferences
import com.adveil.app.detection.AdNodeAnalyzer
import com.adveil.app.detection.AdSignatureDatabase
import com.adveil.app.detection.CloseKind
import com.adveil.app.detection.NodeBounds
import com.adveil.app.detection.UiNodeSnapshot
import com.adveil.app.service.AdVeilAccessibilityService
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CompanionUiAndSimulatorTest {

    private lateinit var context: Context
    private lateinit var prefs: AppPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(AppPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        prefs = AppPreferences.from(context)
        AdVeilAccessibilityService.isConnected = false
    }

    @After
    fun tearDown() {
        AdVeilAccessibilityService.isConnected = false
    }

    @Test
    fun mainActivityDisplaysStatsAndPersistsMasterSwitch() {
        prefs.recordAdHidden(25)
        prefs.recordAdHidden(40)
        AdVeilAccessibilityService.isConnected = true

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        assertEquals("2", activity.findViewById<TextView>(R.id.tvAdsHiddenValue).text.toString())
        assertEquals("1m 05s", activity.findViewById<TextView>(R.id.tvTimeSavedValue).text.toString())
        assertEquals(
            activity.getString(R.string.status_active_title),
            activity.findViewById<TextView>(R.id.tvStatusTitle).text.toString()
        )

        val masterSwitch = activity.findViewById<MaterialSwitch>(R.id.switchMasterEnabled)
        assertTrue(masterSwitch.isChecked)
        masterSwitch.performClick()
        assertFalse(prefs.isEnabled)
        assertEquals(
            activity.getString(R.string.status_paused_title),
            activity.findViewById<TextView>(R.id.tvStatusTitle).text.toString()
        )

        controller.destroy()
    }

    @Test
    fun appFilterActivitySwitchesModesCleanly() {
        val controller = Robolectric.buildActivity(AppFilterActivity::class.java).setup()
        val activity = controller.get()

        assertEquals(AppFilterMode.ALL_EXCEPT_EXCLUDED, prefs.appFilterMode)
        val toggleGroup = activity.findViewById<MaterialButtonToggleGroup>(R.id.toggleFilterMode)
        toggleGroup.check(R.id.btnModeAllowlist)
        assertEquals(AppFilterMode.ONLY_ALLOWLISTED, prefs.appFilterMode)

        toggleGroup.check(R.id.btnModeAll)
        assertEquals(AppFilterMode.ALL_EXCEPT_EXCLUDED, prefs.appFilterMode)

        controller.destroy()
    }

    @Test
    fun settingsActivitySavesSanitizedKeywordsAndResetsDefaults() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val activity = controller.get()

        val etKeywords = activity.findViewById<TextInputEditText>(R.id.etCustomKeywords)
        etKeywords.setText("Bonus Spin, FREE GEMS, a, bonus spin")
        activity.findViewById<View>(R.id.btnSaveKeywords).performClick()

        assertEquals(listOf("bonus spin", "free gems"), prefs.customTriggerKeywords)

        val redirectSwitch = activity.findViewById<MaterialSwitch>(R.id.switchRedirectGuard)
        redirectSwitch.performClick()
        assertFalse(prefs.enableStoreRedirectGuard)

        activity.findViewById<View>(R.id.btnResetDefaults).performClick()
        assertTrue(prefs.enableStoreRedirectGuard)
        assertTrue(prefs.customTriggerKeywords.isEmpty())

        controller.destroy()
    }

    @Test
    fun simulatorTwoStageFlowCompletesAndAnalyzerRecognizesControlsWhileIgnoringBaitCtas() {
        assertTrue(
            AdSignatureDatabase.isKnownAdWindow(
                AppConstants.ADVEIL_PACKAGE,
                AppConstants.SIMULATED_AD_PLAYER_CLASS
            )
        )
        assertFalse(
            AdSignatureDatabase.isKnownAdWindow(
                AppConstants.ADVEIL_PACKAGE,
                AppConstants.SIMULATED_AD_HOST_CLASS
            )
        )

        val intent = Intent(context, SimulatedAdPlayerActivity::class.java).apply {
            putExtra(SimulatedAdPlayerActivity.EXTRA_SIMULATE_LOSE_REWARD, false)
        }
        val controller = Robolectric.buildActivity(SimulatedAdPlayerActivity::class.java, intent).setup()
        val player = controller.get()
        val analyzer = AdNodeAnalyzer()

        val tvCountdown = player.findViewById<TextView>(R.id.tvSimCountdown)
        val btnForward = player.findViewById<Button>(R.id.btnForward)
        val btnClose = player.findViewById<Button>(R.id.ad_close)
        val btnInstall = player.findViewById<Button>(R.id.btnBaitInstall)

        // Stage 1 active countdown: analyzer sees 5s countdown, rejects Install Now bait CTA
        assertEquals(SimulatedAdPlayerActivity.Stage.VIDEO_COUNTDOWN, player.currentStage)
        assertEquals("Reward in 5s", tvCountdown.text.toString())
        val stage1Result = analyzer.analyze(
            nodes = listOf(
                UiNodeSnapshot(1, text = tvCountdown.text.toString(), bounds = NodeBounds(30, 40, 260, 100)),
                UiNodeSnapshot(2, text = btnInstall.text.toString(), bounds = NodeBounds(100, 1400, 980, 1550), isClickable = true)
            ),
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertTrue(stage1Result.hasActiveCountdown)
        assertEquals(5, stage1Result.remainingSeconds)
        assertNull(stage1Result.bestCloseCandidate)

        // Advance past 5-second Stage 1 countdown -> WAITING_FORWARD ("Reward granted" + ">>" visible)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5500))
        assertEquals(SimulatedAdPlayerActivity.Stage.WAITING_FORWARD, player.currentStage)
        assertEquals(View.VISIBLE, btnForward.visibility)
        assertEquals("Reward granted", tvCountdown.text.toString())

        val forwardResult = analyzer.analyze(
            nodes = listOf(
                UiNodeSnapshot(1, text = tvCountdown.text.toString(), bounds = NodeBounds(30, 40, 300, 100)),
                UiNodeSnapshot(
                    2,
                    text = btnForward.text.toString(),
                    contentDescription = btnForward.contentDescription?.toString(),
                    viewIdResourceName = "com.adveil.app:id/btnForward",
                    bounds = NodeBounds(950, 40, 1040, 130),
                    isClickable = true
                ),
                UiNodeSnapshot(3, text = "Install Now", bounds = NodeBounds(100, 1400, 980, 1550), isClickable = true)
            ),
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertTrue(forwardResult.rewardGranted)
        assertNotNull(forwardResult.bestCloseCandidate)
        assertEquals(2, forwardResult.bestCloseCandidate!!.node.nodeId)
        assertEquals(CloseKind.FORWARD, forwardResult.bestCloseCandidate!!.kind)

        // Click forward -> Stage 2 end card (2s countdown)
        btnForward.performClick()
        assertEquals(SimulatedAdPlayerActivity.Stage.END_CARD_COUNTDOWN, player.currentStage)
        assertEquals("Closing in 2s", tvCountdown.text.toString())

        // Advance past 2-second Stage 2 end card -> READY_TO_CLOSE ("X" ad_close button visible)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2500))
        assertEquals(SimulatedAdPlayerActivity.Stage.READY_TO_CLOSE, player.currentStage)
        assertEquals(View.VISIBLE, btnClose.visibility)

        val closeResult = analyzer.analyze(
            nodes = listOf(
                UiNodeSnapshot(1, text = tvCountdown.text.toString(), bounds = NodeBounds(30, 40, 300, 100)),
                UiNodeSnapshot(
                    2,
                    text = btnClose.text.toString(),
                    contentDescription = btnClose.contentDescription?.toString(),
                    viewIdResourceName = "com.adveil.app:id/ad_close",
                    bounds = NodeBounds(950, 40, 1040, 130),
                    isClickable = true
                ),
                UiNodeSnapshot(3, text = "Download", bounds = NodeBounds(100, 1400, 980, 1550), isClickable = true)
            ),
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertNotNull(closeResult.bestCloseCandidate)
        assertEquals(2, closeResult.bestCloseCandidate!!.node.nodeId)
        assertEquals(CloseKind.CLOSE, closeResult.bestCloseCandidate!!.kind)

        // Click close -> finishes with RESULT_OK + EXTRA_REWARD_EARNED=true
        btnClose.performClick()
        assertTrue(player.isFinishing)
        val shadowActivity = shadowOf(player)
        assertEquals(Activity.RESULT_OK, shadowActivity.resultCode)
        assertTrue(
            shadowActivity.resultIntent.getBooleanExtra(
                SimulatedAdPlayerActivity.EXTRA_REWARD_EARNED,
                false
            )
        )

        controller.destroy()
    }

    @Test
    fun simulatorLoseRewardDialogTriggersAndResumeCompletesCountdown() {
        val intent = Intent(context, SimulatedAdPlayerActivity::class.java).apply {
            putExtra(SimulatedAdPlayerActivity.EXTRA_SIMULATE_LOSE_REWARD, true)
        }
        val controller = Robolectric.buildActivity(SimulatedAdPlayerActivity::class.java, intent).setup()
        val player = controller.get()

        // Advance 2.5s -> triggers "Lose reward?" dialog at 3s remaining and pauses countdown
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2500))
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestDialog() as? androidx.appcompat.app.AlertDialog
        assertNotNull(dialog)
        assertTrue(dialog!!.isShowing)

        // Click Resume -> countdown resumes and reaches WAITING_FORWARD after 3.5s
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3500))
        assertEquals(SimulatedAdPlayerActivity.Stage.WAITING_FORWARD, player.currentStage)

        controller.destroy()
    }
}
