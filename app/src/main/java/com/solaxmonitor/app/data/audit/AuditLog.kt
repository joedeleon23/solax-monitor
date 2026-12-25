package com.solaxmonitor.app.data.audit

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import com.solaxmonitor.app.data.api.ApiError
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

enum class AuditEvent {
    SignIn, TokenRefresh, CredentialsSaved, CredentialsRemoved, CredentialsBackedUp, SettingsChanged,
    ConnectionTest, ApiError, RateLimit, DataExport, LogCleared,
}

enum class AuditResult { Success, NotConfigured, Offline, Authentication, Permission, RateLimited, Server, Unexpected }

fun ApiError?.toAuditResult(): AuditResult = when (this) {
    null -> AuditResult.Success
    ApiError.NotConfigured -> AuditResult.NotConfigured
    ApiError.Offline -> AuditResult.Offline
    ApiError.Authentication -> AuditResult.Authentication
    ApiError.Permission -> AuditResult.Permission
    ApiError.RateLimited -> AuditResult.RateLimited
    ApiError.Server -> AuditResult.Server
    ApiError.Unexpected -> AuditResult.Unexpected
}

/** Fixed codes only. There is no free-text column, so secrets and plant data have nowhere to go. */
@Entity(tableName = "audit")
data class AuditEntry(
    val timestampMillis: Long,
    val event: AuditEvent,
    val result: AuditResult,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit ORDER BY id DESC")
    fun entries(): Flow<List<AuditEntry>>

    @Insert
    suspend fun insert(entry: AuditEntry)

    @Query("DELETE FROM audit WHERE id NOT IN (SELECT id FROM audit ORDER BY id DESC LIMIT :limit)")
    suspend fun trim(limit: Int)

    @Query("DELETE FROM audit")
    suspend fun deleteAll()

    @Transaction
    suspend fun insertAndTrim(entry: AuditEntry, limit: Int) {
        insert(entry)
        trim(limit)
    }

    @Transaction
    suspend fun replaceAllWith(entry: AuditEntry) {
        deleteAll()
        insert(entry)
    }
}

@Database(entities = [AuditEntry::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun auditDao(): AuditDao
}

@Singleton
class AuditLog @Inject constructor(private val dao: AuditDao, private val clock: Clock) {
    /** Newest first. */
    val entries: Flow<List<AuditEntry>> = dao.entries()

    suspend fun record(event: AuditEvent, result: AuditResult = AuditResult.Success) =
        dao.insertAndTrim(AuditEntry(clock.millis(), event, result), MAX_ENTRIES)

    /** Empties the log and leaves one entry that says when. */
    suspend fun clear() =
        dao.replaceAllWith(AuditEntry(clock.millis(), AuditEvent.LogCleared, AuditResult.Success))

    suspend fun exportCsv(): String = buildString {
        appendLine("timestamp_utc,event,result")
        entries.first().forEach { appendLine("${Instant.ofEpochMilli(it.timestampMillis)},${it.event},${it.result}") }
    }

    companion object {
        const val MAX_ENTRIES = 1_000
    }
}
