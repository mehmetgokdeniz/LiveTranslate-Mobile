package com.livetranslate.mobile.service

import android.app.Activity
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.livetranslate.mobile.audio.AudioRingBuffer
import com.livetranslate.mobile.domain.fsm.SessionEvent
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.SessionState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Headphone-free internal audio capture ForegroundService (`mediaProjection` type).
 * Zero raw audio is ever persisted to disk or logs (Privacy Invariant).
 */
@AndroidEntryPoint
class AudioCaptureService : Service() {
    @Inject
    lateinit var stateMachine: SessionStateMachine

    @Inject
    lateinit var ringBuffer: AudioRingBuffer

    @Inject
    lateinit var liveStreamBridge: LiveStreamSessionBridge

    private var clickThroughLocked: Boolean = false
    private var mediaProjection: MediaProjection? = null
    private var captureRunner: InternalAudioCaptureRunner? = null

    private val projectionCallback =
        object : MediaProjection.Callback() {
            override fun onStop() {
                stopCaptureAndSelf()
            }
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_START -> handleStartCapture(intent)
            ACTION_TOGGLE_PAUSE -> handleTogglePause()
            ACTION_TOGGLE_LOCK -> handleToggleLock()
            ACTION_STOP -> stopCaptureAndSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseResources()
        super.onDestroy()
    }

    private fun handleStartCapture(intent: Intent) {
        if (captureRunner != null) return
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData = extractResultIntent(intent)
        val projection =
            if (resultCode == Activity.RESULT_OK && resultData != null) {
                runCatching { startProjectionForeground(resultCode, resultData) }.getOrNull()
            } else {
                null
            }
        if (projection == null) {
            liveStreamBridge.startDemoSession()
            stopSelf()
            return
        }
        runCatching {
            projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            mediaProjection = projection
            stateMachine.dispatch(SessionEvent.StartRequested)
            liveStreamBridge.startSession()
            val runner =
                InternalAudioCaptureRunner(
                    context = this,
                    projection = projection,
                    stateMachine = stateMachine,
                    ringBuffer = ringBuffer,
                    listener = liveStreamBridge,
                    onRawPcmFrame = liveStreamBridge::onCapturedPcmFrame,
                )
            captureRunner = runner
            runner.start()
        }.onFailure {
            liveStreamBridge.startDemoSession()
            stopSelf()
        }
    }

    private fun startProjectionForeground(
        resultCode: Int,
        resultData: Intent,
    ): MediaProjection? {
        val notif = CaptureNotificationFactory.build(this, SessionState.CONNECTING, clickThroughLocked)
        startForeground(
            CaptureNotificationFactory.NOTIFICATION_ID,
            notif,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
        )
        return getSystemService(MediaProjectionManager::class.java)
            ?.getMediaProjection(resultCode, resultData)
    }

    private fun handleTogglePause() {
        liveStreamBridge.togglePauseOrDemo()
        refreshNotification()
    }

    private fun handleToggleLock() {
        clickThroughLocked = !clickThroughLocked
        refreshNotification()
    }

    private fun refreshNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val notif = CaptureNotificationFactory.build(this, stateMachine.state.value, clickThroughLocked)
        runCatching { manager.notify(CaptureNotificationFactory.NOTIFICATION_ID, notif) }
    }

    private fun stopCaptureAndSelf() {
        releaseResources()
        stateMachine.dispatch(SessionEvent.StopRequested)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun releaseResources() {
        liveStreamBridge.stopSession()
        runCatching { captureRunner?.close() }
        captureRunner = null
        mediaProjection?.run {
            runCatching { unregisterCallback(projectionCallback) }
            runCatching { stop() }
        }
        mediaProjection = null
    }

    private fun extractResultIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

    companion object {
        const val ACTION_START: String = "com.livetranslate.mobile.action.START_CAPTURE"
        const val ACTION_STOP: String = "com.livetranslate.mobile.action.STOP_CAPTURE"
        const val ACTION_TOGGLE_PAUSE: String = "com.livetranslate.mobile.action.TOGGLE_PAUSE"
        const val ACTION_TOGGLE_LOCK: String = "com.livetranslate.mobile.action.TOGGLE_LOCK"
        const val EXTRA_RESULT_CODE: String = "extra_result_code"
        const val EXTRA_RESULT_DATA: String = "extra_result_data"

        fun createStartIntent(
            context: Context,
            resultCode: Int,
            data: Intent,
        ): Intent =
            Intent(context, AudioCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }

        fun createStopIntent(context: Context): Intent =
            Intent(context, AudioCaptureService::class.java).setAction(ACTION_STOP)
    }
}
