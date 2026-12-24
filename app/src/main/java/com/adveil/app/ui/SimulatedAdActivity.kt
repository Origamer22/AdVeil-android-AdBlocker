package com.adveil.app.ui

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.adveil.app.R
import com.adveil.app.data.AppPreferences
import com.adveil.app.databinding.ActivitySimulatedAdBinding
import com.adveil.app.service.AccessibilityStatusHelper
import com.adveil.app.service.ServiceStatus

class SimulatedAdActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySimulatedAdBinding
    private lateinit var prefs: AppPreferences

    private val launchSimulatedAd =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val rewarded = result.resultCode == Activity.RESULT_OK &&
                result.data?.getBooleanExtra(SimulatedAdPlayerActivity.EXTRA_REWARD_EARNED, false) == true
            if (rewarded) {
                prefs.simulatorCoins += REWARD_COINS
                updateCoinsUi()
                binding.tvSimResult.setText(R.string.sim_result_rewarded)
                binding.tvSimResult.setTextColor(
                    ContextCompat.getColor(this, R.color.adveil_secondary)
                )
            } else {
                binding.tvSimResult.setText(R.string.sim_result_cancelled)
                binding.tvSimResult.setTextColor(
                    ContextCompat.getColor(this, R.color.adveil_warning)
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySimulatedAdBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.setup(this, binding.simulatorRoot)

        prefs = AppPreferences.from(this)

        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.cardSimServiceBanner.setOnClickListener {
            val status = AccessibilityStatusHelper.getStatus(this, prefs.isEnabled)
            if (status != ServiceStatus.ACTIVE) {
                AccessibilityStatusHelper.openAccessibilitySettings(this)
            }
        }

        binding.btnResetCoins.setOnClickListener {
            prefs.simulatorCoins = 0
            updateCoinsUi()
            binding.tvSimResult.setText(R.string.sim_result_idle)
            binding.tvSimResult.setTextColor(
                ContextCompat.getColor(this, R.color.adveil_on_surface_variant)
            )
        }

        binding.btnWatchAd.setOnClickListener {
            val intent = Intent(this, SimulatedAdPlayerActivity::class.java).apply {
                putExtra(
                    SimulatedAdPlayerActivity.EXTRA_SIMULATE_LOSE_REWARD,
                    binding.switchSimulateLoseReward.isChecked
                )
            }
            launchSimulatedAd.launch(intent)
        }

        updateCoinsUi()
    }

    override fun onResume() {
        super.onResume()
        refreshServiceBanner()
    }

    private fun updateCoinsUi() {
        binding.tvSimCoins.text = getString(R.string.sim_coins_value, prefs.simulatorCoins)
    }

    private fun refreshServiceBanner() {
        val status = AccessibilityStatusHelper.getStatus(this, prefs.isEnabled)
        val ready = status == ServiceStatus.ACTIVE
        binding.tvSimServiceStatus.setText(
            if (ready) R.string.sim_service_ready else R.string.sim_service_not_ready
        )
        val dotColor = if (ready) R.color.adveil_status_active else R.color.adveil_status_paused
        binding.viewSimServiceDot.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, dotColor))
    }

    companion object {
        const val REWARD_COINS = 100
    }
}
