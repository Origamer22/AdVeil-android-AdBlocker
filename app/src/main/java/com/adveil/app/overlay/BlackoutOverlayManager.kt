package com.adveil.app.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import com.adveil.app.R
import java.util.Locale

/**
 * Manages the full-screen pure-black (#000000) TYPE_ACCESSIBILITY_OVERLAY window displayed
 * while an ad plays in the background. Keeps underlying ad Activity focused (FLAG_NOT_FOCUSABLE)
 * so video playback and reward timers never pause, while supporting brief touch passthrough
 * during synthetic gesture taps without ever revealing the ad visually.
 */
class BlackoutOverlayManager(
    private val context: Context,
    private val windowManager: WindowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager,
    private val handler: Handler = Handler(Looper.getMainLooper())
) {
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var subtitleView: TextView? = null
    private var touchPassthroughActive: Boolean = false
    private var restoreTouchableRunnable: Runnable? = null

    val isShowing: Boolean
        get() = overlayView != null

    fun isTouchPassthroughActive(): Boolean = touchPassthroughActive

    fun show(statusText: String, elapsedSec: Int, onShowAdClicked: () -> Unit): Boolean {
        if (overlayView != null) {
            update(statusText, elapsedSec)
            return true
        }

        val view = try {
            LayoutInflater.from(context).inflate(R.layout.overlay_blackout, null)
        } catch (_: Throwable) {
            return false
        }

        val titleView = view.findViewById<TextView>(R.id.tvOverlayTitle)
        titleView?.text = context.getString(R.string.overlay_title)

        val subView = view.findViewById<TextView>(R.id.tvOverlaySubtitle)
        val showAdButton = view.findViewById<Button>(R.id.btnShowAd)
        showAdButton?.setOnClickListener {
            onShowAdClicked()
        }

        val params = createLayoutParams()
        val added = try {
            windowManager.addView(view, params)
            true
        } catch (_: Throwable) {
            false
        }

        if (!added) {
            return false
        }

        overlayView = view
        layoutParams = params
        subtitleView = subView
        touchPassthroughActive = false
        update(statusText, elapsedSec)
        return true
    }

    fun update(statusText: String, elapsedSec: Int) {
        val subView = subtitleView ?: return
        val formattedTime = formatElapsed(elapsedSec.coerceAtLeast(0))
        val title = context.getString(R.string.overlay_title)
        val phaseLabel = if (statusText.isBlank() || statusText == title) {
            context.getString(R.string.overlay_phase_waiting)
        } else {
            statusText
        }
        subView.text = context.getString(R.string.overlay_status_format, formattedTime, phaseLabel)
    }

    fun hide() {
        cancelPassthroughRestore()
        touchPassthroughActive = false

        val view = overlayView ?: return
        overlayView = null
        layoutParams = null
        subtitleView = null

        try {
            windowManager.removeViewImmediate(view)
        } catch (_: Throwable) {
            try {
                windowManager.removeView(view)
            } catch (_: Throwable) {
                // Already detached or window token gone
            }
        }
    }

    /**
     * Temporarily sets FLAG_NOT_TOUCHABLE while keeping the overlay visually opaque black so a
     * synthetic AccessibilityService gesture tap can reach the underlying ad view.
     */
    fun withTemporaryTouchPassthrough(durationMs: Long = DEFAULT_PASSTHROUGH_MS, action: () -> Unit) {
        val clampedDuration = durationMs.coerceIn(MIN_PASSTHROUGH_MS, MAX_PASSTHROUGH_MS)
        val enabledPassthrough = setTouchPassthrough(true)
        try {
            action()
        } finally {
            if (enabledPassthrough) {
                cancelPassthroughRestore()
                val restoreTask = Runnable {
                    restoreTouchableRunnable = null
                    setTouchPassthrough(false)
                }
                restoreTouchableRunnable = restoreTask
                handler.postDelayed(restoreTask, clampedDuration)
            }
        }
    }

    internal fun setTouchPassthrough(enabled: Boolean): Boolean {
        val view = overlayView ?: return false
        val params = layoutParams ?: return false
        val newFlags = if (enabled) {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        if (newFlags == params.flags && touchPassthroughActive == enabled) {
            return true
        }
        params.flags = newFlags
        return try {
            windowManager.updateViewLayout(view, params)
            touchPassthroughActive = enabled
            true
        } catch (_: Throwable) {
            false
        }
    }

    internal fun createLayoutParams(): WindowManager.LayoutParams {
        @Suppress("DEPRECATION")
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun cancelPassthroughRestore() {
        restoreTouchableRunnable?.let { handler.removeCallbacks(it) }
        restoreTouchableRunnable = null
    }

    companion object {
        const val MIN_PASSTHROUGH_MS = 50L
        const val DEFAULT_PASSTHROUGH_MS = 180L
        const val MAX_PASSTHROUGH_MS = 250L

        fun formatElapsed(elapsedSec: Int): String {
            val safe = elapsedSec.coerceAtLeast(0)
            val minutes = safe / 60
            val seconds = safe % 60
            return String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}
