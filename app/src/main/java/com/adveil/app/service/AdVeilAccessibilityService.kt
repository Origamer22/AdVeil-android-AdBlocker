package com.adveil.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.adveil.app.audio.AudioMuteController
import com.adveil.app.automation.AdActionExecutor
import com.adveil.app.data.AppConstants
import com.adveil.app.data.AppPreferences
import com.adveil.app.detection.AdNodeAnalyzer
import com.adveil.app.detection.AdSignatureDatabase
import com.adveil.app.overlay.BlackoutOverlayManager
import com.adveil.app.session.AdSessionCommand
import com.adveil.app.session.AdSessionEvent
import com.adveil.app.session.AdSessionState
import com.adveil.app.session.AdSessionStateMachine
import java.lang.ref.WeakReference

/**
 * Core Android AccessibilityService driving AdVeil's background ad hiding, muting, and
 * automated multi-stage dismissal.
 *
 * Guarantees:
 * - Zero background polling while [AdSessionState.IDLE]; 750ms ticker runs ONLY while active.
 * - Guaranteed overlay dismissal and media audio restoration on [onInterrupt], [onUnbind],
 *   and [onDestroy].
 * - Immediate propagation of Companion UI preference changes via [notifyPreferencesChanged].
 */
class AdVeilAccessibilityService : AccessibilityService() {

    private lateinit var preferences: AppPreferences
    private lateinit var overlayManager: BlackoutOverlayManager
    private lateinit var audioMuteController: AudioMuteController
    private lateinit var actionExecutor: AdActionExecutor

    private val nodeMapper = AccessibilityNodeMapper()
    private val nodeAnalyzer = AdNodeAnalyzer()
    private lateinit var stateMachine: AdSessionStateMachine

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastContentScanMs: Long = 0L
    private var tickerRunning: Boolean = false
    private var currentActiveClassName: String? = null
    private var currentActivePackageName: String? = null

    private val tickerRunnable = object : Runnable {
        override fun run() {
            if (!tickerRunning) return
            val now = nowMs()
            val tickCommands = stateMachine.onEvent(AdSessionEvent.Tick(now))
            executeCommands(tickCommands, null, 0, 0)

            val state = stateMachine.currentState
            if (state == AdSessionState.AD_PLAYING || state == AdSessionState.CLOSING_AD) {
                scanActiveWindow(now)
                if (stateMachine.currentState == AdSessionState.AD_PLAYING ||
                    stateMachine.currentState == AdSessionState.CLOSING_AD
                ) {
                    mainHandler.postDelayed(this, ACTIVE_TICK_INTERVAL_MS)
                } else {
                    tickerRunning = false
                }
            } else {
                tickerRunning = false
            }
        }
    }

    private val armedExpiryRunnable = Runnable {
        if (::stateMachine.isInitialized && stateMachine.currentState == AdSessionState.ARMED) {
            val cmds = stateMachine.onEvent(AdSessionEvent.Tick(nowMs()))
            executeCommands(cmds, null, 0, 0)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        preferences = AppPreferences.from(this)
        overlayManager = BlackoutOverlayManager(this, handler = mainHandler)
        audioMuteController = AudioMuteController.from(this)
        actionExecutor = AdActionExecutor(this, overlayManager)
        stateMachine = AdSessionStateMachine { preferences.getAutomationConfig() }

        activeInstance = WeakReference(this)
        isConnected = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::stateMachine.isInitialized) return
        val now = nowMs()

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> handleViewClicked(event, now)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> handleWindowStateChanged(event, now)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> handleWindowContentChanged(now)
        }
    }

    override fun onInterrupt() {
        teardownActiveSession()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardownActiveSession()
        markDisconnected()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardownActiveSession()
        markDisconnected()
        super.onDestroy()
    }

    internal fun onPreferencesChanged() {
        mainHandler.post {
            if (!::stateMachine.isInitialized) return@post
            val now = nowMs()
            val enabled = preferences.isEnabled
            val masterCmds = stateMachine.onEvent(AdSessionEvent.MasterToggleChanged(enabled, now))
            executeCommands(masterCmds, null, 0, 0)

            val hostPkg = stateMachine.currentHostPackage ?: currentActivePackageName
            if (hostPkg != null && stateMachine.currentState != AdSessionState.IDLE) {
                val allowed = preferences.shouldMonitorPackage(hostPkg, stateMachine.currentAdActivityClass)
                val filterCmds = stateMachine.onEvent(AdSessionEvent.AppFilterChanged(allowed, now))
                executeCommands(filterCmds, null, 0, 0)
            }
            syncScheduling()
        }
    }

    private fun handleViewClicked(event: AccessibilityEvent, now: Long) {
        val config = preferences.getAutomationConfig()
        if (!config.isEnabled || !config.detectWatchAdClicks) return

        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (AdSignatureDatabase.isProtectedSystemPackage(pkg)) return

        val isAllowed = preferences.shouldMonitorPackage(pkg, currentActiveClassName)
        if (!isAllowed) return

        val (text, cd) = nodeMapper.extractClickedLabels(event)
        if (!AdSignatureDatabase.isWatchAdTriggerText(text, cd, config.customTriggerKeywords)) {
            return
        }

        val cmds = stateMachine.onEvent(
            AdSessionEvent.WatchAdClicked(
                packageName = pkg,
                isAppAllowed = true,
                nowMs = now
            )
        )
        executeCommands(cmds, null, 0, 0)
        syncScheduling()
    }

    private fun handleWindowStateChanged(event: AccessibilityEvent, now: Long) {
        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        val cls = event.className?.toString()?.takeIf { it.isNotBlank() }

        // Ignore our own blackout overlay window or non-activity views inside AdVeil
        if (pkg == AppConstants.ADVEIL_PACKAGE && isTransientOverlayOrDialogClass(cls)) {
            return
        }

        // Ignore transient in-app dialogs/popups while an ad session is active (e.g., "Lose reward?" dialog),
        // and scan the active window immediately so the dialog guard can handle it.
        if ((stateMachine.currentState == AdSessionState.AD_PLAYING ||
                stateMachine.currentState == AdSessionState.CLOSING_AD) &&
            isTransientOverlayOrDialogClass(cls)
        ) {
            scanActiveWindow(now)
            return
        }

        currentActivePackageName = pkg
        currentActiveClassName = cls

        val isKnownAd = AdSignatureDatabase.isKnownAdWindow(pkg, cls)
        val isRedirect = AdSignatureDatabase.isRedirectPackage(pkg)
        val isLauncher = AdSignatureDatabase.isLauncherPackage(pkg)
        val isSystemExcluded = AdSignatureDatabase.isProtectedSystemPackage(pkg)
        val isAllowed = preferences.shouldMonitorPackage(pkg, cls)

        val cmds = stateMachine.onEvent(
            AdSessionEvent.WindowStateChanged(
                packageName = pkg,
                className = cls,
                isKnownAd = isKnownAd,
                isRedirectTarget = isRedirect,
                isSystemExcluded = isSystemExcluded,
                isLauncher = isLauncher,
                isAppAllowed = isAllowed,
                nowMs = now
            )
        )
        executeCommands(cmds, null, 0, 0)
        syncScheduling()

        if (stateMachine.currentState == AdSessionState.AD_PLAYING ||
            stateMachine.currentState == AdSessionState.CLOSING_AD ||
            stateMachine.currentState == AdSessionState.ARMED
        ) {
            scanActiveWindow(now)
        }
    }

    private fun handleWindowContentChanged(now: Long) {
        val state = stateMachine.currentState
        if (state == AdSessionState.IDLE) return
        if (now - lastContentScanMs < CONTENT_SCAN_DEBOUNCE_MS) return
        scanActiveWindow(now)
    }

    private fun scanActiveWindow(now: Long) {
        lastContentScanMs = now
        val handle = nodeMapper.captureActiveApplicationWindow(this)
        handle.use {
            val analysis = nodeAnalyzer.analyze(
                nodes = it.snapshots,
                screenWidth = it.screenWidth,
                screenHeight = it.screenHeight
            )
            val cmds = stateMachine.onEvent(
                AdSessionEvent.UiSnapshotAnalyzed(
                    analysis = analysis,
                    screenWidth = it.screenWidth,
                    screenHeight = it.screenHeight,
                    nowMs = now
                )
            )
            executeCommands(cmds, it, it.screenWidth, it.screenHeight)
        }
        syncScheduling()
    }

    private fun executeCommands(
        commands: List<AdSessionCommand>,
        traversalHandle: AccessibilityNodeMapper.TraversalHandle?,
        screenWidth: Int,
        screenHeight: Int
    ) {
        if (commands.isEmpty()) return

        for (cmd in commands) {
            when (cmd) {
                is AdSessionCommand.MuteAudio -> {
                    audioMuteController.muteIfNeeded()
                }
                is AdSessionCommand.RestoreAudio -> {
                    audioMuteController.restoreIfNeeded()
                }
                is AdSessionCommand.ShowOverlay -> {
                    overlayManager.show(
                        statusText = cmd.statusText,
                        elapsedSec = cmd.elapsedSec,
                        onShowAdClicked = { handleUserEscapeClicked() }
                    )
                }
                is AdSessionCommand.UpdateOverlay -> {
                    overlayManager.update(cmd.statusText, cmd.elapsedSec)
                }
                is AdSessionCommand.HideOverlay -> {
                    overlayManager.hide()
                }
                is AdSessionCommand.ClickNode -> {
                    val (w, h) = resolveScreenSize(screenWidth, screenHeight)
                    actionExecutor.clickNode(
                        target = cmd.node,
                        nodeLookup = { id -> traversalHandle?.findNode(id) },
                        screenWidth = w,
                        screenHeight = h
                    )
                }
                is AdSessionCommand.PerformBack -> {
                    actionExecutor.performBack()
                }
                is AdSessionCommand.TapCornerFallback -> {
                    val (w, h) = resolveScreenSize(screenWidth, screenHeight)
                    actionExecutor.tapCoordinates(cmd.x, cmd.y, w, h)
                }
                is AdSessionCommand.RecordAdCompleted -> {
                    preferences.recordAdHidden(cmd.durationSec.toLong())
                }
            }
        }
    }

    private fun handleUserEscapeClicked() {
        if (!::stateMachine.isInitialized) return
        val cmds = stateMachine.onEvent(AdSessionEvent.UserClickedShowAd(nowMs()))
        executeCommands(cmds, null, 0, 0)
        syncScheduling()
    }

    private fun syncScheduling() {
        val state = stateMachine.currentState
        when (state) {
            AdSessionState.AD_PLAYING,
            AdSessionState.CLOSING_AD -> {
                mainHandler.removeCallbacks(armedExpiryRunnable)
                if (!tickerRunning) {
                    tickerRunning = true
                    mainHandler.postDelayed(tickerRunnable, ACTIVE_TICK_INTERVAL_MS)
                }
            }
            AdSessionState.ARMED -> {
                stopTicker()
                mainHandler.removeCallbacks(armedExpiryRunnable)
                mainHandler.postDelayed(armedExpiryRunnable, AdSessionStateMachine.ARMED_TTL_MS + 100L)
            }
            AdSessionState.IDLE -> {
                stopTicker()
                mainHandler.removeCallbacks(armedExpiryRunnable)
            }
        }
    }

    private fun stopTicker() {
        tickerRunning = false
        mainHandler.removeCallbacks(tickerRunnable)
    }

    private fun teardownActiveSession() {
        stopTicker()
        mainHandler.removeCallbacks(armedExpiryRunnable)
        if (::stateMachine.isInitialized) {
            val cmds = stateMachine.onEvent(AdSessionEvent.ServiceInterruptedOrDestroyed(nowMs()))
            executeCommands(cmds, null, 0, 0)
        }
        if (::overlayManager.isInitialized) {
            overlayManager.hide()
        }
        if (::audioMuteController.isInitialized) {
            audioMuteController.restoreIfNeeded()
        }
    }

    private fun markDisconnected() {
        isConnected = false
        if (activeInstance?.get() === this) {
            activeInstance = null
        }
    }

    private fun resolveScreenSize(width: Int, height: Int): Pair<Int, Int> {
        return if (width > 0 && height > 0) {
            width to height
        } else {
            nodeMapper.getScreenDimensions(this)
        }
    }

    private fun nowMs(): Long = SystemClock.elapsedRealtime()

    companion object {
        const val ACTIVE_TICK_INTERVAL_MS = 750L
        const val CONTENT_SCAN_DEBOUNCE_MS = 250L

        @Volatile
        var isConnected: Boolean = false
            internal set

        @Volatile
        private var activeInstance: WeakReference<AdVeilAccessibilityService>? = null

        fun notifyPreferencesChanged() {
            activeInstance?.get()?.onPreferencesChanged()
        }

        internal fun isTransientOverlayOrDialogClass(className: String?): Boolean {
            if (className.isNullOrBlank()) return false
            if (className.startsWith("android.widget.") ||
                className.startsWith("android.view.") ||
                className.startsWith("android.app.AlertDialog") ||
                className.startsWith("android.app.Dialog") ||
                className.startsWith("androidx.appcompat.app.AlertDialog")
            ) {
                return true
            }
            val simple = className.substringAfterLast('.')
            return simple == "Dialog" ||
                simple == "AlertDialog" ||
                simple == "BottomSheetDialog" ||
                simple == "PopupWindow" ||
                simple == "Toast" ||
                simple == "FrameLayout" ||
                simple == "LinearLayout" ||
                simple == "RelativeLayout"
        }
    }
}
