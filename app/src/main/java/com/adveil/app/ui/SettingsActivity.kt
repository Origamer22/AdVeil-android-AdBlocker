package com.adveil.app.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.adveil.app.R
import com.adveil.app.data.AppPreferences
import com.adveil.app.databinding.ActivitySettingsBinding
import com.adveil.app.service.AdVeilAccessibilityService

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPreferences
    private var syncingUi: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.setup(this, binding.settingsRoot)

        prefs = AppPreferences.from(this)

        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.btnResetDefaults.setOnClickListener {
            prefs.resetAutomationDefaults()
            AdVeilAccessibilityService.notifyPreferencesChanged()
            bindPreferences()
            Toast.makeText(this, R.string.settings_reset_done, Toast.LENGTH_SHORT).show()
        }

        binding.switchWatchAdClicks.setOnCheckedChangeListener { _, isChecked ->
            if (syncingUi) return@setOnCheckedChangeListener
            prefs.detectWatchAdClicks = isChecked
            AdVeilAccessibilityService.notifyPreferencesChanged()
        }

        binding.btnSaveKeywords.setOnClickListener {
            val raw = binding.etCustomKeywords.text?.toString().orEmpty()
            val sanitized = AppPreferences.sanitizeKeywords(raw)
            prefs.customTriggerKeywords = sanitized
            AdVeilAccessibilityService.notifyPreferencesChanged()
            bindKeywords()
            Toast.makeText(
                this,
                getString(R.string.settings_keywords_saved, sanitized.size),
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.switchRedirectGuard.setOnCheckedChangeListener { _, isChecked ->
            if (syncingUi) return@setOnCheckedChangeListener
            prefs.enableStoreRedirectGuard = isChecked
            AdVeilAccessibilityService.notifyPreferencesChanged()
        }

        binding.switchCornerFallback.setOnCheckedChangeListener { _, isChecked ->
            if (syncingUi) return@setOnCheckedChangeListener
            prefs.enableCornerFallback = isChecked
            AdVeilAccessibilityService.notifyPreferencesChanged()
        }

        binding.sliderMinWait.addOnChangeListener { _, value, fromUser ->
            if (syncingUi || !fromUser) return@addOnChangeListener
            prefs.minWaitBeforeHeuristicCloseSec = value.toInt()
            AdVeilAccessibilityService.notifyPreferencesChanged()
            bindTimings()
        }

        binding.sliderFallbackBack.addOnChangeListener { _, value, fromUser ->
            if (syncingUi || !fromUser) return@addOnChangeListener
            prefs.fallbackBackTimeoutSec = value.toInt()
            AdVeilAccessibilityService.notifyPreferencesChanged()
            bindTimings()
        }

        binding.sliderFailsafe.addOnChangeListener { _, value, fromUser ->
            if (syncingUi || !fromUser) return@addOnChangeListener
            prefs.maxFailsafeTimeoutSec = value.toInt()
            AdVeilAccessibilityService.notifyPreferencesChanged()
            bindTimings()
        }

        bindPreferences()
    }

    private fun bindPreferences() {
        syncingUi = true
        binding.switchWatchAdClicks.isChecked = prefs.detectWatchAdClicks
        binding.switchRedirectGuard.isChecked = prefs.enableStoreRedirectGuard
        binding.switchCornerFallback.isChecked = prefs.enableCornerFallback
        syncingUi = false

        bindKeywords()
        bindTimings()
    }

    private fun bindKeywords() {
        val keywords = prefs.customTriggerKeywords
        binding.etCustomKeywords.setText(keywords.joinToString(", "))
        binding.tvKeywordCount.text = getString(R.string.settings_custom_keywords_count, keywords.size)
    }

    private fun bindTimings() {
        val config = prefs.getAutomationConfig()
        syncingUi = true
        binding.sliderMinWait.value = config.minWaitBeforeHeuristicCloseSec.toFloat()
            .coerceIn(binding.sliderMinWait.valueFrom, binding.sliderMinWait.valueTo)
        binding.sliderFallbackBack.value = config.fallbackBackTimeoutSec.toFloat()
            .coerceIn(binding.sliderFallbackBack.valueFrom, binding.sliderFallbackBack.valueTo)
        // Round failsafe to nearest slider step (5s) for display consistency
        val snappedFailsafe = ((config.maxFailsafeTimeoutSec + 2) / 5) * 5
        binding.sliderFailsafe.value = snappedFailsafe.toFloat()
            .coerceIn(binding.sliderFailsafe.valueFrom, binding.sliderFailsafe.valueTo)
        syncingUi = false

        binding.tvMinWaitValue.text = getString(
            R.string.settings_seconds_value,
            config.minWaitBeforeHeuristicCloseSec
        )
        binding.tvFallbackBackValue.text = getString(
            R.string.settings_seconds_value,
            config.fallbackBackTimeoutSec
        )
        binding.tvFailsafeValue.text = getString(
            R.string.settings_seconds_value,
            config.maxFailsafeTimeoutSec
        )
    }
}
