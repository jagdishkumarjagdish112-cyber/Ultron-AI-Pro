package com.example

import com.example.ai.UltronAiService
import com.example.assistant.DeviceAction
import com.example.assistant.DeviceActionResult
import com.example.assistant.DeviceActionRunner
import com.example.assistant.DeviceActionType
import com.example.assistant.LiveDeviceSnapshot
import com.example.assistant.UltronAiReply
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.CoreVisualState
import com.example.data.model.InputMode
import com.example.data.model.MessageRole
import com.example.data.model.SpeechLocale
import com.example.data.model.UiDataState
import com.example.data.model.VoiceEngineStatus
import com.example.data.model.VoicePlaybackState
import com.example.data.repository.ChatRepository
import com.example.data.repository.CreatedMessageRef
import com.example.viewmodel.UltronViewModel
import com.example.voice.VoiceOutputController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UltronViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepo: FakeChatRepository
    private lateinit var fakeAi: FakeAiService
    private lateinit var fakeVoice: FakeVoiceOutputController
    private lateinit var fakeActionRunner: FakeDeviceActionRunner
    private lateinit var viewModel: UltronViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRepo = FakeChatRepository()
        fakeAi = FakeAiService()
        fakeVoice = FakeVoiceOutputController()
        fakeActionRunner = FakeDeviceActionRunner()
        viewModel = UltronViewModel(
            repository = fakeRepo,
            aiService = fakeAi,
            voiceOutput = fakeVoice,
            actionRunner = fakeActionRunner
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `sending a message creates conversation, receives reply, saves both, and speaks aloud`() = runTest {
        val uiCollector = backgroundScope.launch { viewModel.uiState.collect {} }
        val msgCollector = backgroundScope.launch { viewModel.messagesState.collect {} }

        fakeAi.nextReply = UltronAiReply(spokenText = "Namaste! All systems are online.")

        viewModel.onInputChanged("Hello Ultron")
        viewModel.sendCurrentInput()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("", state.inputText)
        assertNotNull(state.activeConversationId)
        assertFalse(state.isGenerating)
        assertNull(state.errorBanner)

        val messages = (viewModel.messagesState.value as UiDataState.Success).data
        assertEquals(2, messages.size)
        assertEquals("Hello Ultron", messages[0].text)
        assertEquals(MessageRole.USER.raw, messages[0].role)
        assertEquals("Namaste! All systems are online.", messages[1].text)
        assertEquals(MessageRole.ASSISTANT.raw, messages[1].role)
        assertEquals("", messages[1].actionSummary)
        assertNull(messages[1].actionSucceeded)

        assertEquals("Namaste! All systems are online.", fakeVoice.lastSpokenText)
        assertTrue(fakeActionRunner.executedActions.isEmpty())
        uiCollector.cancel()
        msgCollector.cancel()
    }

    @Test
    fun `structured device action executes via runner, stores action badge, and speaks reply`() = runTest {
        val uiCollector = backgroundScope.launch { viewModel.uiState.collect {} }
        val msgCollector = backgroundScope.launch { viewModel.messagesState.collect {} }

        val action = DeviceAction(type = DeviceActionType.TOGGLE_FLASHLIGHT, enabled = true)
        fakeAi.nextReply = UltronAiReply(
            spokenText = "Flashlight on kar di hai.",
            action = action
        )
        fakeActionRunner.nextResult = DeviceActionResult(
            executed = true,
            succeeded = true,
            summary = "Flashlight turned ON"
        )

        viewModel.sendMessage("Flashlight on karo", InputMode.VOICE)
        advanceUntilIdle()

        assertEquals(1, fakeActionRunner.executedActions.size)
        assertEquals(action, fakeActionRunner.executedActions.first())

        val messages = (viewModel.messagesState.value as UiDataState.Success).data
        assertEquals(2, messages.size)
        assertEquals("Flashlight on kar di hai.", messages[1].text)
        assertEquals("Flashlight turned ON", messages[1].actionSummary)
        assertEquals(true, messages[1].actionSucceeded)
        assertEquals("Flashlight on kar di hai.", fakeVoice.lastSpokenText)

        uiCollector.cancel()
        msgCollector.cancel()
    }

    @Test
    fun `muting auto-speak prevents automatic voice playback`() = runTest {
        val uiCollector = backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.toggleAutoSpeak()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.autoSpeakEnabled)
        assertEquals(VoiceEngineStatus.Muted, viewModel.uiState.value.voiceEngineStatus)

        fakeAi.nextReply = UltronAiReply(spokenText = "Silent reply")
        viewModel.sendMessage("Stay quiet", InputMode.TEXT)
        advanceUntilIdle()

        assertNull(fakeVoice.lastSpokenText)
        uiCollector.cancel()
    }

    @Test
    fun `AI error surfaces transparently and supports retry`() = runTest {
        val uiCollector = backgroundScope.launch { viewModel.uiState.collect {} }
        fakeAi.errorToThrow = IllegalStateException("Network offline")

        viewModel.sendMessage("Ping", InputMode.VOICE)
        advanceUntilIdle()

        val banner = viewModel.uiState.value.errorBanner
        assertNotNull(banner)
        assertTrue(banner!!.message.contains("Network offline"))
        assertEquals("Ping", banner.retryPrompt)

        // Now recover and retry
        fakeAi.errorToThrow = null
        fakeAi.nextReply = UltronAiReply(spokenText = "Pong.")
        viewModel.retryLastFailed()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.errorBanner)
        assertEquals("Pong.", fakeVoice.lastSpokenText)
        uiCollector.cancel()
    }

    @Test
    fun `coreVisualState prioritizes listening over speaking and idle`() = runTest {
        val uiCollector = backgroundScope.launch { viewModel.uiState.collect {} }

        assertEquals(CoreVisualState.Idle, viewModel.uiState.value.coreVisualState)

        fakeVoice.playbackState.value = VoicePlaybackState(speaking = true, amplitude = 0.8f, activeMessageId = "m1")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.coreVisualState is CoreVisualState.Speaking)

        viewModel.startListeningUi(pushToTalk = true)
        viewModel.updatePartialTranscript("नमस्ते अल्ट्रॉन")
        advanceUntilIdle()
        val listening = viewModel.uiState.value.coreVisualState as CoreVisualState.Listening
        assertEquals("नमस्ते अल्ट्रॉन", listening.partialTranscript)
        assertTrue(listening.pushToTalk)

        uiCollector.cancel()
    }

    @Test
    fun `switching locale updates state and deleting active conversation resets to standby`() = runTest {
        val uiCollector = backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.setLocale(SpeechLocale.HINDI_IN)
        fakeAi.nextReply = UltronAiReply(spokenText = "नमस्ते!")
        viewModel.sendMessage("नमस्ते", InputMode.VOICE)
        advanceUntilIdle()

        val convId = viewModel.uiState.value.activeConversationId
        assertNotNull(convId)
        assertEquals(SpeechLocale.HINDI_IN, viewModel.uiState.value.selectedLocale)

        viewModel.deleteConversation(convId!!)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.activeConversationId)

        uiCollector.cancel()
    }
}

private class FakeChatRepository : ChatRepository {
    private val conversations = MutableStateFlow<List<Conversation>>(emptyList())
    private val messagesByConv = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    private var idCounter = 0

    override fun observeConversations(): Flow<List<Conversation>> = conversations

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        messagesByConv.map { it[conversationId].orEmpty() }

    override suspend fun createConversationWithUserMessage(
        text: String,
        inputMode: InputMode,
        locale: SpeechLocale
    ): Result<CreatedMessageRef> {
        val convId = "conv_${++idCounter}"
        val msgId = "msg_${++idCounter}"
        val conv = Conversation(
            id = convId,
            title = text.take(40),
            lastMessagePreview = text.take(80),
            languageCode = locale.code,
            messageCount = 1L
        )
        val msg = ChatMessage(
            id = msgId,
            role = MessageRole.USER.raw,
            text = text,
            inputMode = inputMode.raw
        )
        conversations.value = listOf(conv) + conversations.value
        messagesByConv.value = messagesByConv.value + (convId to listOf(msg))
        return Result.success(CreatedMessageRef(convId, msgId))
    }

    override suspend fun appendMessage(
        conversationId: String,
        role: MessageRole,
        text: String,
        inputMode: InputMode,
        actionSummary: String,
        actionSucceeded: Boolean?
    ): Result<String> {
        val msgId = "msg_${++idCounter}"
        val msg = ChatMessage(
            id = msgId,
            role = role.raw,
            text = text,
            inputMode = inputMode.raw,
            actionSummary = actionSummary,
            actionSucceeded = actionSucceeded
        )
        val existing = messagesByConv.value[conversationId].orEmpty()
        messagesByConv.value = messagesByConv.value + (conversationId to (existing + msg))
        return Result.success(msgId)
    }

    override suspend fun updateConversationLanguage(
        conversationId: String,
        locale: SpeechLocale
    ): Result<Unit> = Result.success(Unit)

    override suspend fun deleteConversation(conversationId: String): Result<Unit> {
        conversations.value = conversations.value.filterNot { it.id == conversationId }
        messagesByConv.value = messagesByConv.value - conversationId
        return Result.success(Unit)
    }
}

private class FakeAiService : UltronAiService {
    var nextReply: UltronAiReply = UltronAiReply(spokenText = "Ready.")
    var errorToThrow: Exception? = null

    override suspend fun generateAssistantReply(
        history: List<ChatMessage>,
        userPrompt: String,
        preferredLocale: SpeechLocale,
        deviceSnapshot: LiveDeviceSnapshot?,
        onThinkingProgress: () -> Unit
    ): UltronAiReply {
        errorToThrow?.let { throw it }
        onThinkingProgress()
        return nextReply
    }
}

private class FakeDeviceActionRunner : DeviceActionRunner {
    val executedActions = mutableListOf<DeviceAction>()
    var nextResult: DeviceActionResult = DeviceActionResult(
        executed = true,
        succeeded = true,
        summary = "Done"
    )

    override fun captureSnapshot(): LiveDeviceSnapshot = LiveDeviceSnapshot(
        formattedTime = "10:30 AM (10:30)",
        formattedDate = "Monday, 01 January 2026",
        batteryPercent = 84,
        isCharging = false
    )

    override fun execute(action: DeviceAction): DeviceActionResult {
        executedActions.add(action)
        return nextResult
    }
}

private class FakeVoiceOutputController : VoiceOutputController {
    override val playbackState = MutableStateFlow(VoicePlaybackState())
    override val engineStatus: MutableStateFlow<VoiceEngineStatus> =
        MutableStateFlow(VoiceEngineStatus.ElevenLabsActive)
    var lastSpokenText: String? = null
    var stopCount: Int = 0

    override fun speak(text: String, messageId: String?, preferredLocale: SpeechLocale) {
        lastSpokenText = text
        playbackState.value = VoicePlaybackState(
            speaking = true,
            amplitude = 0.6f,
            activeMessageId = messageId
        )
    }

    override fun stop() {
        stopCount++
        playbackState.value = VoicePlaybackState()
    }

    override fun setMuted(muted: Boolean) {
        if (muted) {
            stop()
            engineStatus.value = VoiceEngineStatus.Muted
        } else {
            engineStatus.value = VoiceEngineStatus.ElevenLabsActive
        }
    }

    override fun release() = stop()
}
