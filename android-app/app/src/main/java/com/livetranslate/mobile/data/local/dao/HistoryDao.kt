package com.livetranslate.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.livetranslate.mobile.data.local.entity.HistorySessionEntity
import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import com.livetranslate.mobile.domain.model.SyncStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history_sessions WHERE is_deleted = 0 ORDER BY started_at_utc_ms DESC")
    fun observeSessions(): Flow<List<HistorySessionEntity>>

    @Query("SELECT * FROM history_sessions WHERE id = :sessionId AND is_deleted = 0 LIMIT 1")
    suspend fun getSessionById(sessionId: String): HistorySessionEntity?

    @Query("SELECT * FROM history_utterances WHERE history_session_id = :sessionId ORDER BY utt_id ASC")
    fun observeUtterances(sessionId: String): Flow<List<HistoryUtteranceEntity>>

    @Query(
        """
        SELECT DISTINCT s.* FROM history_sessions s
        LEFT JOIN history_utterances u ON u.history_session_id = s.id
        WHERE s.is_deleted = 0 AND (
            s.title LIKE '%' || replace(:ftsQuery, '*', '') || '%'
            OR u.source_text LIKE '%' || replace(:ftsQuery, '*', '') || '%'
            OR u.translated_text LIKE '%' || replace(:ftsQuery, '*', '') || '%'
        )
        ORDER BY s.started_at_utc_ms DESC
        """,
    )
    fun searchSessionsFts(ftsQuery: String): Flow<List<HistorySessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: HistorySessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUtterance(utterance: HistoryUtteranceEntity)

    @Query(
        """
        UPDATE history_sessions
        SET utterance_count = (
            SELECT COUNT(*) FROM history_utterances WHERE history_session_id = :sessionId
        ),
        updated_at_utc_ms = :updatedAtMs,
        sync_status = :syncStatus
        WHERE id = :sessionId
        """,
    )
    suspend fun refreshSessionCount(
        sessionId: String,
        updatedAtMs: Long,
        syncStatus: SyncStatus,
    )

    @Query(
        """
        UPDATE history_sessions
        SET title = :title, updated_at_utc_ms = :updatedAtMs, sync_status = :syncStatus
        WHERE id = :sessionId
        """,
    )
    suspend fun renameSession(
        sessionId: String,
        title: String,
        updatedAtMs: Long,
        syncStatus: SyncStatus,
    )

    @Query(
        """
        UPDATE history_sessions
        SET is_deleted = 1, updated_at_utc_ms = :updatedAtMs, sync_status = :syncStatus
        WHERE id = :sessionId
        """,
    )
    suspend fun softDeleteSession(
        sessionId: String,
        updatedAtMs: Long,
        syncStatus: SyncStatus,
    )

    @Query("SELECT * FROM history_sessions WHERE sync_status IN ('PENDING_UPLOAD', 'PENDING_DELETE')")
    suspend fun getPendingSyncSessions(): List<HistorySessionEntity>
}
