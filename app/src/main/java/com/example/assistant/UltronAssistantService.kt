package com.example.assistant

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.FirebaseGeminiChatService
import com.example.data.model.InputMode
import com.example.data.model.MessageRole
import com.example.data.repository.RoomChatRepository
import com.example.voice.AndroidVoiceOutputController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "UltronAssistantService"
private const val CHANNEL_ID = "ultron_hands_free_channel"
private const val NOTIFICATION_ID = 4101

/**
 * Play-compliant microphone foreground service that listens for the "Hello Ultron" / "Hey Ultron"
 * wake phrase ONLY while the phone is unlocked and interactive.
 *
 * - Automatically pauses listening when the screen locks/turns off (ACTION_SCREEN_OFF).
 * - Automatically resumes listening when the user unlocks the phone (ACTION_USER_PRESENT).
 * - Automatically yields the microphone while MainActivity is recording or speaking aloud.
 * - Executes voice commands either via MainActivity (when visible) or directly in the background
 *   using Gemini, AndroidDeviceActionExecutor, ElevenLabs/Android TTS, and Room history.
 */
class UltronAssistantService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var keyguardManager: KeyguardManager
    private lateinit var powerManager: PowerManager
    private lateinit var repository: RoomChatRepository
    private lateinit var actionExecutor: AndroidDeviceActionExecutor
    private lateinit var aiService: FirebaseGeminiChatService
    private lateinit var voiceOutput: AndroidVoiceOutputController

    private var speechRecognizer: SpeechRecognizer? = null
    private var receiverRegistered = false
    private var isStopping = false
    private var isListeningNow = false
    private var awaitingDirectCommand = false
    private var consecutiveErrors = 0
    private var backgroundConversationId: String? = null
    private var commandJob: Job? = null
    private var restartRunnable: Runnable? = null

    private val screenUnlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    Log.d(TAG, "Screen turned off — pausing Ultron wake listener.")
                    awaitingDirectCommand = false
                    stopRecognizerInternal()
                    UltronAssistantBus.updateStatus {
                        it.copy(listening = false, pausedForLock = true)
                    }
                    updateNotification(getString(R.string.notif_status_paused_locked))
                }
                Intent.ACTION_USER_PRESENT -> {
                    Log.d(TAG, "Device unlocked — resuming Ultron wake listener.")
                    consecutiveErrors = 0
                    UltronAssistantBus.updateStatus {
                        it.copy(pausedForLock = false, errorMessage = null)
                    }
                    updateNotification(getString(R.string.notif_status_ready))
                    scheduleRestart(delayMs = 550L)
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (isDeviceUnlockedAndInteractive() && !isListeningNow && commandJob?.isActive != true) {
                        UltronAssistantBus.updateStatus { it.copy(pausedForLock = false) }
                        scheduleRestart(delayMs = 600L)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (com.google.firebase.FirebaseApp.getApps(this).isEmpty()) {
            com.example.firebase.configureAppCheck(this, null)
        }
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        repository = RoomChatRepository(applicationContext)
        actionExecutor = AndroidDeviceActionExecutor(applicationContext)
        aiService = FirebaseGeminiChatService()
        voiceOutput = AndroidVoiceOutputController(context = applicationContext)

        createNotificationChannel()
        observeForegroundCoordination()
        registerScreenReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceCleanly()
                return START_NOT_STICKY
            }
            ACTION_SPEAK_NOW -> {
                if (hasMicPermission()) {
                    startAsMicrophoneForeground(getString(R.string.notif_status_listening_command))
                    awaitingDirectCommand = true
                    stopRecognizerInternal()
                    scheduleRestart(delayMs = 150L)
                    return START_STICKY
                }
            }
        }

        if (!hasMicPermission()) {
            UltronAssistantBus.updateStatus {
                AssistantServiceStatus(
                    running = false,
                    errorMessage = getString(R.string.assistant_error_no_mic_permission)
                )
            }
            stopSelf()
            return START_NOT_STICKY
        }

        if (!SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
            UltronAssistantBus.updateStatus {
                AssistantServiceStatus(
                    running = false,
                    errorMessage = getString(R.string.speech_unavailable)
                )
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val unlocked = isDeviceUnlockedAndInteractive()
        val initialStatus = if (unlocked) {
            getString(R.string.notif_status_ready)
        } else {
            getString(R.string.notif_status_paused_locked)
        }
        startAsMicrophoneForeground(initialStatus)

        UltronAssistantBus.updateStatus {
            it.copy(
                running = true,
                pausedForLock = !unlocked,
                errorMessage = null
            )
        }

        if (unlocked) {
            scheduleRestart(delayMs = 300L)
        }
        return START_STICKY
    }

    private fun startAsMicrophoneForeground(contentText: String) {
        val notification = buildNotification(contentText)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        } catch (e: Exception) {
            Log.e(TAG, "Unable to enter microphone foreground mode: ${e.message}")
            UltronAssistantBus.updateStatus {
                AssistantServiceStatus(
                    running = false,
                    errorMessage = e.localizedMessage ?: "Cannot start microphone standby service."
                )
            }
            stopSelf()
        }
    }

    private fun observeForegroundCoordination() {
        serviceScope.launch {
            UltronAssistantBus.foregroundAudioBusy.collect { busy ->
                if (isStopping) return@collect
                if (busy) {
                    stopRecognizerInternal()
                    voiceOutput.stop()
                    UltronAssistantBus.updateStatus {
                        it.copy(listening = false, pausedForForeground = true)
                    }
                } else {
                    UltronAssistantBus.updateStatus { it.copy(pausedForForeground = false) }
                    if (isDeviceUnlockedAndInteractive() && commandJob?.isActive != true) {
                        scheduleRestart(delayMs = 500L)
                    }
                }
            }
        }
    }

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenUnlockReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun isDeviceUnlockedAndInteractive(): Boolean =
        powerManager.isInteractive && !keyguardManager.isKeyguardLocked

    private fun scheduleRestart(delayMs: Long) {
        if (isStopping) return
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        val task = Runnable {
            restartRunnable = null
            beginWakeListenCycle()
        }
        restartRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    private fun beginWakeListenCycle() {
        if (isStopping || isListeningNow) return
        if (!hasMicPermission()) {
            stopServiceCleanly()
            return
        }
        if (!isDeviceUnlockedAndInteractive()) {
            UltronAssistantBus.updateStatus { it.copy(listening = false, pausedForLock = true) }
            updateNotification(getString(R.string.notif_status_paused_locked))
            return
        }
        if (UltronAssistantBus.foregroundAudioBusy.value || commandJob?.isActive == true) {
            return
        }

        stopRecognizerInternal()

        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext)
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListeningNow = true
                    UltronAssistantBus.updateStatus {
                        it.copy(
                            running = true,
                            listening = true,
                            pausedForLock = false,
                            pausedForForeground = false,
                            errorMessage = null
                        )
                    }
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    isListeningNow = false
                }

                override fun onError(error: Int) {
                    isListeningNow = false
                    UltronAssistantBus.updateStatus { it.copy(listening = false) }
                    if (isStopping) return

                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        UltronAssistantBus.updateStatus {
                            it.copy(errorMessage = getString(R.string.assistant_error_no_mic_permission))
                        }
                        stopServiceCleanly()
                        return
                    }

                    // If awaiting direct command timed out, drop back quietly to wake-word standby
                    if (awaitingDirectCommand &&
                        (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    ) {
                        awaitingDirectCommand = false
                        updateNotification(getString(R.string.notif_status_ready))
                    }

                    val isBenignSilence = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    consecutiveErrors = if (isBenignSilence) 0 else (consecutiveErrors + 1).coerceAtMost(6)
                    val backoffMs = when {
                        isBenignSilence -> 350L
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1_200L
                        else -> (1_000L * (1 shl (consecutiveErrors - 1).coerceAtMost(4))).coerceAtMost(12_000L)
                    }
                    if (isDeviceUnlockedAndInteractive() && !UltronAssistantBus.foregroundAudioBusy.value) {
                        scheduleRestart(backoffMs)
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListeningNow = false
                    consecutiveErrors = 0
                    UltronAssistantBus.updateStatus { it.copy(listening = false) }
                    if (isStopping) return

                    val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val best = candidates.firstOrNull()?.trim().orEmpty()

                    if (awaitingDirectCommand) {
                        awaitingDirectCommand = false
                        if (best.isNotEmpty()) {
                            handleDetectedCommand(best)
                            return
                        }
                        updateNotification(getString(R.string.notif_status_ready))
                        scheduleRestart(400L)
                        return
                    }

                    val detection = candidates
                        .map { WakeWordDetector.detect(it) }
                        .firstOrNull { it.detected }

                    if (detection != null) {
                        UltronAssistantBus.updateStatus { it.copy(lastHeardWake = best) }
                        if (detection.trailingCommand.isNotEmpty()) {
                            handleDetectedCommand(detection.trailingCommand)
                        } else {
                            handleWakeOnly()
                        }
                    } else if (isDeviceUnlockedAndInteractive() && !UltronAssistantBus.foregroundAudioBusy.value) {
                        scheduleRestart(350L)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val locale = UltronAssistantBus.preferredLocale.value
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.code)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, locale.code)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            speechRecognizer = recognizer
            recognizer.startListening(intent)
        } catch (e: Exception) {
            isListeningNow = false
            Log.w(TAG, "Wake listener restart failed: ${e.message}")
            scheduleRestart(2_500L)
        }
    }

    private fun handleWakeOnly() {
        if (UltronAssistantBus.uiForegroundVisible.value) {
            UltronAssistantBus.emitTrigger(AssistantTrigger.WakeAndListen)
            return
        }
        // User is on Home screen / another app: transition immediately to 1-turn active command listen
        awaitingDirectCommand = true
        updateNotification(getString(R.string.notif_status_listening_command))
        scheduleRestart(delayMs = 200L)
    }

    private fun handleDetectedCommand(command: String) {
        if (UltronAssistantBus.uiForegroundVisible.value) {
            UltronAssistantBus.emitTrigger(AssistantTrigger.ExecuteCommand(command))
            return
        }

        // Execute right in the background while user is unlocked on Home screen / another app
        stopRecognizerInternal()
        commandJob?.cancel()
        commandJob = serviceScope.launch {
            UltronAssistantBus.updateStatus { it.copy(busyProcessing = true, listening = false) }
            updateNotification(getString(R.string.notif_status_processing, command.take(40)))
            val locale = UltronAssistantBus.preferredLocale.value

            try {
                val convId = ensureBackgroundConversation(command, locale.code)
                val snapshot = actionExecutor.captureSnapshot()
                val aiReply = aiService.generateAssistantReply(
                    history = emptyList(),
                    userPrompt = command,
                    preferredLocale = locale,
                    deviceSnapshot = snapshot
                )

                val actionResult = aiReply.action?.let { actionExecutor.execute(it) }
                val finalSpoken = aiReply.spokenText.ifBlank {
                    actionResult?.summary ?: getString(R.string.error_empty_response)
                }

                if (convId != null) {
                    repository.appendMessage(
                        conversationId = convId,
                        role = MessageRole.ASSISTANT,
                        text = finalSpoken,
                        inputMode = InputMode.VOICE,
                        actionSummary = actionResult?.summary.orEmpty(),
                        actionSucceeded = if (actionResult?.executed == true) actionResult.succeeded else null
                    )
                }

                updateNotification(finalSpoken.take(110))
                voiceOutput.speak(text = finalSpoken, messageId = null, preferredLocale = locale)

                // Wait briefly until TTS starts/finishes (capped) so Ultron never hears its own voice
                delay(450L)
                var waitedMs = 0L
                while (waitedMs < 25_000L) {
                    val pb = voiceOutput.playbackState.value
                    if (!pb.speaking && !pb.synthesizing) break
                    delay(250L)
                    waitedMs += 250L
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Background voice command failed", e)
                val errText = e.localizedMessage ?: getString(R.string.error_generic_ai)
                updateNotification(errText.take(100))
                delay(1_800L)
            } finally {
                UltronAssistantBus.updateStatus { it.copy(busyProcessing = false) }
                if (!isStopping) {
                    if (isDeviceUnlockedAndInteractive()) {
                        updateNotification(getString(R.string.notif_status_ready))
                        if (!UltronAssistantBus.foregroundAudioBusy.value) {
                            scheduleRestart(delayMs = 550L)
                        }
                    } else {
                        updateNotification(getString(R.string.notif_status_paused_locked))
                    }
                }
            }
        }
    }

    private suspend fun ensureBackgroundConversation(command: String, localeCode: String): String? {
        val locale = com.example.data.model.SpeechLocale.fromCode(localeCode)
        val existingId = backgroundConversationId
        if (existingId != null) {
            val stillExists = repository.observeConversations().first().any { it.id == existingId }
            if (stillExists) {
                repository.appendMessage(
                    conversationId = existingId,
                    role = MessageRole.USER,
                    text = command,
                    inputMode = InputMode.VOICE
                )
                return existingId
            }
        }
        val created = repository.createConversationWithUserMessage(
            text = command,
            inputMode = InputMode.VOICE,
            locale = locale
        ).getOrNull()
        backgroundConversationId = created?.conversationId
        return created?.conversationId
    }

    private fun stopRecognizerInternal() {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
        isListeningNow = false
        speechRecognizer?.let { r ->
            try {
                r.cancel()
                r.destroy()
            } catch (_: Exception) {
            }
        }
        speechRecognizer = null
    }

    private fun stopServiceCleanly() {
        isStopping = true
        commandJob?.cancel()
        stopRecognizerInternal()
        voiceOutput.stop()
        UltronAssistantBus.updateStatus { AssistantServiceStatus(running = false) }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(text: String) {
        if (isStopping) return
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_AUTO_LISTEN, true)
        }
        val openPending = PendingIntent.getActivity(
            this,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val speakIntent = Intent(this, UltronAssistantService::class.java).apply {
            action = ACTION_SPEAK_NOW
        }
        val speakPending = PendingIntent.getService(
            this,
            11,
            speakIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, UltronAssistantService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            12,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ultron_tile)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.notif_action_speak), speakPending)
            .addAction(0, getString(R.string.notif_action_stop), stopPending)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isStopping = true
        commandJob?.cancel()
        stopRecognizerInternal()
        voiceOutput.release()
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenUnlockReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        UltronAssistantBus.updateStatus { AssistantServiceStatus(running = false) }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.assistant.ACTION_START"
        const val ACTION_STOP = "com.example.assistant.ACTION_STOP"
        const val ACTION_SPEAK_NOW = "com.example.assistant.ACTION_SPEAK_NOW"

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, UltronAssistantService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, UltronAssistantService::class.java).apply {
                action = ACTION_STOP
            }
            context.applicationContext.stopService(intent)
        }
    }
}
