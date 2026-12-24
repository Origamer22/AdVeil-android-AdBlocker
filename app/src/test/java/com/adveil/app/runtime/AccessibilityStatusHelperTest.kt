package com.adveil.app.runtime

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.adveil.app.service.AccessibilityStatusHelper
import com.adveil.app.service.AdVeilAccessibilityService
import com.adveil.app.service.ServiceStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AccessibilityStatusHelperTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AdVeilAccessibilityService.isConnected = false
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ""
        )
    }

    @After
    fun tearDown() {
        AdVeilAccessibilityService.isConnected = false
    }

    @Test
    fun detectsDisabledDisconnectedActiveAndPausedStates() {
        assertEquals(ServiceStatus.SERVICE_DISABLED, AccessibilityStatusHelper.getStatus(context, true))

        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "com.adveil.app/.service.AdVeilAccessibilityService"
        )
        assertTrue(AccessibilityStatusHelper.isServiceEnabledInSettings(context))
        assertEquals(ServiceStatus.SERVICE_DISCONNECTED, AccessibilityStatusHelper.getStatus(context, true))

        AdVeilAccessibilityService.isConnected = true
        assertEquals(ServiceStatus.ACTIVE, AccessibilityStatusHelper.getStatus(context, true))
        assertEquals(ServiceStatus.PAUSED, AccessibilityStatusHelper.getStatus(context, false))
    }

    @Test
    fun detectsFullComponentNameAndRejectsOtherServices() {
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "com.other.app/.OtherService"
        )
        assertFalse(AccessibilityStatusHelper.isServiceEnabledInSettings(context))

        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "com.other.app/.OtherService:com.adveil.app/com.adveil.app.service.AdVeilAccessibilityService"
        )
        assertTrue(AccessibilityStatusHelper.isServiceEnabledInSettings(context))
    }

    @Test
    fun transientDialogClassifierDetectsOverlayAndAlertDialogButNotActivities() {
        assertTrue(AdVeilAccessibilityService.isTransientOverlayOrDialogClass("android.widget.FrameLayout"))
        assertTrue(AdVeilAccessibilityService.isTransientOverlayOrDialogClass("androidx.appcompat.app.AlertDialog"))
        assertFalse(AdVeilAccessibilityService.isTransientOverlayOrDialogClass("com.adveil.app.ui.SimulatedAdActivity"))
        assertFalse(AdVeilAccessibilityService.isTransientOverlayOrDialogClass("com.adveil.app.ui.SimulatedAdPlayerActivity"))
    }
}
