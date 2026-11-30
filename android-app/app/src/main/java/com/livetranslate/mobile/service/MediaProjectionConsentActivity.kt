package com.livetranslate.mobile.service

import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Transparent activity that requests Android OS MediaProjection consent
 * (usable both from HomeScreen and QuickTranslateTileService) and hands off
 * the granted token directly to [AudioCaptureService].
 */
class MediaProjectionConsentActivity : ComponentActivity() {
    private val consentLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                val startIntent = AudioCaptureService.createStartIntent(this, result.resultCode, data)
                startForegroundService(startIntent)
            }
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        if (projectionManager == null) {
            finish()
            return
        }
        consentLauncher.launch(projectionManager.createScreenCaptureIntent())
    }
}
