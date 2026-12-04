package com.example.data.repository

import android.content.Context
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.UltronChatDao
import com.example.data.local.UltronDatabase
import com.example.data.model.ChatMessage
import com.example.data.model.ChatStorageBounds
import com.example.data.model.Conversation
import com.example.data.model.InputMode
import com.example.data.model.MessageRole
import com.example.data.model.SpeechLocale
import com.example.voice.SpeechTextUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class CreatedMessageRef(
    val conversationId: String,
    val messageId: String
)

interface ChatRepository {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeMessages(conversationId: String): Flow<List<ChatMessage>>
    suspend fun createConversationWithUserMessage(
        text: String,
        inputMode: InputMode,
        locale: SpeechLocale
    ): Result<CreatedMessageRef>
    suspend fun appendMessage(
        conversationId: String,
        role: MessageRole,
        text: String,
        inputMode: InputMode,
        actionSummary: String = "",
        actionSucceeded: Boolean? = null
    ): Result<String>
    suspend fun updateConversationLanguage(
        conversationId: String,
        locale: SpeechLocale
    ): Result<Unit>
    suspend fun deleteConversation(
        conversationId: String
    ): Result<Unit>
}

class RoomChatRepository(
    private val dao: UltronChatDao
) : ChatRepository {

    constructor(context: Context) : this(
        UltronDatabase.getInstance(context).chatDao()
    )

    override fun observeConversations(): Flow<List<Conversation>> =
        dao.observeConversations().map { rows -> rows.map { it.toModel() } }

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(conversationId).map { rows -> rows.map { it.toModel() } }

    override suspend fun createConversationWithUserMessage(
        text: String,
        inputMode: InputMode,
        locale: SpeechLocale
    ): Result<CreatedMessageRef> = try {
        val trimmed = text.trim().take(ChatStorageBounds.MAX_MESSAGE_LENGTH)
        require(trimmed.isNotEmpty()) { "Message text cannot be blank." }

        val now = System.currentTimeMillis()
        val convId = UUID.randomUUID().toString()
        val msgId = UUID.randomUUID().toString()
        val title = SpeechTextUtils.buildConversationTitle(trimmed)
            .take(ChatStorageBounds.MAX_TITLE_LENGTH)
        val preview = SpeechTextUtils.buildPreview(trimmed)
            .take(ChatStorageBounds.MAX_PREVIEW_LENGTH)

        dao.createConversationWithMessage(
            conversation = ConversationEntity(
                id = convId,
                title = title,
                lastMessagePreview = preview,
                languageCode = locale.code,
                messageCount = 1L,
                createdAtMs = now,
                updatedAtMs = now
            ),
            message = ChatMessageEntity(
                id = msgId,
                conversationId = convId,
                role = MessageRole.USER.raw,
                text = trimmed,
                inputMode = inputMode.raw,
                createdAtMs = now
            )
        )
        Result.success(CreatedMessageRef(conversationId = convId, messageId = msgId))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun appendMessage(
        conversationId: String,
        role: MessageRole,
        text: String,
        inputMode: InputMode,
        actionSummary: String,
        actionSucceeded: Boolean?
    ): Result<String> = try {
        require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }
        val trimmed = text.trim().take(ChatStorageBounds.MAX_MESSAGE_LENGTH)
        require(trimmed.isNotEmpty()) { "Message text cannot be blank." }

        val now = System.currentTimeMillis()
        val msgId = UUID.randomUUID().toString()
        val preview = SpeechTextUtils.buildPreview(trimmed)
            .take(ChatStorageBounds.MAX_PREVIEW_LENGTH)

        dao.appendMessageAndUpdateConversation(
            message = ChatMessageEntity(
                id = msgId,
                conversationId = conversationId,
                role = role.raw,
                text = trimmed,
                inputMode = inputMode.raw,
                createdAtMs = now,
                actionSummary = actionSummary.take(160),
                actionSucceeded = actionSucceeded
            ),
            preview = preview
        )
        Result.success(msgId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun updateConversationLanguage(
        conversationId: String,
        locale: SpeechLocale
    ): Result<Unit> = try {
        require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }
        dao.updateLanguage(
            conversationId = conversationId,
            languageCode = locale.code,
            updatedAtMs = System.currentTimeMillis()
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun deleteConversation(conversationId: String): Result<Unit> = try {
        require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }
        dao.deleteConversation(conversationId)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
