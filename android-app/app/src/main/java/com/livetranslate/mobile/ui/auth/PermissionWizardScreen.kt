package com.livetranslate.mobile.ui.auth

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.livetranslate.mobile.ui.theme.LiveTranslateColors
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

/** 3-Step Guided Permission Wizard in Turkish. */
@Composable
fun PermissionWizardScreen(
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notifGranted by remember { mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val notifLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            notifGranted = granted
        }

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    overlayGranted = Settings.canDrawOverlays(context)
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val completedSteps = (if (notifGranted) 1 else 0) + (if (overlayGranted) 1 else 0) + 1

    Column(
        modifier = modifier.fillMaxSize().padding(LiveTranslateSpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Lg),
    ) {
        Text("Hızlı İzin Kurulumu ($completedSteps/3)", style = MaterialTheme.typography.titleLarge)
        LinearProgressIndicator(progress = { completedSteps / 3f }, modifier = Modifier.fillMaxWidth())

        PermissionStepCard(
            step = "1. Bildirim İzni",
            description =
                "Video izlerken bildirim çubuğundan Duraklat, Kilitle ve Durdur " +
                    "düğmelerini kullanmanızı sağlar.",
            granted = notifGranted,
            actionLabel = "İzin Ver",
            onAction = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    notifGranted = true
                }
            },
        )

        PermissionStepCard(
            step = "2. Diğer Uygulamaların Üzerinde Göster",
            description =
                "YouTube, Reels, TikTok ve tarayıcı videolarının üzerinde " +
                    "kayan Türkçe altyazı kutusunu gösterir.",
            granted = overlayGranted,
            actionLabel = "Ayarları Aç",
            onAction = {
                val uri = Uri.parse("package:${context.packageName}")
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri))
            },
        )

        PermissionStepCard(
            step = "3. Kulaklıksız İç Ses Yakalama",
            description =
                "Ekran görüntünüz veya sesiniz hiçbir yere kaydedilmez; " +
                    "yalnızca anlık video sesi çevrilir.",
            granted = true,
            actionLabel = "Hazır",
            onAction = {},
        )

        Spacer(Modifier.weight(1f))
        Button(
            onClick = onComplete,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(LiveTranslateRadius.Pill),
        ) {
            Text("Uygulamaya Dön")
        }
    }
}

@Composable
private fun PermissionStepCard(
    step: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Lg),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(LiveTranslateSpacing.Lg),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(step, style = MaterialTheme.typography.titleMedium)
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (granted) {
                Text(
                    "Hazır ✓",
                    style = MaterialTheme.typography.labelMedium,
                    color = LiveTranslateColors.SemanticSuccessDark,
                )
            } else {
                OutlinedButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}
