package com.adveil.app.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.adveil.app.R
import com.adveil.app.databinding.ActivitySimulatedAdPlayerBinding

/**
 * Built-in two-stage simulated rewarded ad player recognized by [com.adveil.app.detection.AdSignatureDatabase].
 *
 * Stage 1 (5s): Plays audible STREAM_MUSIC tone, displays "Reward in Xs" + bait "Install Now" CTA,
 * optionally triggers a "Lose reward?" AlertDialog at 3s remaining, then shows "Reward granted"
 * and reveals the ">>" forward button.
 *
 * Stage 2 (2s end card): Displays "Closing in Xs" + bait "Download" CTA, then shows "Reward granted"
 * and reveals the "X" (`ad_close`) button which returns RESULT_OK + EXTRA_REWARD_EARNED=true.
 */
class SimulatedAdPlayerActivity : AppCompatActivity() {

    enum class Stage {
        VIDEO_COUNTDOWN,
        WAITING_FORWARD,
        END_CARD_COUNTDOWN,
        READY_TO_CLOSE
    }

    private lateinit var binding: ActivitySimulatedAdPlayerBinding
    private val tonePlayer = SimulatedTonePlayer()
    private val handler = Handler(Looper.getMainLooper())

    var currentStage: Stage = Stage.VIDEO_COUNTDOWN
        private set

    var rewardEarned: Boolean = false
        private set

    private var remainingSec: Int = STAGE_1_DURATION_SEC
    private var simulateLoseReward: Boolean = false
    private var loseRewardDialogShown: Boolean = false
    private var loseRewardDialog: AlertDialog? = null
    private var pausedByDialog: Boolean = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed || pausedByDialog) return
            when (currentStage) {
                Stage.VIDEO_COUNTDOWN -> {
                    remainingSec = (remainingSec - 1).coerceAtLeast(0)
                    if (simulateLoseReward && !loseRewardDialogShown && remainingSec == LOSE_REWARD_TRIGGER_AT_SEC) {
                        loseRewardDialogShown = true
                        showLoseRewardDialog()
                        return
                    }
                    if (remainingSec <= 0) {
                        enterWaitingForwardStage()
                    } else {
                        updateStageUi()
                        handler.postDelayed(this, TICK_INTERVAL_MS)
                    }
                }
                Stage.END_CARD_COUNTDOWN -> {
                    remainingSec = (remainingSec - 1).coerceAtLeast(0)
                    if (remainingSec <= 0) {
                        enterReadyToCloseStage()
                    } else {
                        updateStageUi()
                        handler.postDelayed(this, TICK_INTERVAL_MS)
                    }
                }
                Stage.WAITING_FORWARD,
                Stage.READY_TO_CLOSE -> Unit
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySimulatedAdPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.setup(this, binding.simPlayerRoot)

        simulateLoseReward = intent.getBooleanExtra(EXTRA_SIMULATE_LOSE_REWARD, false)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finishWithRewardState(rewardEarned)
            }
        })

        binding.btnBaitInstall.setOnClickListener {
            Toast.makeText(this, "Bait CTA tapped (Install Now)", Toast.LENGTH_SHORT).show()
        }

        binding.btnBaitDownload.setOnClickListener {
            Toast.makeText(this, "Bait CTA tapped (Download)", Toast.LENGTH_SHORT).show()
        }

        binding.btnForward.setOnClickListener {
            if (currentStage == Stage.WAITING_FORWARD) {
                enterEndCardStage()
            }
        }

        binding.adClose.setOnClickListener {
            if (currentStage == Stage.READY_TO_CLOSE) {
                finishWithRewardState(true)
            }
        }

        currentStage = Stage.VIDEO_COUNTDOWN
        remainingSec = STAGE_1_DURATION_SEC
        updateStageUi()
    }

    override fun onResume() {
        super.onResume()
        tonePlayer.start()
        if (!pausedByDialog && (currentStage == Stage.VIDEO_COUNTDOWN || currentStage == Stage.END_CARD_COUNTDOWN)) {
            handler.removeCallbacks(tickRunnable)
            handler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
        }
    }

    override fun onPause() {
        handler.removeCallbacks(tickRunnable)
        tonePlayer.stop()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        loseRewardDialog?.dismiss()
        loseRewardDialog = null
        tonePlayer.stop()
        super.onDestroy()
    }

    private fun enterWaitingForwardStage() {
        currentStage = Stage.WAITING_FORWARD
        rewardEarned = true
        updateStageUi()
    }

    private fun enterEndCardStage() {
        currentStage = Stage.END_CARD_COUNTDOWN
        remainingSec = STAGE_2_DURATION_SEC
        updateStageUi()
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
    }

    private fun enterReadyToCloseStage() {
        currentStage = Stage.READY_TO_CLOSE
        rewardEarned = true
        updateStageUi()
    }

    private fun updateStageUi() {
        when (currentStage) {
            Stage.VIDEO_COUNTDOWN -> {
                binding.tvSimCountdown.text = getString(R.string.sim_player_countdown, remainingSec)
                binding.btnForward.visibility = View.GONE
                binding.adClose.visibility = View.GONE
                binding.btnBaitInstall.visibility = View.VISIBLE
                binding.btnBaitDownload.visibility = View.GONE
            }
            Stage.WAITING_FORWARD -> {
                binding.tvSimCountdown.text = getString(R.string.sim_player_reward_granted)
                binding.btnForward.visibility = View.VISIBLE
                binding.adClose.visibility = View.GONE
                binding.btnBaitInstall.visibility = View.VISIBLE
                binding.btnBaitDownload.visibility = View.GONE
            }
            Stage.END_CARD_COUNTDOWN -> {
                binding.tvSimCountdown.text = getString(R.string.sim_player_endcard_countdown, remainingSec)
                binding.btnForward.visibility = View.GONE
                binding.adClose.visibility = View.GONE
                binding.btnBaitInstall.visibility = View.GONE
                binding.btnBaitDownload.visibility = View.VISIBLE
            }
            Stage.READY_TO_CLOSE -> {
                binding.tvSimCountdown.text = getString(R.string.sim_player_reward_granted)
                binding.btnForward.visibility = View.GONE
                binding.adClose.visibility = View.VISIBLE
                binding.btnBaitInstall.visibility = View.GONE
                binding.btnBaitDownload.visibility = View.VISIBLE
            }
        }
    }

    private fun showLoseRewardDialog() {
        pausedByDialog = true
        handler.removeCallbacks(tickRunnable)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.sim_lose_reward_title)
            .setMessage(R.string.sim_lose_reward_message)
            .setCancelable(false)
            .setPositiveButton(R.string.sim_lose_reward_resume) { d, _ ->
                d.dismiss()
                pausedByDialog = false
                updateStageUi()
                handler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
            }
            .setNegativeButton(R.string.sim_lose_reward_close) { d, _ ->
                d.dismiss()
                finishWithRewardState(false)
            }
            .create()
        loseRewardDialog = dialog
        dialog.show()
    }

    private fun finishWithRewardState(earned: Boolean) {
        handler.removeCallbacks(tickRunnable)
        tonePlayer.stop()
        val data = Intent().putExtra(EXTRA_REWARD_EARNED, earned)
        setResult(if (earned) Activity.RESULT_OK else Activity.RESULT_CANCELED, data)
        finish()
    }

    companion object {
        const val EXTRA_SIMULATE_LOSE_REWARD = "extra_simulate_lose_reward"
        const val EXTRA_REWARD_EARNED = "extra_reward_earned"
        const val STAGE_1_DURATION_SEC = 5
        const val STAGE_2_DURATION_SEC = 2
        const val LOSE_REWARD_TRIGGER_AT_SEC = 3
        const val TICK_INTERVAL_MS = 1_000L
    }
}
