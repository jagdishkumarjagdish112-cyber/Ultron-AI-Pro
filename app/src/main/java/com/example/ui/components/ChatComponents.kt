package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ChatMessage
import com.example.data.model.CoreVisualState
import com.example.data.model.InputMode
import com.example.data.model.MessageRole
import com.example.data.model.SpeechLocale
import com.example.ui.theme.CrimsonBorder
import com.example.ui.theme.SignalAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatMessageTime(timestampMs: Long): String {
    val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    return formatter.format(Date(timestampMs))
}

@Composable
fun UltronMessageBubble(
    message: ChatMessage,
    isSpeakingThisMessage: Boolean,
    isSynthesizingThisMessage: Boolean,
    onToggleReplay: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUser = message.parsedRole() == MessageRole.USER
    val isVoiceInput = message.parsedInputMode() == InputMode.VOICE
    val timeLabel = formatMessageTime(message.createdAtMs)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (isUser) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 6.dp,
                    bottomStart = 18.dp,
                    bottomEnd = 18.dp
                ),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, CrimsonBorder),
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(0.84f)
                    .testTag("user_message_bubble")
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.role_user),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            if (isVoiceInput) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Outlined.Mic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = stringResource(R.string.badge_voice),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        Text(
                            text = timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        } else {
            val activeAudio = isSpeakingThisMessage || isSynthesizingThisMessage
            Surface(
                shape = RoundedCornerShape(
                    topStart = 6.dp,
                    topEnd = 18.dp,
                    bottomStart = 18.dp,
                    bottomEnd = 18.dp
                ),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (activeAudio) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.outline
                    }
                ),
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(0.92f)
                    .testTag("assistant_message_bubble")
            ) {
                Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                    // Left precision crimson accent bar
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(
                                if (activeAudio) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            )
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.role_assistant),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                if (isSpeakingThisMessage) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Filled.GraphicEq,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            Text(
                                text = timeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (message.actionSummary.isNotBlank()) {
                            val succeeded = message.actionSucceeded != false
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (succeeded) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                                } else {
                                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f)
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (succeeded) CrimsonBorder else SignalAmber.copy(alpha = 0.6f)
                                ),
                                modifier = Modifier
                                    .padding(top = 6.dp, bottom = 2.dp, end = 6.dp)
                                    .testTag("message_action_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (succeeded) Icons.Outlined.Bolt else Icons.Outlined.Info,
                                        contentDescription = null,
                                        tint = if (succeeded) MaterialTheme.colorScheme.secondary else SignalAmber,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = message.actionSummary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 6.dp)
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onToggleReplay,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("replay_message_button")
                            ) {
                                when {
                                    isSynthesizingThisMessage -> CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        strokeWidth = 2.dp
                                    )
                                    isSpeakingThisMessage -> Icon(
                                        imageVector = Icons.Filled.Stop,
                                        contentDescription = stringResource(R.string.cd_stop_message),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                    else -> Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                                        contentDescription = stringResource(R.string.cd_replay_message),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = onCopy,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("copy_message_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = stringResource(R.string.cd_copy_message),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StreamingReplyCard(
    text: String,
    isThinking: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "streaming_indicator")
    val cursorAlpha by infinite.animateFloat(
        initialValue = 0.15f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(520, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cursor_alpha"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 6.dp,
                topEnd = 18.dp,
                bottomStart = 18.dp,
                bottomEnd = 18.dp
            ),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(0.92f)
                .testTag("streaming_reply_card")
        ) {
            Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary)
                )
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        text = stringResource(R.string.role_assistant),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (isThinking && text.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ThinkingPulseDots()
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.thinking_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = if (cursorAlpha > 0.5f) "$text▍" else "$text ",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThinkingPulseDots() {
    val infinite = rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (i in 0 until 3) {
            val alpha by infinite.animateFloat(
                initialValue = 0.2f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 600,
                        delayMillis = i * 160,
                        easing = FastOutSlowInEasing
                    ),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot_$i"
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha))
            )
        }
    }
}

@Composable
fun EmptyStandbyHero(
    onPromptSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val chip1Label = stringResource(R.string.prompt_chip_1_label)
    val chip1Text = stringResource(R.string.prompt_chip_1_text)
    val chip2Label = stringResource(R.string.prompt_chip_2_label)
    val chip2Text = stringResource(R.string.prompt_chip_2_text)
    val chip3Label = stringResource(R.string.prompt_chip_3_label)
    val chip3Text = stringResource(R.string.prompt_chip_3_text)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.empty_greeting),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.empty_subgreeting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))

        StarterPromptCard(
            icon = Icons.Outlined.AutoAwesome,
            title = chip1Label,
            subtitle = chip1Text,
            tag = "starter_prompt_en",
            onClick = { onPromptSelected(chip1Text) }
        )
        Spacer(modifier = Modifier.height(10.dp))
        StarterPromptCard(
            icon = Icons.Outlined.Translate,
            title = chip2Label,
            subtitle = chip2Text,
            tag = "starter_prompt_hi",
            onClick = { onPromptSelected(chip2Text) }
        )
        Spacer(modifier = Modifier.height(10.dp))
        StarterPromptCard(
            icon = Icons.Outlined.Mic,
            title = chip3Label,
            subtitle = chip3Text,
            tag = "starter_prompt_hinglish",
            onClick = { onPromptSelected(chip3Text) }
        )
    }
}

@Composable
private fun StarterPromptCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, CrimsonBorder),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun UltronComposerDock(
    inputText: String,
    locale: SpeechLocale,
    isGenerating: Boolean,
    listeningState: CoreVisualState.Listening?,
    hasMicPermission: Boolean,
    onInputChanged: (String) -> Unit,
    onSendClick: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onCancelPushToTalk: () -> Unit,
    onCancellingChanged: (Boolean) -> Unit,
    onTapMicToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isListening = listeningState != null
    val isCancelling = listeningState?.cancelling == true
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val cancelDragPx = with(density) { 72.dp.toPx() }

    val latestHasPermission by rememberUpdatedState(hasMicPermission)
    val latestIsListening by rememberUpdatedState(isListening)
    val latestIsGenerating by rememberUpdatedState(isGenerating)
    val latestOnRequestPermission by rememberUpdatedState(onRequestMicPermission)
    val latestOnStartPtt by rememberUpdatedState(onStartPushToTalk)
    val latestOnStopPtt by rememberUpdatedState(onStopPushToTalk)
    val latestOnCancelPtt by rememberUpdatedState(onCancelPushToTalk)
    val latestOnCancellingChanged by rememberUpdatedState(onCancellingChanged)
    val latestOnTapToggle by rememberUpdatedState(onTapMicToggle)

    val micScale by animateFloatAsState(
        targetValue = when {
            isCancelling -> 0.94f
            isListening -> 1.12f + (listeningState?.rmsLevel ?: 0f) * 0.08f
            else -> 1.0f
        },
        animationSpec = tween(140),
        label = "mic_scale"
    )

    val placeholderText = stringResource(
        if (locale == SpeechLocale.HINDI_IN) R.string.composer_placeholder_hi
        else R.string.composer_placeholder_en
    )
    val micCd = stringResource(R.string.cd_mic_button)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Live partial transcript pill while listening
        AnimatedVisibility(
            visible = isListening,
            enter = fadeIn(tween(150)) + expandVertically(),
            exit = fadeOut(tween(150)) + shrinkVertically()
        ) {
            val activeState = listeningState
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isCancelling) MaterialTheme.colorScheme.tertiaryContainer
                else MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(
                    1.dp,
                    if (isCancelling) SignalAmber else MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .padding(bottom = 10.dp)
                    .testTag("live_transcript_banner")
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                isCancelling -> stringResource(R.string.core_status_cancel_hint)
                                activeState?.pushToTalk == true -> stringResource(R.string.core_status_listening)
                                else -> stringResource(R.string.core_status_listening_tap)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isCancelling) SignalAmber else MaterialTheme.colorScheme.secondary
                        )
                        if (activeState?.pushToTalk == true && !isCancelling) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.KeyboardArrowUp,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.core_status_cancel_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = activeState?.partialTranscript?.ifBlank {
                            stringResource(R.string.ptt_listening_placeholder)
                        } ?: stringResource(R.string.ptt_listening_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = onInputChanged,
                enabled = !isListening,
                placeholder = {
                    Text(
                        text = placeholderText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                singleLine = false,
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    disabledBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (inputText.isNotBlank() && !isGenerating) onSendClick()
                    }
                ),
                trailingIcon = {
                    if (inputText.isNotBlank()) {
                        IconButton(
                            onClick = onSendClick,
                            enabled = !isGenerating,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("send_message_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.cd_send_message),
                                tint = if (!isGenerating) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_input_field")
            )

            // Push-to-Talk & Tap-to-Talk Glowing Crimson Microphone Button
            Surface(
                shape = CircleShape,
                color = when {
                    isCancelling -> SignalAmber
                    isListening -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.primaryContainer
                },
                border = BorderStroke(
                    width = if (isListening) 2.dp else 1.5.dp,
                    color = if (isCancelling) SignalAmber else MaterialTheme.colorScheme.primary
                ),
                shadowElevation = if (isListening) 10.dp else 2.dp,
                modifier = Modifier
                    .size(56.dp)
                    .scale(micScale)
                    .clip(CircleShape)
                    .semantics {
                        contentDescription = micCd
                        role = Role.Button
                        onClick {
                            if (!latestHasPermission) {
                                latestOnRequestPermission()
                            } else if (!latestIsGenerating) {
                                latestOnTapToggle()
                            }
                            true
                        }
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (latestIsGenerating) return@awaitEachGesture

                            if (!latestHasPermission) {
                                // Wait for release before triggering permission dialog
                                do {
                                    val event = awaitPointerEvent()
                                } while (event.changes.any { it.pressed })
                                latestOnRequestPermission()
                                return@awaitEachGesture
                            }

                            // If already listening in tap-to-talk mode, stop on release
                            if (latestIsListening) {
                                do {
                                    val event = awaitPointerEvent()
                                } while (event.changes.any { it.pressed })
                                latestOnTapToggle()
                                return@awaitEachGesture
                            }

                            val downTime = System.currentTimeMillis()
                            val startY = down.position.y
                            var startedPtt = false
                            var cancelling = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break

                                val elapsed = System.currentTimeMillis() - downTime
                                if (!startedPtt && elapsed >= 220L && change.pressed) {
                                    startedPtt = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestOnStartPtt()
                                }

                                if (startedPtt && change.pressed) {
                                    val dy = startY - change.position.y
                                    val shouldCancel = dy > cancelDragPx
                                    if (shouldCancel != cancelling) {
                                        cancelling = shouldCancel
                                        latestOnCancellingChanged(shouldCancel)
                                    }
                                }

                                if (!change.pressed) {
                                    if (startedPtt) {
                                        if (cancelling) {
                                            latestOnCancelPtt()
                                        } else {
                                            latestOnStopPtt()
                                        }
                                    } else {
                                        // Quick tap toggles hands-free dictation mode
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        latestOnTapToggle()
                                    }
                                    break
                                }
                            }
                        }
                    }
                    .testTag("mic_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isListening && !listeningState.pushToTalk) {
                            Icons.Filled.Stop
                        } else {
                            Icons.Filled.Mic
                        },
                        contentDescription = null,
                        tint = if (isCancelling) MaterialTheme.colorScheme.onTertiary
                        else MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(25.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.ptt_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            textAlign = TextAlign.Center
        )
    }
}
