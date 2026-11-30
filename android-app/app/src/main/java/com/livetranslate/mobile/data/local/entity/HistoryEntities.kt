package com.livetranslate.mobile.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.livetranslate.mobile.domain.model.SyncStatus

/** Room entities strictly matching docs/04_DATABASE_SCHEMA.md Section 3 (zero audio columns). */
@Entity(
    tableName = "history_sessions",
    indices = [
        Index(value = ["is_deleted", "started_at_utc_ms"]),
        Index(value = ["sync_status"]),
    ],
)
data class HistorySessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "source_lang") val sourceLang: String,
    @ColumnInfo(name = "target_lang") val targetLang: String,
    @ColumnInfo(name = "utterance_count") val utteranceCount: Int = 0,
    @ColumnInfo(name = "sync_status") val syncStatus: SyncStatus = SyncStatus.LOCAL_ONLY,
    @ColumnInfo(name = "is_deleted") val isDeleted: Boolean = false,
    @ColumnInfo(name = "started_at_utc_ms") val startedAtUtcMs: Long,
    @ColumnInfo(name = "ended_at_utc_ms") val endedAtUtcMs: Long? = null,
    @ColumnInfo(name = "updated_at_utc_ms") val updatedAtUtcMs: Long,
)

@Entity(
    tableName = "history_utterances",
    foreignKeys = [
        ForeignKey(
            entity = HistorySessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["history_session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["history_session_id", "utt_id"], unique = true)],
)
data class HistoryUtteranceEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "history_session_id") val historySessionId: String,
    @ColumnInfo(name = "utt_id") val uttId: Int,
    @ColumnInfo(name = "source_text") val sourceText: String,
    @ColumnInfo(name = "translated_text") val translatedText: String,
    val speaker: String? = null,
    @ColumnInfo(name = "polished_by_llm") val polishedByLlm: Boolean = false,
    @ColumnInfo(name = "spoken_at_utc_ms") val spokenAtUtcMs: Long,
)
