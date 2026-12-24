package com.adveil.app.runtime

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import com.adveil.app.automation.AdActionExecutor
import com.adveil.app.detection.NodeBounds
import com.adveil.app.detection.UiNodeSnapshot
import com.adveil.app.overlay.BlackoutOverlayManager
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
class AdActionExecutorTest {

    private lateinit var overlayManager: BlackoutOverlayManager

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        overlayManager = BlackoutOverlayManager(context, handler = Handler(Looper.getMainLooper()))
    }

    @Test
    fun clickNodePrefersDirectActionClickWithoutDispatchingGesture() {
        var gestureCount = 0
        var performedClick = false
        val fakeNode = object : AccessibilityNodeInfo() {
            override fun isClickable(): Boolean = true
            override fun isEnabled(): Boolean = true
            override fun performAction(action: Int): Boolean {
                if (action == ACTION_CLICK) {
                    performedClick = true
                    return true
                }
                return false
            }
        }

        val executor = AdActionExecutor(
            dispatchGestureFn = {
                gestureCount++
                true
            },
            performGlobalActionFn = { true },
            overlayManager = overlayManager
        )

        val target = UiNodeSnapshot(
            nodeId = 7,
            bounds = NodeBounds(950, 40, 1040, 130),
            isClickable = true
        )
        val result = executor.clickNode(target, { if (it == 7) fakeNode else null }, 1080, 2400)
        assertTrue(result)
        assertTrue(performedClick)
        assertEquals(0, gestureCount)
    }

    @Test
    fun clickNodeFallsBackToGestureTapWhenLiveNodeUnavailable() {
        var capturedGesture: GestureDescription? = null
        val executor = AdActionExecutor(
            dispatchGestureFn = {
                capturedGesture = it
                true
            },
            performGlobalActionFn = { true },
            overlayManager = overlayManager
        )

        val target = UiNodeSnapshot(
            nodeId = 99,
            bounds = NodeBounds(960, 50, 1040, 130),
            isClickable = true
        )
        val result = executor.clickNode(target, { null }, 1080, 2400)
        assertTrue(result)
        assertTrue(capturedGesture != null)
        assertEquals(1, capturedGesture!!.strokeCount)
    }

    @Test
    fun performBackDelegatesToGlobalActionBack() {
        var lastAction = -1
        val executor = AdActionExecutor(
            dispatchGestureFn = { false },
            performGlobalActionFn = {
                lastAction = it
                true
            },
            overlayManager = overlayManager
        )

        assertTrue(executor.performBack())
        assertEquals(AccessibilityService.GLOBAL_ACTION_BACK, lastAction)
    }

    @Test
    fun tapCoordinatesRejectsNonFiniteAndClampsOutOfRange() {
        var gestureCount = 0
        val executor = AdActionExecutor(
            dispatchGestureFn = {
                gestureCount++
                true
            },
            performGlobalActionFn = { true },
            overlayManager = overlayManager
        )

        assertFalse(executor.tapCoordinates(Float.NaN, 100f, 1080, 2400))
        assertFalse(executor.tapCoordinates(100f, Float.POSITIVE_INFINITY, 1080, 2400))
        assertFalse(executor.tapCoordinates(100f, 100f, 0, 2400))
        assertEquals(0, gestureCount)

        assertEquals(1f, AdActionExecutor.clampCoordinate(-50f, 1080))
        assertEquals(1079f, AdActionExecutor.clampCoordinate(5000f, 1080))
    }
}
