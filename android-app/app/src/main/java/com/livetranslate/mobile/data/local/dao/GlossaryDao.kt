package com.livetranslate.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.livetranslate.mobile.data.local.entity.CustomGlossaryEntity
import com.livetranslate.mobile.data.local.entity.GlossaryTermEntity
import com.livetranslate.mobile.domain.model.SyncStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface GlossaryDao {
    @Query("SELECT * FROM custom_glossaries WHERE is_deleted = 0 ORDER BY updated_at_utc_ms DESC")
    fun observeGlossaries(): Flow<List<CustomGlossaryEntity>>

    @Query("SELECT COUNT(*) FROM custom_glossaries WHERE is_deleted = 0")
    suspend fun countActiveGlossaries(): Int

    @Query("SELECT * FROM custom_glossaries WHERE id = :glossaryId AND is_deleted = 0 LIMIT 1")
    suspend fun getGlossaryById(glossaryId: String): CustomGlossaryEntity?

    @Query("SELECT * FROM glossary_terms WHERE glossary_id = :glossaryId ORDER BY sort_order ASC")
    fun observeGlossaryTerms(glossaryId: String): Flow<List<GlossaryTermEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGlossary(glossary: CustomGlossaryEntity)

    @Query("DELETE FROM glossary_terms WHERE glossary_id = :glossaryId")
    suspend fun deleteTermsForGlossary(glossaryId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGlossaryTerms(terms: List<GlossaryTermEntity>)

    @Transaction
    suspend fun saveGlossaryWithTerms(
        glossary: CustomGlossaryEntity,
        terms: List<GlossaryTermEntity>,
    ) {
        upsertGlossary(glossary)
        deleteTermsForGlossary(glossary.id)
        if (terms.isNotEmpty()) {
            insertGlossaryTerms(terms)
        }
    }

    @Query(
        """
        UPDATE custom_glossaries
        SET is_deleted = 1, updated_at_utc_ms = :updatedAtMs, sync_status = :syncStatus
        WHERE id = :glossaryId
        """,
    )
    suspend fun softDeleteGlossary(
        glossaryId: String,
        updatedAtMs: Long,
        syncStatus: SyncStatus,
    )

    @Query("SELECT * FROM custom_glossaries WHERE sync_status IN ('PENDING_UPLOAD', 'PENDING_DELETE')")
    suspend fun getPendingSyncGlossaries(): List<CustomGlossaryEntity>
}
