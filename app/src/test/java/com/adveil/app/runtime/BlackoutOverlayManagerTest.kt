package com.adveil.app.runtime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.adveil.app.R
import com.adveil.app.overlay.BlackoutOverlayManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BlackoutOverlayManagerTest {

    private lateinit var context: Context
    private lateinit var overlayManager: BlackoutOverlayManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        overlayManager = BlackoutOverlayManager(
            context = context,
            handler = Handler(Looper.getMainLooper())
        )
    }

    @Test
    fun layoutParamsUseAccessibilityOverlayWithoutStealingFocus() {
        val params = overlayManager.createLayoutParams()
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, params.type)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)
        assertEquals(0, params.fitInsetsTypes)
        assertEquals(
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS,
            params.layoutInDisplayCutoutMode
        )
    }

    @Test
    fun showUpdateEscapeAndHideLifecycleWorksCleanly() {
        var escaped = false
        val shown = overlayManager.show("Playing ad in background.", 0) {
            escaped = true
        }
        assertTrue(shown)
        assertTrue(overlayManager.isShowing)

        // Idempotent second show updates instead of crashing
        assertTrue(overlayManager.show("Ad countdown: 12s", 18) {})

        // Temporary touch passthrough toggles FLAG_NOT_TOUCHABLE and restores automatically
        var ranInsidePassthrough = false
        overlayManager.withTemporaryTouchPassthrough(150L) {
            ranInsidePassthrough = true
            assertTrue(overlayManager.isTouchPassthroughActive())
        }
        assertTrue(ranInsidePassthrough)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200L))
        assertFalse(overlayManager.isTouchPassthroughActive())

        // Verify escape button text and formatting helper
        assertEquals("0:18", BlackoutOverlayManager.formatElapsed(18))
        assertEquals("1:05", BlackoutOverlayManager.formatElapsed(65))

        overlayManager.hide()
        assertFalse(overlayManager.isShowing)
        assertFalse(escaped)
    }

    @Test
    fun inflatedOverlayContainsExactTitleAndShowAdButton() {
        val view = android.view.LayoutInflater.from(context).inflate(R.layout.overlay_blackout, null)
        val title = view.findViewById<TextView>(R.id.tvOverlayTitle)
        val subtitle = view.findViewById<TextView>(R.id.tvOverlaySubtitle)
        val button = view.findViewById<Button>(R.id.btnShowAd)

        assertNotNull(title)
        assertNotNull(subtitle)
        assertNotNull(button)
        assertEquals("Playing ad in background.", title.text.toString())
        assertEquals("Show Ad", button.text.toString())
    }
}
