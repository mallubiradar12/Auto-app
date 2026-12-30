package com.example.ai.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "ai_usage_records")
data class AIUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long,
    val providerId: String,
    val modelId: String,
    val featureTag: String,
    val success: Boolean,
    val latencyMs: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
    val pricingTier: String,
    val estimatedCostUsd: Double,
    val switched: Boolean,
    val errorSummary: String,
)

@Entity(tableName = "ai_debug_logs")
data class AIDebugLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long,
    val level: String,
    val tag: String,
    val message: String,
)

@Dao
interface AIUsageDao {
    @Query("SELECT * FROM ai_usage_records ORDER BY timestampMillis DESC LIMIT 200")
    fun observeRecentUsage(): Flow<List<AIUsageEntity>>

    @Query("SELECT * FROM ai_usage_records ORDER BY timestampMillis DESC")
    suspend fun getAllUsage(): List<AIUsageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsage(record: AIUsageEntity)

    @Query("DELETE FROM ai_usage_records")
    suspend fun clearUsage()

    @Query("SELECT * FROM ai_debug_logs ORDER BY timestampMillis DESC LIMIT 120")
    fun observeRecentLogs(): Flow<List<AIDebugLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(entry: AIDebugLogEntity)

    @Query("DELETE FROM ai_debug_logs WHERE id NOT IN (SELECT id FROM ai_debug_logs ORDER BY timestampMillis DESC LIMIT 150)")
    suspend fun trimLogs()

    @Query("DELETE FROM ai_debug_logs")
    suspend fun clearLogs()
}

@Database(
    entities = [AIUsageEntity::class, AIDebugLogEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AIUsageDatabase : RoomDatabase() {
    abstract fun usageDao(): AIUsageDao

    companion object {
        @Volatile
        private var INSTANCE: AIUsageDatabase? = null

        fun getInstance(context: Context): AIUsageDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AIUsageDatabase::class.java,
                    "saarthi_ai_usage.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { INSTANCE = it }
            }
        }
    }
}
