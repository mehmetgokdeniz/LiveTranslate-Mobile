package com.livetranslate.mobile.ui.billing

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.livetranslate.mobile.domain.model.SubscriptionTier
import com.livetranslate.mobile.ui.components.StatusBanner
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallBottomSheet(
    onDismiss: () -> Unit,
    viewModel: PaywallViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val activity = LocalContext.current as? Activity

    LaunchedEffect(Unit) { viewModel.ensureConnected() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(LiveTranslateSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
        ) {
            Text("LiveTranslate Pro", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Unlock 10h/month of Hybrid LLM subtitles, Custom Glossaries, and Cloud Sync.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            TierComparisonCard()

            state.errorMessage?.let { StatusBanner(message = it) }
            state.statusMessage?.let { StatusBanner(message = it) }

            Button(
                onClick = { activity?.let { viewModel.startUpgrade(it) } },
                enabled = !state.busy && state.activeTier != SubscriptionTier.PRO,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val label =
                    if (state.activeTier == SubscriptionTier.PRO) {
                        "Pro Active"
                    } else {
                        "Upgrade to Pro (${state.formattedPrice})"
                    }
                Text(label)
            }

            OutlinedButton(
                onClick = viewModel::restorePurchases,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Restore Google Play Purchases")
            }
        }
    }
}

@Composable
private fun TierComparisonCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Lg),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(LiveTranslateSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CompareRow("Monthly Speech-Active Quota", "30 min (Free)", "10 hours (Pro)")
            CompareRow("Translation Engine", "NLLW Draft Only", "Hybrid NLLW + LLM")
            CompareRow("Custom Glossaries (LLM)", "Local / Self-Hosted", "20 Glossaries x 50 Terms")
            CompareRow("Encrypted Cloud Sync", "Local Only", "Opt-In Multi-Device")
            CompareRow("Concurrent Streams", "1 Session", "2 Sessions")
        }
    }
}

@Composable
private fun CompareRow(
    feature: String,
    freeValue: String,
    proValue: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(feature, style = MaterialTheme.typography.labelLarge)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                freeValue,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(proValue, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
