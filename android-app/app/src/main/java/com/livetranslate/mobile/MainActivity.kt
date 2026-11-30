package com.livetranslate.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.livetranslate.mobile.ui.navigation.LiveTranslateAppShell
import com.livetranslate.mobile.ui.theme.LiveTranslateTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LiveTranslateTheme(darkTheme = true) {
                LiveTranslateAppShell()
            }
        }
    }
}
