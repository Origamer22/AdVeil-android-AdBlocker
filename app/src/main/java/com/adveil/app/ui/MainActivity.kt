package com.adveil.app.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.adveil.app.R
import com.adveil.app.data.AppFilterMode
import com.adveil.app.data.AppPreferences
import com.adveil.app.data.DurationFormatter
import com.adveil.app.databinding.ActivityMainBinding
import com.adveil.app.service.AccessibilityStatusHelper
import com.adveil.app.service.AdVeilAccessibilityService
import com.adveil.app.service.ServiceStatus

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private var guideExpanded: Boolean = false
    private var guideUserToggled: Boolean = false
    private var bindingSwitch: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.setup(this, binding.mainRoot)

        prefs = AppPreferences.from(this)

        binding.btnAccessibilityAction.setOnClickListener {
            if (!AccessibilityStatusHelper.openAccessibilitySettings(this)) {
                Toast.makeText(this, R.string.error_open_settings, Toast.LENGTH_SHORT).show()
            }
        }

        binding.layoutRestrictedGuideHeader.setOnClickListener {
            guideUserToggled = true
            setGuideExpanded(!guideExpanded)
        }

        binding.btnOpenAppInfo.setOnClickListener {
            if (!AccessibilityStatusHelper.openAppDetailsSettings(this)) {
                Toast.makeText(this, R.string.error_open_settings, Toast.LENGTH_SHORT).show()
            }
        }

        binding.switchMasterEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitch) return@setOnCheckedChangeListener
            prefs.isEnabled = isChecked
            AdVeilAccessibilityService.notifyPreferencesChanged()
            refreshDashboard()
        }

        binding.cardNavAppFilter.setOnClickListener {
            startActivity(Intent(this, AppFilterActivity::class.java))
        }

        binding.cardNavSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.cardNavSimulator.setOnClickListener {
            startActivity(Intent(this, SimulatedAdActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDashboard()
    }

    private fun refreshDashboard() {
        val enabled = prefs.isEnabled
        val status = AccessibilityStatusHelper.getStatus(this, enabled)

        val (titleRes, subtitleRes, dotColorRes, btnRes) = when (status) {
            ServiceStatus.ACTIVE -> Quad(
                R.string.status_active_title,
                R.string.status_active_subtitle,
                R.color.adveil_status_active,
                R.string.btn_manage_service
            )
            ServiceStatus.PAUSED -> Quad(
                R.string.status_paused_title,
                R.string.status_paused_subtitle,
                R.color.adveil_status_paused,
                R.string.btn_manage_service
            )
            ServiceStatus.SERVICE_DISABLED -> Quad(
                R.string.status_disabled_title,
                R.string.status_disabled_subtitle,
                R.color.adveil_status_disabled,
                R.string.btn_enable_accessibility
            )
            ServiceStatus.SERVICE_DISCONNECTED -> Quad(
                R.string.status_disconnected_title,
                R.string.status_disconnected_subtitle,
                R.color.adveil_status_paused,
                R.string.btn_manage_service
            )
        }

        binding.tvStatusTitle.setText(titleRes)
        binding.tvStatusSubtitle.setText(subtitleRes)
        binding.btnAccessibilityAction.setText(btnRes)
        binding.viewStatusDot.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, dotColorRes))

        if (!guideUserToggled) {
            val autoExpand = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                status == ServiceStatus.SERVICE_DISABLED
            setGuideExpanded(autoExpand)
        }

        bindingSwitch = true
        binding.switchMasterEnabled.isChecked = enabled
        bindingSwitch = false
        binding.tvMasterSwitchSummary.setText(
            if (enabled) R.string.master_switch_on else R.string.master_switch_off
        )

        binding.tvAdsHiddenValue.text = prefs.adsHiddenCount.toString()
        binding.tvTimeSavedValue.text = DurationFormatter.format(prefs.totalSecondsHidden)

        binding.tvNavAppFilterSummary.text = when (prefs.appFilterMode) {
            AppFilterMode.ALL_EXCEPT_EXCLUDED -> {
                val excludedCount = prefs.excludedPackages.size
                if (excludedCount == 0) {
                    getString(R.string.nav_app_filter_summary_all_none)
                } else {
                    getString(R.string.nav_app_filter_summary_all, excludedCount)
                }
            }
            AppFilterMode.ONLY_ALLOWLISTED -> {
                getString(R.string.nav_app_filter_summary_allowlist, prefs.allowlistedPackages.size)
            }
        }

        val watchAdState = getString(if (prefs.detectWatchAdClicks) R.string.state_on else R.string.state_off)
        val redirectState = getString(if (prefs.enableStoreRedirectGuard) R.string.state_on else R.string.state_off)
        binding.tvNavSettingsSummary.text = getString(
            R.string.nav_settings_summary,
            watchAdState,
            redirectState
        )
    }

    private fun setGuideExpanded(expanded: Boolean) {
        guideExpanded = expanded
        binding.layoutRestrictedGuideBody.visibility = if (expanded) View.VISIBLE else View.GONE
        binding.ivGuideChevron.rotation = if (expanded) 180f else 0f
    }

    private data class Quad(
        val titleRes: Int,
        val subtitleRes: Int,
        val dotColorRes: Int,
        val btnRes: Int
    )
}
