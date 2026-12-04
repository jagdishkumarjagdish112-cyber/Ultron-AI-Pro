package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.UltronAiService
import com.example.assistant.AssistantServiceStatus
import com.example.assistant.DeviceActionRunner
import com.example.assistant.UltronAssistantBus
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
import com.example.voice.VoiceOutputController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "UltronViewModel"
private const val STOP_TIMEOUT_MS = 5000L

data class ErrorBannerState(
    val message: String,
    val retryPrompt: String? = null,
    val retryInputMode: InputMode = InputMode.TEXT
)

data class UltronUiState(
    val activeConversationId: String? = null,
    val selectedLocale: SpeechLocale = SpeechLocale.ENGLISH_IN,
    val autoSpeakEnabled: Boolean = true,
    val handsFreeFollowUpEnabled: Boolean = false,
    val inputText: String = "",
    val isThinking: Boolean = false,
    val isReceivingReply: Boolean = false,
    val pendingUserMessage: String? = null,
    val pendingUserInputMode: InputMode = InputMode.TEXT,
    val listeningState: CoreVisualState.Listening? = null,
    val playbackState: VoicePlaybackState = VoicePlaybackState(),
    val voiceEngineStatus: VoiceEngineStatus = VoiceEngineStatus.ElevenLabsActive,
    val assistantServiceStatus: AssistantServiceStatus = AssistantServiceStatus(),
    val errorBanner: ErrorBannerState? = null,
    val voiceNoticeDismissed: Boolean = false,
    val snackbarMessage: String? = null
) {
    val isGenerating: Boolean
        get() = isThinking || isReceivingReply

    val coreVisualState: CoreVisualState
        get() = when {
            listeningState != null -> listeningState
            isReceivingReply -> CoreVisualState.Streaming
            isThinking -> CoreVisualState.Thinking
            playbackState.speaking -> CoreVisualState.Speaking(
                amplitude = playbackState.amplitude,
                activeMessageId = playbackState.activeMessageId
            )
            playbackState.synthesizing -> CoreVisualState.Thinking
            else -> CoreVisualState.Idle
        }

    val showVoiceSetupNotice: Boolean
        get() = !voiceNoticeDismissed &&
            autoSpeakEnabled &&
            voiceEngineStatus is VoiceEngineStatus.FallbackDeviceTts
}

@OptIn(ExperimentalCoroutinesApi::class)
class UltronViewModel(
    private val repository: ChatRepository,
    private val aiService: UltronAiService,
    private val voiceOutput: VoiceOutputController,
    private val actionRunner: DeviceActionRunner,
    initialLocale: SpeechLocale = SpeechLocale.ENGLISH_IN,
    initialHandsFreeFollowUp: Boolean = false
) : ViewModel() {

    private val _activeConversationId = MutableStateFlow<String?>(null)
    private val _localState = MutableStateFlow(
        UltronUiState(
            selectedLocale = initialLocale,
            handsFreeFollowUpEnabled = initialHandsFreeFollowUp
        )
    )
    private var generationJob: Job? = null
    private var pendingFollowUpAfterSpeech = false
    private var wasSpeakingOrSynthesizing = false

    private val _followUpListenTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val followUpListenTrigger: SharedFlow<Unit> = _followUpListenTrigger.asSharedFlow()

    init {
        UltronAssistantBus.setPreferredLocale(initialLocale)

        // Coordinate microphone yield with unlocked background service & trigger hands-free follow-up loop
        viewModelScope.launch {
            combine(
                _localState,
                voiceOutput.playbackState
            ) { local, playback ->
                Triple(
                    local.listeningState != null || local.isGenerating || playback.speaking || playback.synthesizing,
                    playback.speaking || playback.synthesizing,
                    local.handsFreeFollowUpEnabled
                )
            }.collect { (audioBusy, speakingNow, followUpEnabled) ->
                UltronAssistantBus.setForegroundAudioBusy(audioBusy)

                if (wasSpeakingOrSynthesizing && !speakingNow && pendingFollowUpAfterSpeech) {
                    pendingFollowUpAfterSpeech = false
                    if (followUpEnabled &&
                        _localState.value.listeningState == null &&
                        !_localState.value.isGenerating &&
                        UltronAssistantBus.uiForegroundVisible.value
                    ) {
                        delay(380L)
                        _followUpListenTrigger.tryEmit(Unit)
                    }
                }
                wasSpeakingOrSynthesizing = speakingNow
            }
        }
    }

    val conversationsState: StateFlow<UiDataState<List<Conversation>>> =
        repository.observeConversations()
            .map<List<Conversation>, UiDataState<List<Conversation>>> { UiDataState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing conversations", error)
                emit(UiDataState.Error(error.localizedMessage ?: "Failed to load chat history."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiDataState.Loading
            )

    val messagesState: StateFlow<UiDataState<List<ChatMessage>>> =
        _activeConversationId
            .flatMapLatest { convId ->
                if (convId.isNullOrBlank()) {
                    flowOf(UiDataState.Success(emptyList()))
                } else {
                    repository.observeMessages(convId)
                        .map<List<ChatMessage>, UiDataState<List<ChatMessage>>> { UiDataState.Success(it) }
                        .catch { error ->
                            if (error is CancellationException) throw error
                            Log.w(TAG, "Error observing messages for $convId", error)
                            emit(UiDataState.Error(error.localizedMessage ?: "Failed to load messages."))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiDataState.Success(emptyList())
            )

    val uiState: StateFlow<UltronUiState> = combine(
        _localState,
        _activeConversationId,
        voiceOutput.playbackState,
        voiceOutput.engineStatus,
        UltronAssistantBus.status
    ) { local, convId, playback, engine, serviceStatus ->
        local.copy(
            activeConversationId = convId,
            playbackState = playback,
            voiceEngineStatus = engine,
            assistantServiceStatus = serviceStatus
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = _localState.value.copy(
            voiceEngineStatus = voiceOutput.engineStatus.value,
            assistantServiceStatus = UltronAssistantBus.status.value
        )
    )

    fun onInputChanged(value: String) {
        _localState.update { it.copy(inputText = value) }
    }

    fun selectConversation(conversation: Conversation) {
        if (conversation.id.isBlank()) return
        generationJob?.cancel()
        pendingFollowUpAfterSpeech = false
        voiceOutput.stop()
        _activeConversationId.value = conversation.id
        val locale = SpeechLocale.fromCode(conversation.languageCode)
        UltronAssistantBus.setPreferredLocale(locale)
        _localState.update {
            it.copy(
                selectedLocale = locale,
                isThinking = false,
                isReceivingReply = false,
                pendingUserMessage = null,
                errorBanner = null
            )
        }
    }

    fun startNewConversation() {
        generationJob?.cancel()
        pendingFollowUpAfterSpeech = false
        voiceOutput.stop()
        _activeConversationId.value = null
        _localState.update {
            it.copy(
                isThinking = false,
                isReceivingReply = false,
                pendingUserMessage = null,
                errorBanner = null
            )
        }
    }

    fun deleteConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        viewModelScope.launch {
            if (_activeConversationId.value == conversationId) {
                generationJob?.cancel()
                pendingFollowUpAfterSpeech = false
                voiceOutput.stop()
                _activeConversationId.value = null
            }
            val result = repository.deleteConversation(conversationId)
            result.onFailure { error ->
                _localState.update {
                    it.copy(
                        errorBanner = ErrorBannerState(
                            message = error.localizedMessage ?: "Unable to delete conversation."
                        )
                    )
                }
            }
        }
    }

    fun setLocale(locale: SpeechLocale) {
        UltronAssistantBus.setPreferredLocale(locale)
        _localState.update { it.copy(selectedLocale = locale) }
        val convId = _activeConversationId.value ?: return
        viewModelScope.launch {
            repository.updateConversationLanguage(convId, locale)
        }
    }

    fun setHandsFreeFollowUp(enabled: Boolean) {
        if (!enabled) pendingFollowUpAfterSpeech = false
        _localState.update { it.copy(handsFreeFollowUpEnabled = enabled) }
    }

    fun toggleAutoSpeak() {
        val nextEnabled = !_localState.value.autoSpeakEnabled
        if (!nextEnabled) pendingFollowUpAfterSpeech = false
        _localState.update { it.copy(autoSpeakEnabled = nextEnabled) }
        voiceOutput.setMuted(!nextEnabled)
    }

    fun stopSpeaking() {
        pendingFollowUpAfterSpeech = false
        voiceOutput.stop()
    }

    fun toggleReplayMessage(message: ChatMessage) {
        pendingFollowUpAfterSpeech = false
        val currentPlayback = voiceOutput.playbackState.value
        if ((currentPlayback.speaking || currentPlayback.synthesizing) &&
            currentPlayback.activeMessageId == message.id
        ) {
            voiceOutput.stop()
        } else {
            voiceOutput.speak(
                text = message.text,
                messageId = message.id.ifBlank { null },
                preferredLocale = _localState.value.selectedLocale
            )
        }
    }

    fun sendCurrentInput() {
        val prompt = _localState.value.inputText.trim()
        if (prompt.isEmpty()) return
        _localState.update { it.copy(inputText = "") }
        sendMessage(prompt = prompt, inputMode = InputMode.TEXT)
    }

    fun sendMessage(prompt: String, inputMode: InputMode = InputMode.TEXT) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        if (_localState.value.isGenerating) return

        pendingFollowUpAfterSpeech = false
        voiceOutput.stop()
        generationJob?.cancel()

        val snapshotHistory = (messagesState.value as? UiDataState.Success)?.data.orEmpty()
        val locale = _localState.value.selectedLocale
        val existingConvId = _activeConversationId.value

        generationJob = viewModelScope.launch {
            _localState.update {
                it.copy(
                    isThinking = true,
                    isReceivingReply = false,
                    pendingUserMessage = if (existingConvId == null) trimmed else null,
                    pendingUserInputMode = inputMode,
                    errorBanner = null
                )
            }

            // 1. Persist user message locally in Room
            val targetConversationId: String = if (existingConvId == null) {
                val createResult = repository.createConversationWithUserMessage(
                    text = trimmed,
                    inputMode = inputMode,
                    locale = locale
                )
                val created = createResult.getOrElse { err ->
                    _localState.update {
                        it.copy(
                            isThinking = false,
                            isReceivingReply = false,
                            pendingUserMessage = null,
                            errorBanner = ErrorBannerState(
                                message = err.localizedMessage ?: "Failed to save your message.",
                                retryPrompt = trimmed,
                                retryInputMode = inputMode
                            )
                        )
                    }
                    return@launch
                }
                _activeConversationId.value = created.conversationId
                _localState.update { it.copy(pendingUserMessage = null) }
                created.conversationId
            } else {
                val appendResult = repository.appendMessage(
                    conversationId = existingConvId,
                    role = MessageRole.USER,
                    text = trimmed,
                    inputMode = inputMode
                )
                if (appendResult.isFailure) {
                    val err = appendResult.exceptionOrNull()
                    _localState.update {
                        it.copy(
                            isThinking = false,
                            isReceivingReply = false,
                            errorBanner = ErrorBannerState(
                                message = err?.localizedMessage ?: "Failed to save your message.",
                                retryPrompt = trimmed,
                                retryInputMode = inputMode
                            )
                        )
                    }
                    return@launch
                }
                existingConvId
            }

            // 2. Ask Gemini for natural bilingual reply + optional structured Android device action
            try {
                val deviceSnapshot = actionRunner.captureSnapshot()
                val aiReply = aiService.generateAssistantReply(
                    history = snapshotHistory,
                    userPrompt = trimmed,
                    preferredLocale = locale,
                    deviceSnapshot = deviceSnapshot,
                    onThinkingProgress = {
                        _localState.update { it.copy(isThinking = false, isReceivingReply = true) }
                    }
                )

                // 3. Execute real Android device action if Gemini requested one
                val actionResult = aiReply.action?.let { actionRunner.execute(it) }
                val baseReply = aiReply.spokenText.trim()
                val finalReply = when {
                    baseReply.isNotEmpty() -> baseReply
                    actionResult?.executed == true -> actionResult.summary
                    else -> ""
                }

                if (finalReply.isBlank()) {
                    _localState.update {
                        it.copy(
                            isThinking = false,
                            isReceivingReply = false,
                            errorBanner = ErrorBannerState(
                                message = "Ultron returned an empty response. Please retry.",
                                retryPrompt = trimmed,
                                retryInputMode = inputMode
                            )
                        )
                    }
                    return@launch
                }

                // 4. Persist assistant reply + executed action badge to Room
                val savedReplyResult = repository.appendMessage(
                    conversationId = targetConversationId,
                    role = MessageRole.ASSISTANT,
                    text = finalReply,
                    inputMode = InputMode.TEXT,
                    actionSummary = actionResult?.summary.orEmpty(),
                    actionSucceeded = if (actionResult?.executed == true) actionResult.succeeded else null
                )
                val savedMessageId = savedReplyResult.getOrNull()
                if (savedReplyResult.isFailure) {
                    Log.e(TAG, "Failed to persist assistant reply", savedReplyResult.exceptionOrNull())
                    _localState.update {
                        it.copy(
                            errorBanner = ErrorBannerState(
                                message = savedReplyResult.exceptionOrNull()?.localizedMessage
                                    ?: "Reply received, but failed to save to history."
                            )
                        )
                    }
                }

                _localState.update {
                    it.copy(
                        isThinking = false,
                        isReceivingReply = false
                    )
                }

                // 5. Speak aloud if Auto-Speak is enabled, queuing follow-up listening for voice turns
                if (_localState.value.autoSpeakEnabled) {
                    val launchedExternalApp = actionResult?.executed == true &&
                        actionResult.succeeded &&
                        aiReply.action?.type !in setOf(
                            com.example.assistant.DeviceActionType.TOGGLE_FLASHLIGHT,
                            com.example.assistant.DeviceActionType.SET_VOLUME,
                            com.example.assistant.DeviceActionType.BATTERY_STATUS,
                            com.example.assistant.DeviceActionType.DEVICE_TIME_DATE
                        )
                    pendingFollowUpAfterSpeech = inputMode == InputMode.VOICE &&
                        _localState.value.handsFreeFollowUpEnabled &&
                        !launchedExternalApp
                    voiceOutput.speak(
                        text = finalReply,
                        messageId = savedMessageId,
                        preferredLocale = locale
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini timed out after failover", e)
                _localState.update {
                    it.copy(
                        isThinking = false,
                        isReceivingReply = false,
                        errorBanner = ErrorBannerState(
                            message = "Response timed out. Please try again.",
                            retryPrompt = trimmed,
                            retryInputMode = inputMode
                        )
                    )
                }
            } catch (e: CancellationException) {
                _localState.update { it.copy(isThinking = false, isReceivingReply = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini failed", e)
                _localState.update {
                    it.copy(
                        isThinking = false,
                        isReceivingReply = false,
                        errorBanner = ErrorBannerState(
                            message = e.localizedMessage ?: "Unable to reach Gemini right now.",
                            retryPrompt = trimmed,
                            retryInputMode = inputMode
                        )
                    )
                }
            }
        }
    }

    fun retryLastFailed() {
        val banner = _localState.value.errorBanner ?: return
        val prompt = banner.retryPrompt
        val mode = banner.retryInputMode
        _localState.update { it.copy(errorBanner = null) }
        if (!prompt.isNullOrBlank()) {
            sendMessage(prompt = prompt, inputMode = mode)
        }
    }

    fun dismissError() {
        _localState.update { it.copy(errorBanner = null) }
    }

    fun dismissVoiceNotice() {
        _localState.update { it.copy(voiceNoticeDismissed = true) }
    }

    fun showSnackbar(message: String) {
        _localState.update { it.copy(snackbarMessage = message) }
    }

    fun consumeSnackbar() {
        _localState.update { it.copy(snackbarMessage = null) }
    }

    fun startListeningUi(pushToTalk: Boolean) {
        pendingFollowUpAfterSpeech = false
        voiceOutput.stop()
        _localState.update {
            it.copy(
                errorBanner = null,
                listeningState = CoreVisualState.Listening(
                    rmsLevel = 0.08f,
                    partialTranscript = "",
                    pushToTalk = pushToTalk,
                    cancelling = false
                )
            )
        }
    }

    fun updateListeningRms(rmsLevel: Float) {
        _localState.update { state ->
            val current = state.listeningState ?: return@update state
            state.copy(listeningState = current.copy(rmsLevel = rmsLevel))
        }
    }

    fun updatePartialTranscript(text: String) {
        _localState.update { state ->
            val current = state.listeningState ?: return@update state
            state.copy(listeningState = current.copy(partialTranscript = text))
        }
    }

    fun updateListeningCancelling(cancelling: Boolean) {
        _localState.update { state ->
            val current = state.listeningState ?: return@update state
            state.copy(listeningState = current.copy(cancelling = cancelling))
        }
    }

    fun endListeningUi() {
        _localState.update { it.copy(listeningState = null) }
    }

    fun onVoiceTranscriptReceived(transcript: String) {
        endListeningUi()
        val trimmed = transcript.trim()
        if (trimmed.isNotEmpty()) {
            sendMessage(prompt = trimmed, inputMode = InputMode.VOICE)
        }
    }

    fun onVoiceInputError(message: String) {
        endListeningUi()
        _localState.update {
            it.copy(errorBanner = ErrorBannerState(message = message))
        }
    }

    override fun onCleared() {
        super.onCleared()
        generationJob?.cancel()
        UltronAssistantBus.setForegroundAudioBusy(false)
        voiceOutput.release()
    }
}
