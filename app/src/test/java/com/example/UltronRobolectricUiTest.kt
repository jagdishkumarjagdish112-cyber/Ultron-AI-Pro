package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.ChatMessage
import com.example.data.model.InputMode
import com.example.data.model.MessageRole
import com.example.data.model.SpeechLocale
import com.example.data.model.UiDataState
import com.example.data.model.VoiceEngineStatus
import com.example.data.model.VoicePlaybackState
import com.example.ui.screens.UltronWorkspaceScreen
import com.example.ui.theme.UltronTheme
import com.example.viewmodel.UltronUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
class UltronRobolectricUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app launcher name string is Ultron`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Ultron", context.getString(R.string.app_name))
    }

    @Test
    fun `standby workspace renders core directly without sign-in, supports core tap, mic, and text send`() {
        var state by mutableStateOf(
            UltronUiState(
                voiceEngineStatus = VoiceEngineStatus.FallbackDeviceTts(
                    reason = "Missing keys",
                    keysMissing = true
                )
            )
        )
        var sentText: String? = null
        var micPermissionRequests = 0

        composeTestRule.setContent {
            UltronTheme {
                UltronWorkspaceScreen(
                    uiState = state,
                    conversationsState = UiDataState.Success(emptyList()),
                    messagesState = UiDataState.Success(emptyList()),
                    hasMicPermission = false,
                    onInputChanged = { state = state.copy(inputText = it) },
                    onSendClick = { sentText = state.inputText },
                    onSendStarterPrompt = { sentText = it },
                    onSelectConversation = {},
                    onNewChat = {},
                    onDeleteConversation = {},
                    onSelectLocale = { state = state.copy(selectedLocale = it) },
                    onToggleAutoSpeak = { state = state.copy(autoSpeakEnabled = !state.autoSpeakEnabled) },
                    onStopSpeaking = {},
                    onToggleReplayMessage = {},
                    onRetryError = {},
                    onDismissError = {},
                    onDismissVoiceNotice = { state = state.copy(voiceNoticeDismissed = true) },
                    onShowSnackbar = {},
                    onConsumeSnackbar = {},
                    onRequestMicPermission = { micPermissionRequests++ },
                    onStartPushToTalk = {},
                    onStopPushToTalk = {},
                    onCancelPushToTalk = {},
                    onCancellingChanged = {},
                    onTapMicToggle = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ultron_core_canvas").assertIsDisplayed()
        composeTestRule.onNodeWithTag("core_status_label").assertTextContains("STANDBY", substring = true)
        composeTestRule.onNodeWithTag("voice_fallback_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("starter_prompt_hi").assertIsDisplayed()

        // Tapping the glowing core directly without permission triggers mic permission flow
        composeTestRule.onNodeWithTag("ultron_core_canvas").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, micPermissionRequests)

        // Switch language toggle to Hindi
        composeTestRule.onNodeWithTag("language_toggle_hi").performClick()
        composeTestRule.waitForIdle()
        assertEquals(SpeechLocale.HINDI_IN, state.selectedLocale)

        // Tap microphone without permission -> triggers permission pre-prompt callback
        composeTestRule.onNodeWithTag("mic_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, micPermissionRequests)

        // Type and send text prompt
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("Hello Ultron")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Hello Ultron", sentText)
    }

    @Test
    fun `tapping idle core with mic permission toggles direct voice input`() {
        var micToggled = false
        composeTestRule.setContent {
            UltronTheme {
                UltronWorkspaceScreen(
                    uiState = UltronUiState(voiceEngineStatus = VoiceEngineStatus.ElevenLabsActive),
                    conversationsState = UiDataState.Success(emptyList()),
                    messagesState = UiDataState.Success(emptyList()),
                    hasMicPermission = true,
                    onInputChanged = {},
                    onSendClick = {},
                    onSendStarterPrompt = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onDeleteConversation = {},
                    onSelectLocale = {},
                    onToggleAutoSpeak = {},
                    onStopSpeaking = {},
                    onToggleReplayMessage = {},
                    onRetryError = {},
                    onDismissError = {},
                    onDismissVoiceNotice = {},
                    onShowSnackbar = {},
                    onConsumeSnackbar = {},
                    onRequestMicPermission = {},
                    onStartPushToTalk = {},
                    onStopPushToTalk = {},
                    onCancelPushToTalk = {},
                    onCancellingChanged = {},
                    onTapMicToggle = { micToggled = true }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ultron_core_canvas").performClick()
        composeTestRule.waitForIdle()
        assertTrue(micToggled)
    }

    @Test
    fun `speaking state shows stop speaking control and active message bubble`() {
        var stopped = false
        val messages = listOf(
            ChatMessage(id = "m1", role = MessageRole.USER.raw, text = "Hi", inputMode = InputMode.VOICE.raw),
            ChatMessage(id = "m2", role = MessageRole.ASSISTANT.raw, text = "Hello, I am Ultron.", inputMode = InputMode.TEXT.raw)
        )
        val speakingState = UltronUiState(
            activeConversationId = "c1",
            playbackState = VoicePlaybackState(speaking = true, amplitude = 0.75f, activeMessageId = "m2"),
            voiceEngineStatus = VoiceEngineStatus.ElevenLabsActive
        )

        composeTestRule.setContent {
            UltronTheme {
                UltronWorkspaceScreen(
                    uiState = speakingState,
                    conversationsState = UiDataState.Success(emptyList()),
                    messagesState = UiDataState.Success(messages),
                    hasMicPermission = true,
                    onInputChanged = {},
                    onSendClick = {},
                    onSendStarterPrompt = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onDeleteConversation = {},
                    onSelectLocale = {},
                    onToggleAutoSpeak = {},
                    onStopSpeaking = { stopped = true },
                    onToggleReplayMessage = {},
                    onRetryError = {},
                    onDismissError = {},
                    onDismissVoiceNotice = {},
                    onShowSnackbar = {},
                    onConsumeSnackbar = {},
                    onRequestMicPermission = {},
                    onStartPushToTalk = {},
                    onStopPushToTalk = {},
                    onCancelPushToTalk = {},
                    onCancellingChanged = {},
                    onTapMicToggle = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("core_status_label").assertTextContains("SPEAKING", substring = true)
        composeTestRule.onNodeWithTag("stop_speaking_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(stopped)
    }

    @Test
    fun `assistant controls button, active wake banner, and action summary badge render properly`() {
        var openedControls = false
        val messages = listOf(
            ChatMessage(id = "m1", role = MessageRole.USER.raw, text = "Flashlight on karo", inputMode = InputMode.VOICE.raw),
            ChatMessage(
                id = "m2",
                role = MessageRole.ASSISTANT.raw,
                text = "Flashlight on kar di hai.",
                inputMode = InputMode.TEXT.raw,
                actionSummary = "Flashlight turned ON",
                actionSucceeded = true
            )
        )
        val activeWakeState = UltronUiState(
            activeConversationId = "c1",
            voiceEngineStatus = VoiceEngineStatus.ElevenLabsActive,
            assistantServiceStatus = com.example.assistant.AssistantServiceStatus(
                running = true,
                listening = true
            )
        )

        composeTestRule.setContent {
            UltronTheme {
                UltronWorkspaceScreen(
                    uiState = activeWakeState,
                    conversationsState = UiDataState.Success(emptyList()),
                    messagesState = UiDataState.Success(messages),
                    hasMicPermission = true,
                    onInputChanged = {},
                    onSendClick = {},
                    onSendStarterPrompt = {},
                    onSelectConversation = {},
                    onNewChat = {},
                    onDeleteConversation = {},
                    onSelectLocale = {},
                    onToggleAutoSpeak = {},
                    onOpenAssistantControls = { openedControls = true },
                    onStopSpeaking = {},
                    onToggleReplayMessage = {},
                    onRetryError = {},
                    onDismissError = {},
                    onDismissVoiceNotice = {},
                    onShowSnackbar = {},
                    onConsumeSnackbar = {},
                    onRequestMicPermission = {},
                    onStartPushToTalk = {},
                    onStopPushToTalk = {},
                    onCancelPushToTalk = {},
                    onCancellingChanged = {},
                    onTapMicToggle = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wake_standby_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("message_action_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("assistant_controls_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(openedControls)
    }
}
