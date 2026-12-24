package com.adveil.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.adveil.app.detection.NodeBounds
import com.adveil.app.detection.UiNodeSnapshot

/**
 * Traverses the highest-layer TYPE_APPLICATION window through AdVeil's own
 * TYPE_ACCESSIBILITY_OVERLAY and maps live AccessibilityNodeInfo trees into
 * pure-Kotlin [UiNodeSnapshot] lists with strict depth and node caps.
 */
class AccessibilityNodeMapper {

    class TraversalHandle(
        val snapshots: List<UiNodeSnapshot>,
        private val nodeById: Map<Int, AccessibilityNodeInfo>,
        val activePackageName: String?,
        val screenWidth: Int,
        val screenHeight: Int
    ) : AutoCloseable {

        fun findNode(nodeId: Int): AccessibilityNodeInfo? = nodeById[nodeId]

        override fun close() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                for (node in nodeById.values) {
                    @Suppress("DEPRECATION")
                    try {
                        node.recycle()
                    } catch (_: Throwable) {
                        // Ignore already-recycled nodes
                    }
                }
            }
        }
    }

    fun captureActiveApplicationWindow(service: AccessibilityService): TraversalHandle {
        val (screenWidth, screenHeight) = getScreenDimensions(service)
        val rootNode = selectApplicationRootNode(service)
            ?: return TraversalHandle(
                snapshots = emptyList(),
                nodeById = emptyMap(),
                activePackageName = null,
                screenWidth = screenWidth,
                screenHeight = screenHeight
            )

        val snapshots = ArrayList<UiNodeSnapshot>(64)
        val nodeById = HashMap<Int, AccessibilityNodeInfo>(64)
        val activePkg = rootNode.packageName?.toString()
        var nextId = 1

        fun traverse(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH || snapshots.size >= MAX_NODES) {
                recycleNodeIfNeeded(node)
                return
            }

            val id = nextId++
            val rect = Rect()
            try {
                node.getBoundsInScreen(rect)
            } catch (_: Throwable) {
                rect.set(0, 0, 0, 0)
            }

            val snapshot = UiNodeSnapshot(
                nodeId = id,
                text = node.text?.toString(),
                contentDescription = node.contentDescription?.toString(),
                viewIdResourceName = node.viewIdResourceName,
                className = node.className?.toString(),
                packageName = node.packageName?.toString(),
                bounds = NodeBounds(rect.left, rect.top, rect.right, rect.bottom),
                isClickable = node.isClickable,
                isEnabled = node.isEnabled,
                isVisibleToUser = node.isVisibleToUser
            )

            snapshots.add(snapshot)
            nodeById[id] = node

            val childCount = try {
                node.childCount
            } catch (_: Throwable) {
                0
            }

            for (i in 0 until childCount) {
                if (snapshots.size >= MAX_NODES) break
                val child = try {
                    node.getChild(i)
                } catch (_: Throwable) {
                    null
                } ?: continue
                traverse(child, depth + 1)
            }
        }

        traverse(rootNode, 0)

        return TraversalHandle(
            snapshots = snapshots,
            nodeById = nodeById,
            activePackageName = activePkg,
            screenWidth = screenWidth,
            screenHeight = screenHeight
        )
    }

    private fun selectApplicationRootNode(service: AccessibilityService): AccessibilityNodeInfo? {
        val windows: List<AccessibilityWindowInfo> = try {
            service.windows ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }

        var bestLayer = Int.MIN_VALUE
        var bestRoot: AccessibilityNodeInfo? = null

        for (window in windows) {
            try {
                // Skip TYPE_ACCESSIBILITY_OVERLAY (our blackout), TYPE_SYSTEM, TYPE_INPUT_METHOD
                if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                    continue
                }
                val layer = window.layer
                val root = try {
                    window.root
                } catch (_: Throwable) {
                    null
                } ?: continue

                if (bestRoot == null || layer >= bestLayer) {
                    bestRoot?.let { recycleNodeIfNeeded(it) }
                    bestRoot = root
                    bestLayer = layer
                } else {
                    recycleNodeIfNeeded(root)
                }
            } finally {
                recycleWindowIfNeeded(window)
            }
        }

        if (bestRoot != null) {
            return bestRoot
        }

        return try {
            service.rootInActiveWindow
        } catch (_: Throwable) {
            null
        }
    }

    fun getScreenDimensions(context: Context): Pair<Int, Int> {
        return try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.currentWindowMetrics.bounds
                if (bounds.width() > 0 && bounds.height() > 0) {
                    return bounds.width() to bounds.height()
                }
            }
            val dm = context.resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        } catch (_: Throwable) {
            1080 to 2400
        }
    }

    fun extractClickedLabels(event: AccessibilityEvent): Pair<String?, String?> {
        val eventText = event.text
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.joinToString(" ")
            ?.takeIf { it.isNotEmpty() }
        val eventCd = event.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }

        if (eventText != null || eventCd != null) {
            return eventText to eventCd
        }

        val source = try {
            event.source
        } catch (_: Throwable) {
            null
        } ?: return null to null

        try {
            val srcText = source.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val srcCd = source.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            if (srcText != null || srcCd != null) {
                return srcText to srcCd
            }

            // Inspect up to 4 immediate children (for container buttons holding a TextView)
            val count = source.childCount.coerceAtMost(4)
            for (i in 0 until count) {
                val child = try {
                    source.getChild(i)
                } catch (_: Throwable) {
                    null
                } ?: continue
                try {
                    val cText = child.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    val cCd = child.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    if (cText != null || cCd != null) {
                        return cText to cCd
                    }
                } finally {
                    recycleNodeIfNeeded(child)
                }
            }
            return null to null
        } finally {
            recycleNodeIfNeeded(source)
        }
    }

    private fun recycleNodeIfNeeded(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            try {
                node.recycle()
            } catch (_: Throwable) {
                // Ignore
            }
        }
    }

    private fun recycleWindowIfNeeded(window: AccessibilityWindowInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            try {
                window.recycle()
            } catch (_: Throwable) {
                // Ignore
            }
        }
    }

    companion object {
        const val MAX_DEPTH = 30
        const val MAX_NODES = 400
    }
}
