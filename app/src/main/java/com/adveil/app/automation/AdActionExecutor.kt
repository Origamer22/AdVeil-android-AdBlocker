package com.adveil.app.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.adveil.app.detection.UiNodeSnapshot
import com.adveil.app.overlay.BlackoutOverlayManager

/**
 * Executes ad dismissal and recovery actions on behalf of [com.adveil.app.service.AdVeilAccessibilityService].
 *
 * Strategy:
 * 1. Prefer [AccessibilityNodeInfo.ACTION_CLICK] directly on the node or up to 3 clickable parents
 *    (operates straight through the blackout overlay without toggling window flags).
 * 2. Fall back to a clamped synthetic tap via [AccessibilityService.dispatchGesture] wrapped inside
 *    [BlackoutOverlayManager.withTemporaryTouchPassthrough] so the screen remains pure black.
 * 3. Support [AccessibilityService.GLOBAL_ACTION_BACK] for redirect recovery & canvas fallback.
 */
class AdActionExecutor(
    private val dispatchGestureFn: (GestureDescription) -> Boolean,
    private val performGlobalActionFn: (Int) -> Boolean,
    private val overlayManager: BlackoutOverlayManager
) {
    constructor(
        service: AccessibilityService,
        overlayManager: BlackoutOverlayManager
    ) : this(
        dispatchGestureFn = { gesture ->
            try {
                service.dispatchGesture(gesture, null, null)
            } catch (_: Throwable) {
                false
            }
        },
        performGlobalActionFn = { action ->
            try {
                service.performGlobalAction(action)
            } catch (_: Throwable) {
                false
            }
        },
        overlayManager = overlayManager
    )

    fun clickNode(
        target: UiNodeSnapshot,
        nodeLookup: (Int) -> AccessibilityNodeInfo?,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        val liveNode = nodeLookup(target.nodeId)
        if (liveNode != null && tryAccessibilityClick(liveNode)) {
            return true
        }

        if (target.bounds.isValid) {
            return tapCoordinates(
                rawX = target.bounds.centerX,
                rawY = target.bounds.centerY,
                screenWidth = screenWidth,
                screenHeight = screenHeight
            )
        }
        return false
    }

    fun tapCoordinates(
        rawX: Float,
        rawY: Float,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        if (!rawX.isFinite() || !rawY.isFinite()) return false

        val clampedX = clampCoordinate(rawX, screenWidth)
        val clampedY = clampCoordinate(rawY, screenHeight)

        val gesture = buildTapGesture(clampedX, clampedY) ?: return false
        var dispatched = false
        overlayManager.withTemporaryTouchPassthrough(BlackoutOverlayManager.DEFAULT_PASSTHROUGH_MS) {
            dispatched = dispatchGestureFn(gesture)
        }
        return dispatched
    }

    fun performBack(): Boolean {
        return performGlobalActionFn(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    private fun tryAccessibilityClick(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.isEnabled) {
            val clicked = try {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } catch (_: Throwable) {
                false
            }
            if (clicked) return true
        }

        // Walk up to MAX_PARENT_CLIMB clickable parents
        var current: AccessibilityNodeInfo? = null
        val ownedParents = ArrayList<AccessibilityNodeInfo>(MAX_PARENT_CLIMB)
        try {
            current = try {
                node.parent
            } catch (_: Throwable) {
                null
            }

            var depth = 0
            while (current != null && depth < MAX_PARENT_CLIMB) {
                ownedParents.add(current)
                if (current.isClickable && current.isEnabled) {
                    val clicked = try {
                        current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } catch (_: Throwable) {
                        false
                    }
                    if (clicked) return true
                }
                current = try {
                    current.parent
                } catch (_: Throwable) {
                    null
                }
                depth++
            }
        } finally {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                for (parent in ownedParents) {
                    @Suppress("DEPRECATION")
                    try {
                        parent.recycle()
                    } catch (_: Throwable) {
                        // Ignore
                    }
                }
            }
        }
        return false
    }

    private fun buildTapGesture(x: Float, y: Float): GestureDescription? {
        return try {
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION_MS)
            GestureDescription.Builder().addStroke(stroke).build()
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val MAX_PARENT_CLIMB = 3
        const val TAP_DURATION_MS = 60L

        fun clampCoordinate(raw: Float, maxBound: Int): Float {
            val upper = (maxBound - 1).coerceAtLeast(1).toFloat()
            return raw.coerceIn(1f, upper)
        }
    }
}
