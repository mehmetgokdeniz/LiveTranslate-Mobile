package com.livetranslate.mobile.ui.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.livetranslate.mobile.ui.components.LanguagePairCard
import com.livetranslate.mobile.ui.components.ServerHealthBadge
import com.livetranslate.mobile.ui.components.StatusBanner
import com.livetranslate.mobile.ui.components.SunsetPaletteAccentStrip
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
fun HomeScreen(
    onOpenSelfHostedConfig: () -> Unit,
    onOpenOverlayStyle: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var micGranted by remember { mutableStateOf(hasMicPermission(context)) }
    var localHint by remember { mutableStateOf<String?>(null) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val micLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    overlayGranted = Settings.canDrawOverlays(context)
                    micGranted = hasMicPermission(context)
                    if (overlayGranted) localHint = null
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(LiveTranslateSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
    ) {
        SunsetPaletteAccentStrip()
        PermissionQuickCard(
            overlayGranted = overlayGranted,
            micGranted = micGranted,
            onRequestOverlay = { openOverlayPermissionSettings(context) },
            onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            onRequestNotif = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        )
        (localHint ?: state.noticeBanner)?.let { StatusBanner(message = it) }
        LanguagePairCard(
            sourceLang = state.prefs.sourceLang,
            targetLang = state.prefs.targetLang,
            onSourceSelected = viewModel::setSourceLanguage,
            onTargetSelected = viewModel::setTargetLanguage,
            onSwap = viewModel::swapLanguages,
        )
        QualityAndGlossaryCard(
            selectedQuality = state.prefs.preferredQuality,
            onSelectQuality = viewModel::setPreferredQuality,
            glossaries = state.glossaries,
            activeGlossaryId = state.prefs.activeGlossaryId,
            onSelectGlossary = viewModel::selectActiveGlossary,
            onOpenStyle = onOpenOverlayStyle,
        )
        ServerHealthBadge(
            serverUrl = state.prefs.customServerUrl,
            rttMs = state.selfHostedRttMs,
            healthy = state.selfHostedHealthy,
            onConfigure = onOpenSelfHostedConfig,
        )
        HomeActionButtons(
            sessionState = state.sessionState,
            context = context,
            micGranted = micGranted,
            onNeedOverlayPermission = {
                overlayGranted = false
                localHint = "Altyazı kutusunu göstermek için önce '1. Ekran Üstü Altyazı İzni'ni açın."
                openOverlayPermissionSettings(context)
            },
            onNeedMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
        )
    }
}

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
