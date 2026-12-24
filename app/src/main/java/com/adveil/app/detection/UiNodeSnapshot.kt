package com.adveil.app.detection

/**
 * Immutable screen-coordinate bounding box for an inspected accessibility node.
 */
data class NodeBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int
        get() = (right.toLong() - left.toLong()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    val height: Int
        get() = (bottom.toLong() - top.toLong()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    val centerX: Float
        get() = (left.toLong() + right.toLong()) / 2f

    val centerY: Float
        get() = (top.toLong() + bottom.toLong()) / 2f

    val isValid: Boolean
        get() = right > left && bottom > top
}

/**
 * Pure-Kotlin immutable snapshot of an Android AccessibilityNodeInfo.
 */
data class UiNodeSnapshot(
    val nodeId: Int = 0,
    val text: String? = null,
    val contentDescription: String? = null,
    val viewIdResourceName: String? = null,
    val className: String? = null,
    val packageName: String? = null,
    val bounds: NodeBounds = NodeBounds(0, 0, 0, 0),
    val isClickable: Boolean = false,
    val isEnabled: Boolean = true,
    val isVisibleToUser: Boolean = true
)

/**
 * Category of a detected ad dismissal control, ordered by tie-breaking preference.
 */
enum class CloseKind {
    CLOSE,
    SKIP,
    FORWARD,
    HEURISTIC_CORNER
}

/**
 * Scored dismissal candidate returned by [AdNodeAnalyzer].
 */
data class CloseCandidate(
    val node: UiNodeSnapshot,
    val score: Int,
    val kind: CloseKind,
    val reason: String
)

/**
 * Result of analyzing a flattened accessibility node tree for an active ad window.
 */
data class AdAnalysisResult(
    val hasActiveCountdown: Boolean = false,
    val remainingSeconds: Int? = null,
    val rewardGranted: Boolean = false,
    val resumeDialogButton: UiNodeSnapshot? = null,
    val bestCloseCandidate: CloseCandidate? = null,
    val hasFullscreenWebView: Boolean = false
)
