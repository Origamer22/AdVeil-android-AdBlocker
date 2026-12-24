package com.adveil.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.adveil.app.R
import com.adveil.app.data.AppConstants
import com.adveil.app.data.AppFilterMode
import com.adveil.app.data.AppPreferences
import com.adveil.app.databinding.ActivityAppFilterBinding
import com.adveil.app.service.AdVeilAccessibilityService
import java.util.Locale

class AppFilterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAppFilterBinding
    private lateinit var prefs: AppPreferences
    private lateinit var adapter: AppFilterAdapter

    private data class InstalledApp(
        val packageName: String,
        val label: String,
        val icon: Drawable?
    )

    private var installedApps: List<InstalledApp> = emptyList()
    private var searchQuery: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAppFilterBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.setup(this, binding.appFilterRoot)

        prefs = AppPreferences.from(this)

        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = AppFilterAdapter { pkg, active ->
            prefs.setAppActive(pkg, active)
            AdVeilAccessibilityService.notifyPreferencesChanged()
            refreshList()
        }
        binding.rvApps.layoutManager = LinearLayoutManager(this)
        binding.rvApps.adapter = adapter

        val initialButtonId = when (prefs.appFilterMode) {
            AppFilterMode.ALL_EXCEPT_EXCLUDED -> R.id.btnModeAll
            AppFilterMode.ONLY_ALLOWLISTED -> R.id.btnModeAllowlist
        }
        binding.toggleFilterMode.check(initialButtonId)
        updateModeHint()

        binding.toggleFilterMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val newMode = when (checkedId) {
                R.id.btnModeAllowlist -> AppFilterMode.ONLY_ALLOWLISTED
                else -> AppFilterMode.ALL_EXCEPT_EXCLUDED
            }
            if (prefs.appFilterMode != newMode) {
                prefs.appFilterMode = newMode
                AdVeilAccessibilityService.notifyPreferencesChanged()
                updateModeHint()
                refreshList()
            }
        }

        binding.etSearchApps.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString().orEmpty().trim().lowercase(Locale.ROOT)
                refreshList()
            }
        })

        installedApps = loadLaunchableApps()
        refreshList()
    }

    private fun updateModeHint() {
        binding.tvModeHint.setText(
            when (prefs.appFilterMode) {
                AppFilterMode.ALL_EXCEPT_EXCLUDED -> R.string.filter_mode_all_hint
                AppFilterMode.ONLY_ALLOWLISTED -> R.string.filter_mode_only_selected_hint
            }
        )
    }

    private fun refreshList() {
        val filtered = installedApps
            .filter { app ->
                searchQuery.isEmpty() ||
                    app.label.lowercase(Locale.ROOT).contains(searchQuery) ||
                    app.packageName.lowercase(Locale.ROOT).contains(searchQuery)
            }
            .map { app ->
                AppFilterItem(
                    packageName = app.packageName,
                    label = app.label,
                    icon = app.icon,
                    isActive = prefs.isAppActiveInFilter(app.packageName)
                )
            }

        adapter.submitList(filtered)
        binding.tvEmptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadLaunchableApps(): List<InstalledApp> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Throwable) {
            emptyList()
        }

        val seenPackages = HashSet<String>()
        val result = ArrayList<InstalledApp>()

        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == AppConstants.ADVEIL_PACKAGE) continue
            if (pkg in AppConstants.PROTECTED_SYSTEM_PACKAGES) continue
            if (!seenPackages.add(pkg)) continue

            val label = try {
                info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
            } catch (_: Throwable) {
                pkg
            }
            val icon = try {
                info.loadIcon(pm)
            } catch (_: Throwable) {
                null
            }
            result.add(InstalledApp(pkg, label, icon))
        }

        return result.sortedBy { it.label.lowercase(Locale.ROOT) }
    }
}
