package com.livetranslate.mobile.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.SessionState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Android Quick Settings Tile allowing 1-tap start/stop inside YouTube, Reels, or TikTok. */
@AndroidEntryPoint
class QuickTranslateTileService : TileService() {
    @Inject
    lateinit var stateMachine: SessionStateMachine

    override fun onStartListening() {
        super.onStartListening()
        syncTileUi()
    }

    override fun onClick() {
        super.onClick()
        val active = isSessionActive(stateMachine.state.value)
        if (active) {
            startService(AudioCaptureService.createStopIntent(this))
        } else {
            val consentIntent =
                Intent(this, MediaProjectionConsentActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending =
                    PendingIntent.getActivity(
                        this,
                        100,
                        consentIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(consentIntent)
            }
        }
        syncTileUi()
    }

    private fun syncTileUi() {
        val tile = qsTile ?: return
        tile.state =
            if (isSessionActive(stateMachine.state.value)) {
                Tile.STATE_ACTIVE
            } else {
                Tile.STATE_INACTIVE
            }
        tile.updateTile()
    }

    private fun isSessionActive(state: SessionState): Boolean =
        state != SessionState.IDLE &&
            state != SessionState.ERROR &&
            state != SessionState.QUOTA_EXHAUSTED
}
