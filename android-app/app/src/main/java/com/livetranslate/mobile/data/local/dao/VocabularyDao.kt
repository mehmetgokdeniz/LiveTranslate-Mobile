package com.livetranslate.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.livetranslate.mobile.data.local.entity.VocabularyEntryEntity
import com.livetranslate.mobile.domain.model.SyncStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface VocabularyDao {
    @Query("SELECT * FROM vocabulary_entries WHERE is_deleted = 0 ORDER BY created_at_utc_ms DESC")
    fun observeVocabulary(): Flow<List<VocabularyEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVocabulary(entry: VocabularyEntryEntity)

    @Query(
        """
        UPDATE vocabulary_entries
        SET is_deleted = 1, updated_at_utc_ms = :updatedAtMs, sync_status = :syncStatus
        WHERE id = :entryId
        """,
    )
    suspend fun softDeleteVocabulary(
        entryId: String,
        updatedAtMs: Long,
        syncStatus: SyncStatus,
    )

    @Query("SELECT * FROM vocabulary_entries WHERE sync_status IN ('PENDING_UPLOAD', 'PENDING_DELETE')")
    suspend fun getPendingSyncVocabulary(): List<VocabularyEntryEntity>
}
