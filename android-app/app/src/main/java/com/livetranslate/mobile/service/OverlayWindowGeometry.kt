package com.livetranslate.mobile.service

import android.content.res.Resources
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import com.livetranslate.mobile.domain.model.OverlayOrientationMode
import com.livetranslate.mobile.ui.overlay.OverlayStyleConfig
import kotlin.math.roundToInt

/** Exact WindowManager layout geometry matching docs/05_UI_UX_DESIGN.md Section 3. */
object OverlayWindowGeometry {
    fun buildSubtitleParams(
        resources: Resources,
        orientationMode: OverlayOrientationMode,
        style: OverlayStyleConfig,
        locked: Boolean,
    ): WindowManager.LayoutParams {
        val metrics = resources.displayMetrics
        val density = metrics.density
        val isLandscape = orientationMode == OverlayOrientationMode.LANDSCAPE_CINEMA

        val widthPx =
            if (isLandscape) {
                (metrics.widthPixels * 0.85f).roundToInt()
            } else {
                (metrics.widthPixels - (16f + 64f) * density).roundToInt().coerceAtLeast(200)
            }
        val xPx = if (isLandscape) 0 else (16f * density).roundToInt()
        val yRatio = if (isLandscape) style.landscapeYRatio else style.portraitYRatio
        val gravity =
            if (isLandscape) {
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            } else {
                Gravity.TOP or Gravity.START
            }

        return WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            subtitleWindowFlags(locked),
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            x = xPx
            y = (metrics.heightPixels * yRatio).roundToInt()
        }
    }

    fun buildPillParams(resources: Resources): WindowManager.LayoutParams {
        val metrics = resources.displayMetrics
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (8f * metrics.density).roundToInt()
            y = (metrics.heightPixels * 0.68f).roundToInt()
        }
    }

    fun subtitleWindowFlags(locked: Boolean): Int {
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        return if (locked) base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else base
    }
}
