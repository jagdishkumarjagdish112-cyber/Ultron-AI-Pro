package com.example.assistant

import android.content.Context
import com.example.data.model.SpeechLocale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface AssistantTrigger {
    data class ExecuteCommand(val command: String) : AssistantTrigger
    data object WakeAndListen : AssistantTrigger
}

data class AssistantServiceStatus(
    val running: Boolean = false,
    val listening: Boolean = false,
    val pausedForLock: Boolean = false,
    val pausedForForeground: Boolean = false,
    val busyProcessing: Boolean = false,
    val lastHeardWake: String? = null,
    val errorMessage: String? = null
)

/**
 * Process-wide reactive bridge between MainActivity/UltronViewModel and UltronAssistantService
 * so unlocked background wake listening politely yields the microphone whenever the UI is
 * actively recording or speaking aloud.
 */
object UltronAssistantBus {
    private val _status = MutableStateFlow(AssistantServiceStatus())
    val status: StateFlow<AssistantServiceStatus> = _status.asStateFlow()

    private val _uiForegroundVisible = MutableStateFlow(false)
    val uiForegroundVisible: StateFlow<Boolean> = _uiForegroundVisible.asStateFlow()

    private val _foregroundAudioBusy = MutableStateFlow(false)
    val foregroundAudioBusy: StateFlow<Boolean> = _foregroundAudioBusy.asStateFlow()

    private val _preferredLocale = MutableStateFlow(SpeechLocale.ENGLISH_IN)
    val preferredLocale: StateFlow<SpeechLocale> = _preferredLocale.asStateFlow()

    private val _triggers = MutableSharedFlow<AssistantTrigger>(extraBufferCapacity = 8)
    val triggers: SharedFlow<AssistantTrigger> = _triggers.asSharedFlow()

    fun updateStatus(transform: (AssistantServiceStatus) -> AssistantServiceStatus) {
        _status.value = transform(_status.value)
    }

    fun setUiForegroundVisible(visible: Boolean) {
        _uiForegroundVisible.value = visible
    }

    fun setForegroundAudioBusy(busy: Boolean) {
        _foregroundAudioBusy.value = busy
    }

    fun setPreferredLocale(locale: SpeechLocale) {
        _preferredLocale.value = locale
    }

    fun emitTrigger(trigger: AssistantTrigger): Boolean = _triggers.tryEmit(trigger)
}

object AssistantPreferences {
    private const val PREFS_NAME = "ultron_assistant_prefs"
    private const val KEY_FOLLOW_UP = "hands_free_follow_up"
    private const val KEY_LOCALE = "preferred_locale"

    fun isHandsFreeFollowUpEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FOLLOW_UP, false)

    fun setHandsFreeFollowUpEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FOLLOW_UP, enabled)
            .apply()
    }

    fun getSavedLocale(context: Context): SpeechLocale {
        val code = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LOCALE, SpeechLocale.ENGLISH_IN.code)
        return SpeechLocale.fromCode(code)
    }

    fun saveLocale(context: Context, locale: SpeechLocale) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOCALE, locale.code)
            .apply()
    }
}
