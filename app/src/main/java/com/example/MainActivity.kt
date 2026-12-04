package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.FirebaseGeminiChatService
import com.example.assistant.AndroidDeviceActionExecutor
import com.example.assistant.AssistantPreferences
import com.example.data.repository.RoomChatRepository
import com.example.firebase.configureAppCheck
import com.example.ui.screens.UltronWorkspaceRoute
import com.example.ui.theme.UltronTheme
import com.example.viewmodel.UltronViewModel
import com.example.voice.AndroidVoiceOutputController

class MainActivity : ComponentActivity() {

    private var autoListenSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // MANDATORY: Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase AI calls
        configureAppCheck(this, intent)

        if (shouldAutoListen(intent)) {
            autoListenSignal++
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            UltronTheme {
                UltronAppRoot(autoListenSignal = autoListenSignal)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (shouldAutoListen(intent)) {
            autoListenSignal++
        }
    }

    private fun shouldAutoListen(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.action == Intent.ACTION_ASSIST ||
            intent.action == Intent.ACTION_VOICE_COMMAND ||
            intent.getBooleanExtra(EXTRA_AUTO_LISTEN, false)
    }

    companion object {
        const val EXTRA_AUTO_LISTEN = "com.example.EXTRA_AUTO_LISTEN"
    }
}

@Composable
private fun UltronAppRoot(autoListenSignal: Int) {
    val viewModel: UltronViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                UltronViewModel(
                    repository = RoomChatRepository(context = app),
                    aiService = FirebaseGeminiChatService(),
                    voiceOutput = AndroidVoiceOutputController(context = app),
                    actionRunner = AndroidDeviceActionExecutor(context = app),
                    initialLocale = AssistantPreferences.getSavedLocale(app),
                    initialHandsFreeFollowUp = AssistantPreferences.isHandsFreeFollowUpEnabled(app)
                )
            }
        }
    )

    UltronWorkspaceRoute(
        viewModel = viewModel,
        autoListenSignal = autoListenSignal
    )
}
