package com.defang.launcher.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.defang.launcher.data.local.db.entity.SessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: SessionEntity): Long

    @Update
    suspend fun update(session: SessionEntity)

    /** Saves the progress of a still-open session. One statement, so a process
     *  death can't store the paused total without the matching timestamp. */
    @Query("UPDATE sessions SET lastSeenAt = :lastSeenAt, pausedMs = :pausedMs WHERE id = :id AND endTime = 0")
    suspend fun saveProgress(id: Long, lastSeenAt: Long, pausedMs: Long)

    @Query("SELECT * FROM sessions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SessionEntity?

    /**
     * The most recent session that never got an endTime — a session left open
     * by an unexpected process death (issue #20). Recovered on service
     * reconnect instead of re-gating from scratch.
     */
    @Query("SELECT * FROM sessions WHERE endTime = 0 ORDER BY startTime DESC LIMIT 1")
    suspend fun getOpenSession(): SessionEntity?

    /** Every session with no endTime, newest first — the newest is the one to
     *  recover, any older ones are leaked rows to close (issue #44). */
    @Query("SELECT * FROM sessions WHERE endTime = 0 ORDER BY startTime DESC")
    suspend fun getOpenSessions(): List<SessionEntity>

    @Query("SELECT * FROM sessions WHERE packageName = :pkg ORDER BY startTime DESC LIMIT :limit")
    fun observeForApp(pkg: String, limit: Int = 50): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE startTime >= :since ORDER BY startTime DESC")
    suspend fun getSince(since: Long): List<SessionEntity>

    /** Start of the oldest logged session, or null with an empty log. */
    @Query("SELECT MIN(startTime) FROM sessions")
    suspend fun getFirstStartTime(): Long?

    @Query("SELECT * FROM sessions ORDER BY startTime DESC")
    suspend fun getAll(): List<SessionEntity>

    /**
     * Total watched-app gate passes since [since], across all packages. Drives
     * the intent gate's escalation floor (more opens today → harsher warning).
     */
    @Query("SELECT COUNT(*) FROM sessions WHERE startTime >= :since")
    suspend fun countSince(since: Long): Int

    /**
     * Returns sessions where extensionUsed = 1 and the session started on the same calendar day
     * as [dayStartEpoch]. Used to enforce the one-extension-per-day rule.
     */
    @Query(
        """
        SELECT * FROM sessions
        WHERE extensionUsed = 1
          AND startTime >= :dayStartEpoch
        LIMIT 1
    """
    )
    suspend fun getExtensionUsedToday(dayStartEpoch: Long): SessionEntity?

    @Query("SELECT COUNT(*) FROM sessions WHERE startTime < :cutoff")
    suspend fun countOlderThan(cutoff: Long): Int

    @Query("DELETE FROM sessions WHERE startTime < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    /**
     * Pre-v5 extension justifications, still carrying the "Extension: $reason"
     * prefix in [SessionEntity.intentDeclared] instead of a session_extension
     * row. Kept readable for old history rather than discarded on migration.
     */
    @Query(
        "SELECT * FROM sessions WHERE intentDeclared LIKE 'Extension: %' AND startTime >= :since ORDER BY startTime DESC"
    )
    suspend fun getLegacyExtensionsSince(since: Long): List<SessionEntity>
}
