package com.livetranslate.mobile.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.livetranslate.mobile.domain.model.SyncStatus

@Entity(
    tableName = "vocabulary_entries",
    indices = [
        Index(value = ["is_deleted", "created_at_utc_ms"]),
        Index(value = ["sync_status"]),
    ],
)
data class VocabularyEntryEntity(
    @PrimaryKey val id: String,
    val term: String,
    val translation: String,
    @ColumnInfo(name = "source_lang") val sourceLang: String,
    @ColumnInfo(name = "target_lang") val targetLang: String,
    @ColumnInfo(name = "context_source_sentence") val contextSourceSentence: String? = null,
    @ColumnInfo(name = "context_translated_sentence") val contextTranslatedSentence: String? = null,
    @ColumnInfo(name = "sync_status") val syncStatus: SyncStatus = SyncStatus.LOCAL_ONLY,
    @ColumnInfo(name = "is_deleted") val isDeleted: Boolean = false,
    @ColumnInfo(name = "created_at_utc_ms") val createdAtUtcMs: Long,
    @ColumnInfo(name = "updated_at_utc_ms") val updatedAtUtcMs: Long,
)

@Entity(
    tableName = "custom_glossaries",
    indices = [
        Index(value = ["is_deleted", "updated_at_utc_ms"]),
        Index(value = ["sync_status"]),
    ],
)
data class CustomGlossaryEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "source_lang") val sourceLang: String,
    @ColumnInfo(name = "target_lang") val targetLang: String,
    @ColumnInfo(name = "sync_status") val syncStatus: SyncStatus = SyncStatus.LOCAL_ONLY,
    @ColumnInfo(name = "is_deleted") val isDeleted: Boolean = false,
    @ColumnInfo(name = "created_at_utc_ms") val createdAtUtcMs: Long,
    @ColumnInfo(name = "updated_at_utc_ms") val updatedAtUtcMs: Long,
)

@Entity(
    tableName = "glossary_terms",
    foreignKeys = [
        ForeignKey(
            entity = CustomGlossaryEntity::class,
            parentColumns = ["id"],
            childColumns = ["glossary_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["glossary_id", "source_term"], unique = true)],
)
data class GlossaryTermEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "glossary_id") val glossaryId: String,
    @ColumnInfo(name = "source_term") val sourceTerm: String,
    @ColumnInfo(name = "target_term") val targetTerm: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
)
