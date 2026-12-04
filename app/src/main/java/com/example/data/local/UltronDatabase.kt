package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val lastMessagePreview: String,
    val languageCode: String,
    val messageCount: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long
) {
    fun toModel(): Conversation = Conversation(
        id = id,
        title = title,
        lastMessagePreview = lastMessagePreview,
        languageCode = languageCode,
        messageCount = messageCount,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )
}

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["conversationId"]),
        Index(value = ["createdAtMs"])
    ]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val text: String,
    val inputMode: String,
    val createdAtMs: Long,
    val actionSummary: String = "",
    val actionSucceeded: Boolean? = null
) {
    fun toModel(): ChatMessage = ChatMessage(
        id = id,
        role = role,
        text = text,
        inputMode = inputMode,
        createdAtMs = createdAtMs,
        actionSummary = actionSummary,
        actionSucceeded = actionSucceeded
    )
}

@Dao
interface UltronChatDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAtMs DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAtMs ASC, rowid ASC")
    fun observeMessages(conversationId: String): Flow<List<ChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: ConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity)

    @Query(
        """
        UPDATE conversations
        SET lastMessagePreview = :preview,
            messageCount = messageCount + 1,
            updatedAtMs = :updatedAtMs
        WHERE id = :conversationId
        """
    )
    suspend fun touchConversationOnAppend(
        conversationId: String,
        preview: String,
        updatedAtMs: Long
    )

    @Query(
        """
        UPDATE conversations
        SET languageCode = :languageCode,
            updatedAtMs = :updatedAtMs
        WHERE id = :conversationId
        """
    )
    suspend fun updateLanguage(
        conversationId: String,
        languageCode: String,
        updatedAtMs: Long
    )

    @Query("DELETE FROM conversations WHERE id = :conversationId")
    suspend fun deleteConversation(conversationId: String)

    @Transaction
    suspend fun createConversationWithMessage(
        conversation: ConversationEntity,
        message: ChatMessageEntity
    ) {
        insertConversation(conversation)
        insertMessage(message)
    }

    @Transaction
    suspend fun appendMessageAndUpdateConversation(
        message: ChatMessageEntity,
        preview: String
    ) {
        insertMessage(message)
        touchConversationOnAppend(
            conversationId = message.conversationId,
            preview = preview,
            updatedAtMs = message.createdAtMs
        )
    }
}

@Database(
    entities = [ConversationEntity::class, ChatMessageEntity::class],
    version = 2,
    exportSchema = false
)
abstract class UltronDatabase : RoomDatabase() {
    abstract fun chatDao(): UltronChatDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN actionSummary TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN actionSucceeded INTEGER")
            }
        }

        @Volatile
        private var instance: UltronDatabase? = null

        fun getInstance(context: Context): UltronDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    UltronDatabase::class.java,
                    "ultron_chat.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
