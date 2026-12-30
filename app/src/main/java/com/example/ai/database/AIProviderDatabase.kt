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

@Entity(tableName = "ai_providers")
data class AIProviderEntity(
    @PrimaryKey val providerId: String,
    val enabled: Boolean,
    val baseUrl: String,
    val usesBuiltInAuth: Boolean,
    val selectedModelId: String,
    val status: String,
    val circuitState: String,
    val priority: Int,
    val lastTestedAtMillis: Long,
    val lastLatencyMs: Long,
    val lastError: String,
    val quotaInfo: String,
    val rateLimitResetAtMillis: Long,
    val consecutiveFailures: Int,
)

@Entity(
    tableName = "ai_models",
    primaryKeys = ["providerId", "modelId"],
)
data class AIModelEntity(
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val contextWindow: Int,
    val maxOutputTokens: Int,
    val pricingTier: String,
    val promptCostPerMillionUsd: Double?,
    val completionCostPerMillionUsd: Double?,
    val supportsStreaming: Boolean,
    val supportsVision: Boolean,
    val supportsJsonMode: Boolean,
    val supportsTools: Boolean,
    val isAvailable: Boolean,
    val lastLatencyMs: Long,
    val discoveredAtMillis: Long,
    val note: String,
)

@Dao
interface AIProviderDao {
    @Query("SELECT * FROM ai_providers ORDER BY priority ASC")
    fun observeAllProviders(): Flow<List<AIProviderEntity>>

    @Query("SELECT * FROM ai_providers ORDER BY priority ASC")
    suspend fun getAllProviders(): List<AIProviderEntity>

    @Query("SELECT * FROM ai_providers WHERE providerId = :id LIMIT 1")
    suspend fun getProvider(id: String): AIProviderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProvider(entity: AIProviderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProviders(entities: List<AIProviderEntity>)

    @Query("SELECT * FROM ai_models ORDER BY providerId ASC, modelId ASC")
    fun observeAllModels(): Flow<List<AIModelEntity>>

    @Query("SELECT * FROM ai_models WHERE providerId = :providerId ORDER BY modelId ASC")
    suspend fun getModelsForProvider(providerId: String): List<AIModelEntity>

    @Query("SELECT * FROM ai_models ORDER BY providerId ASC, modelId ASC")
    suspend fun getAllModels(): List<AIModelEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModels(models: List<AIModelEntity>)

    @Query("DELETE FROM ai_models WHERE providerId = :providerId")
    suspend fun deleteModelsForProvider(providerId: String)
}

@Database(
    entities = [AIProviderEntity::class, AIModelEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AIProviderDatabase : RoomDatabase() {
    abstract fun providerDao(): AIProviderDao

    companion object {
        @Volatile
        private var INSTANCE: AIProviderDatabase? = null

        fun getInstance(context: Context): AIProviderDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AIProviderDatabase::class.java,
                    "saarthi_ai_providers.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { INSTANCE = it }
            }
        }
    }
}
