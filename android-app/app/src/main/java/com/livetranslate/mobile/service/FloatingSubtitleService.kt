package com.livetranslate.mobile.service

import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import com.livetranslate.mobile.domain.model.OverlayOrientationMode
import com.livetranslate.mobile.ui.overlay.OverlayControlPill
import com.livetranslate.mobile.ui.overlay.OverlayPillActions
import com.livetranslate.mobile.ui.overlay.OverlayStateStore
import com.livetranslate.mobile.ui.overlay.OverlaySubtitleBox
import com.livetranslate.mobile.ui.theme.LiveTranslateTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

/** WindowManager overlay service hosting adaptive SubtitleBox + touchable Edge Control Pill. */
@AndroidEntryPoint
class FloatingSubtitleService : Service() {
    @Inject lateinit var overlayStore: OverlayStateStore

    @Inject lateinit var quickActions: OverlayQuickActionHandler

    @Inject lateinit var liveStreamBridge: LiveStreamSessionBridge

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var subtitleOwner: OverlayLifecycleOwner? = null
    private var pillOwner: OverlayLifecycleOwner? = null
    private var subtitleView: ComposeView? = null
    private var subtitleParams: WindowManager.LayoutParams? = null
    private var pillView: ComposeView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) return stopSelf()
        windowManager = getSystemService(WindowManager::class.java)
        syncOrientation(resources.configuration)
        attachOverlayViews()
        observeClickThroughLock()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
        } else if (intent?.action == ACTION_START_DEMO) {
            liveStreamBridge.startDemoSession()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncOrientation(newConfig)
        applySubtitleLayoutGeometry()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        subtitleView?.let { runCatching { windowManager?.removeView(it) } }
        pillView?.let { runCatching { windowManager?.removeView(it) } }
        subtitleOwner?.onDestroy()
        pillOwner?.onDestroy()
        subtitleView = null
        pillView = null
        super.onDestroy()
    }

    private fun attachOverlayViews() {
        val wm = windowManager ?: return
        val state = overlayStore.state.value
        val subParams =
            OverlayWindowGeometry.buildSubtitleParams(
                resources,
                state.orientationMode,
                state.style,
                state.clickThroughLocked,
            )
        subtitleParams = subParams
        val subOwner = OverlayLifecycleOwner()
        subtitleOwner = subOwner
        val subCompose =
            subOwner.createComposeView(this).apply {
                setContent {
                    LiveTranslateTheme(darkTheme = true) {
                        val uiState by overlayStore.state.collectAsState()
                        OverlaySubtitleBox(uiState = uiState, onVerticalDragPx = ::handleVerticalDrag)
                    }
                }
            }
        subOwner.onCreate()
        subtitleView = subCompose
        runCatching { wm.addView(subCompose, subParams) }

        val pOwner = OverlayLifecycleOwner()
        pillOwner = pOwner
        val pillCompose =
            pOwner.createComposeView(this).apply {
                setContent {
                    LiveTranslateTheme(darkTheme = true) {
                        val uiState by overlayStore.state.collectAsState()
                        OverlayControlPill(uiState = uiState, actions = buildPillActions())
                    }
                }
            }
        pOwner.onCreate()
        pillView = pillCompose
        runCatching { wm.addView(pillCompose, OverlayWindowGeometry.buildPillParams(resources)) }
    }

    private fun buildPillActions(): OverlayPillActions =
        OverlayPillActions(
            onTogglePause = { liveStreamBridge.togglePauseOrDemo() },
            onToggleLock = { overlayStore.toggleClickThroughLock() },
            onToggleDualLanguage = { overlayStore.toggleShowSourceText() },
            onQuickSaveLastUtterance = { serviceScope.launch { quickActions.quickSaveLastUtterance() } },
            onSwapLanguages = { serviceScope.launch { quickActions.swapLanguagesIfExplicit() } },
            onStopSession = { stopAll() },
        )

    private fun observeClickThroughLock() {
        serviceScope.launch {
            overlayStore.state.map { it.clickThroughLocked }.distinctUntilChanged().collect { locked ->
                val params = subtitleParams ?: return@collect
                val view = subtitleView ?: return@collect
                params.flags = OverlayWindowGeometry.subtitleWindowFlags(locked)
                runCatching { windowManager?.updateViewLayout(view, params) }
            }
        }
    }

    private fun handleVerticalDrag(deltaY: Float) {
        val params = subtitleParams ?: return
        val view = subtitleView ?: return
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val minY = (screenH * 0.15f).roundToInt()
        val maxY = (screenH * 0.85f).roundToInt()
        params.y = (params.y + deltaY.roundToInt()).coerceIn(minY, maxY)
        val ratio = params.y.toFloat() / screenH.toFloat()
        overlayStore.updateStyle { style ->
            if (overlayStore.state.value.orientationMode == OverlayOrientationMode.LANDSCAPE_CINEMA) {
                style.copy(landscapeYRatio = ratio)
            } else {
                style.copy(portraitYRatio = ratio)
            }
        }
        runCatching { windowManager?.updateViewLayout(view, params) }
    }

    private fun applySubtitleLayoutGeometry() {
        val view = subtitleView ?: return
        val state = overlayStore.state.value
        val updated =
            OverlayWindowGeometry.buildSubtitleParams(
                resources,
                state.orientationMode,
                state.style,
                state.clickThroughLocked,
            )
        subtitleParams = updated
        runCatching { windowManager?.updateViewLayout(view, updated) }
    }

    private fun syncOrientation(config: Configuration) {
        val isLand = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        overlayStore.setOrientation(
            if (isLand) OverlayOrientationMode.LANDSCAPE_CINEMA else OverlayOrientationMode.PORTRAIT_VERTICAL_VIDEO,
        )
    }

    private fun stopAll() {
        liveStreamBridge.stopSession()
        runCatching { stopService(Intent(this, AudioCaptureService::class.java)) }
        stopSelf()
    }

    companion object {
        const val ACTION_START_DEMO: String = "com.livetranslate.mobile.action.START_DEMO"
    }
}
