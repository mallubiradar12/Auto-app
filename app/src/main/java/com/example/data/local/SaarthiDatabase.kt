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
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray

class StringListConverters {
    @TypeConverter
    fun fromStringList(values: List<String>?): String {
        val arr = JSONArray()
        values.orEmpty().forEach { arr.put(it) }
        return arr.toString()
    }

    @TypeConverter
    fun toStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    add(arr.optString(i))
                }
            }
        }.getOrDefault(emptyList())
    }
}

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: String = LOCAL_USER_ID,
    val userId: String = LOCAL_USER_ID,
    val displayName: String = "Friend",
    val assistantName: String = "Momo",
    val language: String = "en",
    val themeId: String = "sunrise_light",
    val momoGender: String = "boy",
    val momoStyle: String = "3d",
    val activityLevel: String = "normal",
    val speechBubbles: Boolean = true,
    val funLines: Boolean = true,
    val showIdeas: Boolean = true,
    val soundsEnabled: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val askBeforeSend: Boolean = true,
    val undoSendEnabled: Boolean = true,
    val streakDays: Long = 1L,
    val lastStreakDate: String = "",
    val monthlyPoolLimit: Long = 100000L,
    val monthlyPoolUsed: Long = 0L,
    val planName: String = "Free",
    val referralCode: String = "SAARLOCAL",
    val referredByCode: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
) {
    companion object {
        const val LOCAL_USER_ID = "local_user"
    }
}

@Entity(
    tableName = "chats",
    indices = [Index(value = ["updatedAtMillis"])],
)
data class ChatThreadEntity(
    @PrimaryKey val id: String,
    val title: String,
    val pinned: Boolean,
    val lastMessagePreview: String,
    val messageCount: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatThreadEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index(value = ["chatId", "createdAtMillis"])],
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val role: String,
    val content: String,
    val status: String,
    val stepsSummary: String,
    val stepItems: List<String>,
    val actionHint: String,
    val questionOptions: List<String>,
    val replyToText: String,
    val attachmentLabel: String,
    val createdAtMillis: Long,
)

@Entity(tableName = "scheduled_tasks")
data class ScheduledTaskEntity(
    @PrimaryKey val id: String,
    val instruction: String,
    val scheduleLabel: String,
    val repeatRule: String,
    val triggerAtMillis: Long,
    val status: String,
    val lastResult: String,
    val runCount: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(tableName = "automation_rules")
data class AutomationRuleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val appFilter: String,
    val senderFilter: String,
    val keywordFilter: String,
    val timeWindow: String,
    val daysRule: String,
    val actionInstruction: String,
    val frequency: String,
    val active: Boolean,
    val runCount: Long,
    val lastRunAtMillis: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(tableName = "learned_tasks")
data class LearnedTaskEntity(
    @PrimaryKey val id: String,
    val name: String,
    val appName: String,
    val steps: List<String>,
    val mastery: String,
    val useCount: Long,
    val lastUsedAtMillis: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(tableName = "memories")
data class MemoryEntryEntity(
    @PrimaryKey val id: String,
    val category: String,
    val keyLabel: String,
    val valueText: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(tableName = "mini_apps")
data class MiniAppEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val htmlContent: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(tableName = "files")
data class FileEntryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val source: String,
    val mimeType: String,
    val localPath: String,
    val chatId: String,
    val sizeBytes: Long,
    val createdAtMillis: Long,
)

@Dao
interface SaarthiDao {
    // Profile
    @Query("SELECT * FROM user_profile WHERE id = :id LIMIT 1")
    fun observeProfile(id: String = UserProfileEntity.LOCAL_USER_ID): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = :id LIMIT 1")
    suspend fun getProfileOnce(id: String = UserProfileEntity.LOCAL_USER_ID): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(entity: UserProfileEntity)

    // Chats
    @Query("SELECT * FROM chats ORDER BY pinned DESC, updatedAtMillis DESC")
    fun observeChats(): Flow<List<ChatThreadEntity>>

    @Query("SELECT * FROM chats WHERE id = :chatId LIMIT 1")
    suspend fun getChatOnce(chatId: String): ChatThreadEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChat(entity: ChatThreadEntity): Long

    @androidx.room.Update
    suspend fun updateChat(entity: ChatThreadEntity)

    @Query("DELETE FROM chats WHERE id = :chatId")
    suspend fun deleteChat(chatId: String)

    // Messages
    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAtMillis ASC, rowid ASC")
    fun observeMessages(chatId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :messageId LIMIT 1")
    suspend fun getMessageOnce(messageId: String): ChatMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(entity: ChatMessageEntity)

    @androidx.room.Update
    suspend fun updateMessage(entity: ChatMessageEntity)

    // Scheduled Tasks
    @Query("SELECT * FROM scheduled_tasks ORDER BY updatedAtMillis DESC")
    fun observeTasks(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskOnce(taskId: String): ScheduledTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(entity: ScheduledTaskEntity)

    @Query("DELETE FROM scheduled_tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: String)

    // Automations
    @Query("SELECT * FROM automation_rules ORDER BY updatedAtMillis DESC")
    fun observeAutomations(): Flow<List<AutomationRuleEntity>>

    @Query("SELECT * FROM automation_rules WHERE id = :ruleId LIMIT 1")
    suspend fun getAutomationOnce(ruleId: String): AutomationRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAutomation(entity: AutomationRuleEntity)

    @Query("DELETE FROM automation_rules WHERE id = :ruleId")
    suspend fun deleteAutomation(ruleId: String)

    // Learned Tasks
    @Query("SELECT * FROM learned_tasks ORDER BY updatedAtMillis DESC")
    fun observeLearnedTasks(): Flow<List<LearnedTaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLearnedTask(entity: LearnedTaskEntity)

    @Query("DELETE FROM learned_tasks WHERE id = :learnedId")
    suspend fun deleteLearnedTask(learnedId: String)

    // Memories
    @Query("SELECT * FROM memories ORDER BY updatedAtMillis DESC")
    fun observeMemories(): Flow<List<MemoryEntryEntity>>

    @Query("SELECT * FROM memories WHERE id = :memoryId LIMIT 1")
    suspend fun getMemoryOnce(memoryId: String): MemoryEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(entity: MemoryEntryEntity)

    @Query("DELETE FROM memories WHERE id = :memoryId")
    suspend fun deleteMemory(memoryId: String)

    // Mini Apps
    @Query("SELECT * FROM mini_apps ORDER BY updatedAtMillis DESC")
    fun observeMiniApps(): Flow<List<MiniAppEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMiniApp(entity: MiniAppEntity)

    @Query("DELETE FROM mini_apps WHERE id = :appId")
    suspend fun deleteMiniApp(appId: String)

    // Files
    @Query("SELECT * FROM files ORDER BY createdAtMillis DESC")
    fun observeFiles(): Flow<List<FileEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFile(entity: FileEntryEntity)

    @Query("DELETE FROM files WHERE id = :fileId")
    suspend fun deleteFile(fileId: String)
}

@Database(
    entities = [
        UserProfileEntity::class,
        ChatThreadEntity::class,
        ChatMessageEntity::class,
        ScheduledTaskEntity::class,
        AutomationRuleEntity::class,
        LearnedTaskEntity::class,
        MemoryEntryEntity::class,
        MiniAppEntity::class,
        FileEntryEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
@TypeConverters(StringListConverters::class)
abstract class SaarthiDatabase : RoomDatabase() {
    abstract fun saarthiDao(): SaarthiDao

    companion object {
        @Volatile
        private var INSTANCE: SaarthiDatabase? = null

        fun getInstance(context: Context): SaarthiDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SaarthiDatabase::class.java,
                    "saarthi_local.db",
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
