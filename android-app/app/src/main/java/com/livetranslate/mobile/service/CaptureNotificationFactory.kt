package com.livetranslate.mobile.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.livetranslate.mobile.MainActivity
import com.livetranslate.mobile.R
import com.livetranslate.mobile.domain.model.SessionState

/** Builds the persistent mediaProjection ForegroundService notification (Pause/Lock/Stop). */
object CaptureNotificationFactory {
    const val CHANNEL_ID: String = "livetranslate_live_capture"
    const val NOTIFICATION_ID: Int = 1001

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
        manager.createNotificationChannel(channel)
    }

    fun build(
        context: Context,
        state: SessionState,
        clickThroughLocked: Boolean,
    ): Notification {
        ensureChannel(context)
        val openAppIntent =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        val statusLabel =
            when (state) {
                SessionState.PAUSED_BY_USER -> context.getString(R.string.notif_status_paused)
                SessionState.IDLE_SLEEP -> context.getString(R.string.notif_status_idle_sleep)
                SessionState.DRM_BLOCKED -> context.getString(R.string.notif_status_drm_blocked)
                SessionState.RECONNECTING -> context.getString(R.string.notif_status_reconnecting)
                else -> context.getString(R.string.notif_status_streaming)
            }

        val pauseLabel =
            if (state == SessionState.PAUSED_BY_USER) {
                context.getString(R.string.action_resume)
            } else {
                context.getString(R.string.action_pause)
            }
        val lockLabel =
            if (clickThroughLocked) {
                context.getString(R.string.action_unlock_overlay)
            } else {
                context.getString(R.string.action_lock_overlay)
            }

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(context.getString(R.string.notif_title_active))
            .setContentText(statusLabel)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, pauseLabel, serviceAction(context, AudioCaptureService.ACTION_TOGGLE_PAUSE, 1))
            .addAction(0, lockLabel, serviceAction(context, AudioCaptureService.ACTION_TOGGLE_LOCK, 2))
            .addAction(
                0,
                context.getString(R.string.action_stop),
                serviceAction(context, AudioCaptureService.ACTION_STOP, 3),
            )
            .build()
    }

    private fun serviceAction(
        context: Context,
        action: String,
        reqCode: Int,
    ): PendingIntent {
        val intent = Intent(context, AudioCaptureService::class.java).setAction(action)
        return PendingIntent.getService(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
