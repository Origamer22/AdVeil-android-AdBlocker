package com.adveil.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

enum class ServiceStatus {
    ACTIVE,
    PAUSED,
    SERVICE_DISABLED,
    SERVICE_DISCONNECTED
}

/**
 * Helper for inspecting AdVeil's Accessibility Service state and launching Android's
 * Accessibility Settings or App Info (for Android 13–15 Restricted Settings).
 */
object AccessibilityStatusHelper {

    fun isServiceEnabledInSettings(context: Context): Boolean {
        val resolver = context.contentResolver ?: return false
        val accessibilityEnabled = try {
            Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
        } catch (_: Throwable) {
            0
        }
        if (accessibilityEnabled != 1) return false

        val enabledServices = try {
            Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (_: Throwable) {
            null
        } ?: return false

        val expectedComponent = ComponentName(context, AdVeilAccessibilityService::class.java)
        val fullFlat = expectedComponent.flattenToString()
        val shortFlat = expectedComponent.flattenToShortString()

        return enabledServices.split(':')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .any { entry ->
                entry.equals(fullFlat, ignoreCase = true) ||
                    entry.equals(shortFlat, ignoreCase = true) ||
                    ComponentName.unflattenFromString(entry) == expectedComponent
            }
    }

    fun isServiceConnected(): Boolean = AdVeilAccessibilityService.isConnected

    fun getStatus(context: Context, isMasterEnabled: Boolean): ServiceStatus {
        val connected = isServiceConnected()
        if (connected) {
            return if (isMasterEnabled) ServiceStatus.ACTIVE else ServiceStatus.PAUSED
        }
        return if (isServiceEnabledInSettings(context)) {
            ServiceStatus.SERVICE_DISCONNECTED
        } else {
            ServiceStatus.SERVICE_DISABLED
        }
    }

    fun openAccessibilitySettings(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun openAppDetailsSettings(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
