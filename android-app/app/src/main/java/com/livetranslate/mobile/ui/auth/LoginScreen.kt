package com.livetranslate.mobile.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.livetranslate.mobile.ui.components.StatusBanner
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
fun LoginScreen(
    onAuthenticated: () -> Unit,
    onNavigateRegister: () -> Unit,
    onUseSelfHosted: () -> Unit,
    viewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LaunchedEffect(state.authenticated) {
        if (state.authenticated) onAuthenticated()
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(LiveTranslateSpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Live Subtitles for Every Video", style = MaterialTheme.typography.displaySmall)
        Text(
            "Sign in for Cloud quota & Pro Hybrid LLM, or connect your own GPU server for free.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        state.errorMessage?.let { StatusBanner(message = it, isDanger = true) }

        OutlinedButton(
            onClick = { viewModel.signInWithGoogleIdToken("credential-manager-pending") },
            enabled = !state.loading,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(LiveTranslateRadius.Pill),
        ) {
            Text("Continue with Google")
        }

        HorizontalDivider()

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { viewModel.loginWithEmail(email, password) },
            enabled = !state.loading,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(LiveTranslateRadius.Pill),
        ) {
            Text(if (state.loading) "Signing in…" else "Sign In")
        }

        TextButton(onClick = onNavigateRegister) { Text("Create Cloud Account") }
        Spacer(Modifier.height(LiveTranslateSpacing.Sm))
        TextButton(onClick = { viewModel.switchToSelfHosted(onUseSelfHosted) }) {
            Text("Have your own GPU PC? Use Self-Hosted Mode without an account →")
        }
    }
}
