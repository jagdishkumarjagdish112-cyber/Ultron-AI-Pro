package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.assistant.AssistantPreferences
import com.example.assistant.AssistantTrigger
import com.example.assistant.UltronAssistantBus
import com.example.assistant.UltronAssistantService
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.CoreVisualState
import com.example.data.model.InputMode
import com.example.data.model.MessageRole
import com.example.data.model.SpeechLocale
import com.example.data.model.UiDataState
import com.example.data.model.VoiceEngineStatus
import com.example.ui.components.AssistantControlsSheet
import com.example.ui.components.EmptyStandbyHero
import com.example.ui.components.HistorySidebarContent
import com.example.ui.components.MicPermissionRationaleDialog
import com.example.ui.components.StreamingReplyCard
import com.example.ui.components.UltronComposerDock
import com.example.ui.components.UltronCorePanel
import com.example.ui.components.UltronMessageBubble
import com.example.ui.theme.CrimsonBorder
import com.example.ui.theme.SignalAmber
import com.example.viewmodel.ErrorBannerState
import com.example.viewmodel.UltronUiState
import com.example.viewmodel.UltronViewModel
import com.example.voice.AndroidVoiceInputController
import com.example.voice.VoiceInputCallbacks
import kotlinx.coroutines.launch

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun UltronWorkspaceRoute(
    viewModel: UltronViewModel,
    autoListenSignal: Int = 0
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()

    val voiceInputController = remember(context) { AndroidVoiceInputController(context) }
    DisposableEffect(voiceInputController) {
        onDispose { voiceInputController.release() }
    }

    // Track UI foreground visibility so UltronAssistantService hands off wake commands to the live core
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> UltronAssistantBus.setUiForegroundVisible(true)
                Lifecycle.Event.ON_PAUSE -> UltronAssistantBus.setUiForegroundVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            UltronAssistantBus.setUiForegroundVisible(false)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var askedPermissionBefore by remember { mutableStateOf(false) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showAssistantSheet by remember { mutableStateOf(false) }
    var startHandsFreeAfterGrant by remember { mutableStateOf(false) }
    var startWakeServiceAfterGrant by remember { mutableStateOf(false) }

    val wakeEnabledToast = stringResource(R.string.snackbar_wake_enabled)
    val wakeDisabledToast = stringResource(R.string.snackbar_wake_disabled)

    val beginListening: (Boolean) -> Unit = { isPushToTalk ->
        viewModel.startListeningUi(pushToTalk = isPushToTalk)
        voiceInputController.startListening(
            locale = uiState.selectedLocale,
            callbacks = VoiceInputCallbacks(
                onReady = { /* Core already in Listening state */ },
                onRmsLevel = { viewModel.updateListeningRms(it) },
                onPartialResult = { viewModel.updatePartialTranscript(it) },
                onFinalResult = { viewModel.onVoiceTranscriptReceived(it) },
                onError = { viewModel.onVoiceInputError(it) },
                onEnded = { viewModel.endListeningUi() }
            )
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Foreground service still starts with a status notification channel; granting lets Android display controls cleanly.
        UltronAssistantService.start(context)
        viewModel.showSnackbar(wakeEnabledToast)
    }

    val launchWakeServiceSafely: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            UltronAssistantService.start(context)
            viewModel.showSnackbar(wakeEnabledToast)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        askedPermissionBefore = true
        if (granted) {
            showPermissionDialog = false
            if (startWakeServiceAfterGrant) {
                startWakeServiceAfterGrant = false
                launchWakeServiceSafely()
            } else if (startHandsFreeAfterGrant) {
                startHandsFreeAfterGrant = false
                beginListening(false)
            }
        } else {
            startHandsFreeAfterGrant = false
            startWakeServiceAfterGrant = false
            showPermissionDialog = true
        }
    }

    // Handle Android ACTION_ASSIST / VOICE_COMMAND / Quick Settings Tile / Notification tap launches
    LaunchedEffect(autoListenSignal) {
        if (autoListenSignal > 0) {
            hasMicPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMicPermission) {
                if (!uiState.isGenerating && uiState.listeningState == null) {
                    beginListening(false)
                }
            } else {
                showPermissionDialog = true
            }
        }
    }

    // Handle wake-word triggers forwarded from UltronAssistantService while app is visible
    LaunchedEffect(viewModel) {
        UltronAssistantBus.triggers.collect { trigger ->
            when (trigger) {
                is AssistantTrigger.ExecuteCommand -> {
                    viewModel.sendMessage(trigger.command, InputMode.VOICE)
                }
                is AssistantTrigger.WakeAndListen -> {
                    if (hasMicPermission && !uiState.isGenerating && uiState.listeningState == null) {
                        beginListening(false)
                    }
                }
            }
        }
    }

    // Hands-Free Follow-Up conversation loop after Ultron finishes speaking a voice reply
    LaunchedEffect(viewModel) {
        viewModel.followUpListenTrigger.collect {
            if (hasMicPermission && !uiState.isGenerating && uiState.listeningState == null) {
                beginListening(false)
            }
        }
    }

    val permanentlyDenied = !hasMicPermission && askedPermissionBefore &&
        (context.findActivity()?.let { activity ->
            !ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.RECORD_AUDIO
            )
        } ?: false)

    val cancelledMessage = stringResource(R.string.ptt_cancelled)

    UltronWorkspaceScreen(
        uiState = uiState,
        conversationsState = conversationsState,
        messagesState = messagesState,
        hasMicPermission = hasMicPermission,
        onInputChanged = viewModel::onInputChanged,
        onSendClick = viewModel::sendCurrentInput,
        onSendStarterPrompt = { prompt -> viewModel.sendMessage(prompt, InputMode.TEXT) },
        onSelectConversation = { conv ->
            voiceInputController.cancelListening()
            viewModel.selectConversation(conv)
        },
        onNewChat = {
            voiceInputController.cancelListening()
            viewModel.startNewConversation()
        },
        onDeleteConversation = viewModel::deleteConversation,
        onSelectLocale = { locale ->
            AssistantPreferences.saveLocale(context, locale)
            viewModel.setLocale(locale)
        },
        onToggleAutoSpeak = viewModel::toggleAutoSpeak,
        onOpenAssistantControls = { showAssistantSheet = true },
        onStopSpeaking = viewModel::stopSpeaking,
        onToggleReplayMessage = viewModel::toggleReplayMessage,
        onRetryError = viewModel::retryLastFailed,
        onDismissError = viewModel::dismissError,
        onDismissVoiceNotice = viewModel::dismissVoiceNotice,
        onShowSnackbar = viewModel::showSnackbar,
        onConsumeSnackbar = viewModel::consumeSnackbar,
        onRequestMicPermission = {
            hasMicPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMicPermission) {
                beginListening(false)
            } else {
                showPermissionDialog = true
            }
        },
        onStartPushToTalk = { beginListening(true) },
        onStopPushToTalk = { voiceInputController.stopListeningAndCommit() },
        onCancelPushToTalk = {
            voiceInputController.cancelListening()
            viewModel.endListeningUi()
            viewModel.showSnackbar(cancelledMessage)
        },
        onCancellingChanged = viewModel::updateListeningCancelling,
        onTapMicToggle = {
            if (uiState.listeningState != null) {
                voiceInputController.stopListeningAndCommit()
            } else {
                beginListening(false)
            }
        }
    )

    if (showAssistantSheet) {
        AssistantControlsSheet(
            serviceStatus = uiState.assistantServiceStatus,
            handsFreeFollowUpEnabled = uiState.handsFreeFollowUpEnabled,
            onToggleUnlockedWake = { enable ->
                if (enable) {
                    hasMicPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMicPermission) {
                        launchWakeServiceSafely()
                    } else {
                        startWakeServiceAfterGrant = true
                        showAssistantSheet = false
                        showPermissionDialog = true
                    }
                } else {
                    UltronAssistantService.stop(context)
                    viewModel.showSnackbar(wakeDisabledToast)
                }
            },
            onToggleFollowUp = { enabled ->
                AssistantPreferences.setHandsFreeFollowUpEnabled(context, enabled)
                viewModel.setHandsFreeFollowUp(enabled)
            },
            onOpenDefaultAssistantSettings = {
                val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            },
            onRunSampleCommand = { cmd -> viewModel.sendMessage(cmd, InputMode.TEXT) },
            onDismiss = { showAssistantSheet = false }
        )
    }

    if (showPermissionDialog) {
        MicPermissionRationaleDialog(
            permanentlyDenied = permanentlyDenied,
            onAllowClick = {
                showPermissionDialog = false
                if (!startWakeServiceAfterGrant) {
                    startHandsFreeAfterGrant = true
                }
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onOpenSettingsClick = {
                showPermissionDialog = false
                startWakeServiceAfterGrant = false
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            },
            onDismiss = {
                showPermissionDialog = false
                startWakeServiceAfterGrant = false
            }
        )
    }
}

@Composable
fun UltronWorkspaceScreen(
    uiState: UltronUiState,
    conversationsState: UiDataState<List<Conversation>>,
    messagesState: UiDataState<List<ChatMessage>>,
    hasMicPermission: Boolean,
    onInputChanged: (String) -> Unit,
    onSendClick: () -> Unit,
    onSendStarterPrompt: (String) -> Unit,
    onSelectConversation: (Conversation) -> Unit,
    onNewChat: () -> Unit,
    onDeleteConversation: (String) -> Unit,
    onSelectLocale: (SpeechLocale) -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onOpenAssistantControls: () -> Unit = {},
    onStopSpeaking: () -> Unit,
    onToggleReplayMessage: (ChatMessage) -> Unit,
    onRetryError: () -> Unit,
    onDismissError: () -> Unit,
    onDismissVoiceNotice: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    onConsumeSnackbar: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onCancelPushToTalk: () -> Unit,
    onCancellingChanged: (Boolean) -> Unit,
    onTapMicToggle: () -> Unit
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onConsumeSnackbar()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedLayout = maxWidth >= 840.dp

        val mainContent: @Composable (showMenuButton: Boolean) -> Unit = { showMenu ->
            UltronMainPane(
                uiState = uiState,
                messagesState = messagesState,
                showMenuButton = showMenu,
                hasMicPermission = hasMicPermission,
                snackbarHostState = snackbarHostState,
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onNewChat = onNewChat,
                onSelectLocale = onSelectLocale,
                onToggleAutoSpeak = onToggleAutoSpeak,
                onOpenAssistantControls = onOpenAssistantControls,
                onStopSpeaking = onStopSpeaking,
                onToggleReplayMessage = onToggleReplayMessage,
                onInputChanged = onInputChanged,
                onSendClick = onSendClick,
                onSendStarterPrompt = onSendStarterPrompt,
                onRetryError = onRetryError,
                onDismissError = onDismissError,
                onDismissVoiceNotice = onDismissVoiceNotice,
                onShowSnackbar = onShowSnackbar,
                onRequestMicPermission = onRequestMicPermission,
                onStartPushToTalk = onStartPushToTalk,
                onStopPushToTalk = onStopPushToTalk,
                onCancelPushToTalk = onCancelPushToTalk,
                onCancellingChanged = onCancellingChanged,
                onTapMicToggle = onTapMicToggle
            )
        }

        if (isExpandedLayout) {
            // Canonical Supporting Pane layout for tablets & unfolded foldables
            Row(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                HistorySidebarContent(
                    conversationsState = conversationsState,
                    activeConversationId = uiState.activeConversationId,
                    voiceEngineStatus = uiState.voiceEngineStatus,
                    onNewChat = onNewChat,
                    onSelectConversation = onSelectConversation,
                    onDeleteConversation = onDeleteConversation,
                    modifier = Modifier.width(304.dp)
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    mainContent(false)
                }
            }
        } else {
            BackHandler(enabled = drawerState.isOpen) {
                scope.launch { drawerState.close() }
            }
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier.width(304.dp)
                    ) {
                        HistorySidebarContent(
                            conversationsState = conversationsState,
                            activeConversationId = uiState.activeConversationId,
                            voiceEngineStatus = uiState.voiceEngineStatus,
                            onNewChat = {
                                onNewChat()
                                scope.launch { drawerState.close() }
                            },
                            onSelectConversation = { conv ->
                                onSelectConversation(conv)
                                scope.launch { drawerState.close() }
                            },
                            onDeleteConversation = onDeleteConversation
                        )
                    }
                }
            ) {
                mainContent(true)
            }
        }
    }
}

@Composable
private fun UltronMainPane(
    uiState: UltronUiState,
    messagesState: UiDataState<List<ChatMessage>>,
    showMenuButton: Boolean,
    hasMicPermission: Boolean,
    snackbarHostState: SnackbarHostState,
    onOpenDrawer: () -> Unit,
    onNewChat: () -> Unit,
    onSelectLocale: (SpeechLocale) -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onOpenAssistantControls: () -> Unit,
    onStopSpeaking: () -> Unit,
    onToggleReplayMessage: (ChatMessage) -> Unit,
    onInputChanged: (String) -> Unit,
    onSendClick: () -> Unit,
    onSendStarterPrompt: (String) -> Unit,
    onRetryError: () -> Unit,
    onDismissError: () -> Unit,
    onDismissVoiceNotice: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    onRequestMicPermission: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onCancelPushToTalk: () -> Unit,
    onCancellingChanged: (Boolean) -> Unit,
    onTapMicToggle: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val copiedLabel = stringResource(R.string.snackbar_copied)
    val listState = rememberLazyListState()

    val committedMessages = (messagesState as? UiDataState.Success)?.data.orEmpty()
    val hasConversationContent = committedMessages.isNotEmpty() ||
        uiState.pendingUserMessage != null ||
        uiState.isGenerating

    LaunchedEffect(committedMessages.size, uiState.isReceivingReply, uiState.isThinking) {
        if (hasConversationContent) {
            val targetIndex = (committedMessages.size +
                (if (uiState.pendingUserMessage != null) 1 else 0) +
                (if (uiState.isGenerating) 1 else 0) - 1).coerceAtLeast(0)
            listState.animateScrollToItem(targetIndex)
        }
    }

    val background = MaterialTheme.colorScheme.background
    val primaryGlow = MaterialTheme.colorScheme.primary

    Scaffold(
        containerColor = background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            UltronTopCommandBar(
                showMenuButton = showMenuButton,
                selectedLocale = uiState.selectedLocale,
                autoSpeakEnabled = uiState.autoSpeakEnabled,
                wakeStandbyActive = uiState.assistantServiceStatus.running,
                isCoreActive = uiState.coreVisualState !is CoreVisualState.Idle,
                onOpenDrawer = onOpenDrawer,
                onNewChat = onNewChat,
                onSelectLocale = onSelectLocale,
                onToggleAutoSpeak = onToggleAutoSpeak,
                onOpenAssistantControls = onOpenAssistantControls
            )
        },
        bottomBar = {
            UltronComposerDock(
                inputText = uiState.inputText,
                locale = uiState.selectedLocale,
                isGenerating = uiState.isGenerating,
                listeningState = uiState.listeningState,
                hasMicPermission = hasMicPermission,
                onInputChanged = onInputChanged,
                onSendClick = onSendClick,
                onRequestMicPermission = onRequestMicPermission,
                onStartPushToTalk = onStartPushToTalk,
                onStopPushToTalk = onStopPushToTalk,
                onCancelPushToTalk = onCancelPushToTalk,
                onCancellingChanged = onCancellingChanged,
                onTapMicToggle = onTapMicToggle
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to primaryGlow.copy(alpha = 0.08f),
                            0.28f to background,
                            1.0f to background
                        )
                    )
                )
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .align(Alignment.TopCenter),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Active Unlocked Voice Standby Status Pill
                AnimatedVisibility(visible = uiState.assistantServiceStatus.running) {
                    Surface(
                        onClick = onOpenAssistantControls,
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, CrimsonBorder),
                        modifier = Modifier
                            .padding(top = 6.dp, bottom = 2.dp)
                            .testTag("wake_standby_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Hearing,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (uiState.assistantServiceStatus.pausedForLock) {
                                    stringResource(R.string.assistant_state_paused_lock)
                                } else {
                                    stringResource(R.string.assistant_banner_active)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // Non-blocking ElevenLabs fallback / setup notice
                AnimatedVisibility(visible = uiState.showVoiceSetupNotice) {
                    val status = uiState.voiceEngineStatus as? VoiceEngineStatus.FallbackDeviceTts
                    if (status != null) {
                        VoiceNoticeBanner(
                            keysMissing = status.keysMissing,
                            reason = status.reason,
                            onDismiss = onDismissVoiceNotice
                        )
                    }
                }

                // Transparent Error Banner with Retry
                AnimatedVisibility(visible = uiState.errorBanner != null) {
                    uiState.errorBanner?.let { banner ->
                        ErrorBanner(
                            banner = banner,
                            onRetry = onRetryError,
                            onDismiss = onDismissError
                        )
                    }
                }

                val handleCoreTap: () -> Unit = {
                    if (!uiState.isGenerating) {
                        if (hasMicPermission) {
                            onTapMicToggle()
                        } else {
                            onRequestMicPermission()
                        }
                    }
                }

                // Pinned compact core header during active conversations
                if (hasConversationContent) {
                    UltronCorePanel(
                        coreState = uiState.coreVisualState,
                        voiceEngineStatus = uiState.voiceEngineStatus,
                        compact = true,
                        onStopSpeaking = onStopSpeaking,
                        onCoreTap = handleCoreTap
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }

                // Messages Feed or Zero-State Standby Core + Starter Prompts
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        messagesState is UiDataState.Error -> {
                            Text(
                                text = messagesState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp)
                            )
                        }
                        !hasConversationContent -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
                            ) {
                                item(key = "standby_core") {
                                    UltronCorePanel(
                                        coreState = uiState.coreVisualState,
                                        voiceEngineStatus = uiState.voiceEngineStatus,
                                        compact = false,
                                        onStopSpeaking = onStopSpeaking,
                                        onCoreTap = handleCoreTap
                                    )
                                }
                                item(key = "empty_hero") {
                                    EmptyStandbyHero(onPromptSelected = onSendStarterPrompt)
                                }
                            }
                        }
                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("chat_messages_list"),
                                contentPadding = PaddingValues(top = 10.dp, bottom = 18.dp)
                            ) {
                                items(
                                    items = committedMessages,
                                    key = { msg -> msg.id.ifBlank { "${msg.role}_${msg.text.hashCode()}" } }
                                ) { message ->
                                    val isActive = uiState.playbackState.activeMessageId == message.id &&
                                        message.id.isNotBlank()
                                    UltronMessageBubble(
                                        message = message,
                                        isSpeakingThisMessage = isActive && uiState.playbackState.speaking,
                                        isSynthesizingThisMessage = isActive && uiState.playbackState.synthesizing,
                                        onToggleReplay = { onToggleReplayMessage(message) },
                                        onCopy = {
                                            clipboard.setText(AnnotatedString(message.text))
                                            onShowSnackbar(copiedLabel)
                                        }
                                    )
                                }

                                val pendingUser = uiState.pendingUserMessage
                                if (pendingUser != null) {
                                    item(key = "pending_user") {
                                        UltronMessageBubble(
                                            message = ChatMessage(
                                                id = "pending_user",
                                                role = MessageRole.USER.raw,
                                                text = pendingUser,
                                                inputMode = uiState.pendingUserInputMode.raw
                                            ),
                                            isSpeakingThisMessage = false,
                                            isSynthesizingThisMessage = false,
                                            onToggleReplay = {},
                                            onCopy = {}
                                        )
                                    }
                                }

                                if (uiState.isGenerating) {
                                    item(key = "streaming_reply") {
                                        StreamingReplyCard(
                                            text = "",
                                            isThinking = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UltronTopCommandBar(
    showMenuButton: Boolean,
    selectedLocale: SpeechLocale,
    autoSpeakEnabled: Boolean,
    wakeStandbyActive: Boolean,
    isCoreActive: Boolean,
    onOpenDrawer: () -> Unit,
    onNewChat: () -> Unit,
    onSelectLocale: (SpeechLocale) -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onOpenAssistantControls: () -> Unit
) {
    val dotColor = if (isCoreActive || wakeStandbyActive) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)

    Surface(
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showMenuButton) {
                    IconButton(
                        onClick = onOpenDrawer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Menu,
                            contentDescription = stringResource(R.string.cd_open_history),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(12.dp))
                }

                // Wordmark + live status dot
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Canvas(modifier = Modifier.size(8.dp)) {
                        drawCircle(color = dotColor)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.auth_brand_wordmark),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                // EN / हि Bilingual Voice Toggle Pill
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.padding(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LocaleSegment(
                            label = stringResource(R.string.lang_en_short),
                            selected = selectedLocale == SpeechLocale.ENGLISH_IN,
                            tag = "language_toggle_en",
                            onClick = { onSelectLocale(SpeechLocale.ENGLISH_IN) }
                        )
                        LocaleSegment(
                            label = stringResource(R.string.lang_hi_short),
                            selected = selectedLocale == SpeechLocale.HINDI_IN,
                            tag = "language_toggle_hi",
                            onClick = { onSelectLocale(SpeechLocale.HINDI_IN) }
                        )
                    }
                }

                IconButton(
                    onClick = onOpenAssistantControls,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("assistant_controls_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Hearing,
                        contentDescription = stringResource(R.string.cd_assistant_controls),
                        tint = if (wakeStandbyActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp)
                    )
                }

                IconButton(
                    onClick = onToggleAutoSpeak,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("auto_speak_toggle")
                ) {
                    Icon(
                        imageVector = if (autoSpeakEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = stringResource(
                            if (autoSpeakEnabled) R.string.cd_auto_speak_on else R.string.cd_auto_speak_off
                        ),
                        tint = if (autoSpeakEnabled) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onNewChat,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("top_new_chat_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddComment,
                        contentDescription = stringResource(R.string.cd_new_chat),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun LocaleSegment(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        modifier = Modifier.testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun VoiceNoticeBanner(
    keysMissing: Boolean,
    reason: String,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("voice_fallback_banner")
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = SignalAmber,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (keysMissing) {
                    stringResource(R.string.voice_notice_missing_keys)
                } else {
                    stringResource(R.string.voice_notice_fallback_reason, reason)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("dismiss_voice_notice_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.action_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    banner: ErrorBannerState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, CrimsonBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("error_banner")
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = banner.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            if (!banner.retryPrompt.isNullOrBlank()) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.testTag("error_retry_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_retry),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("error_dismiss_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.action_dismiss),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
