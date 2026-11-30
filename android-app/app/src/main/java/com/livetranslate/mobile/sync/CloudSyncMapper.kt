package com.livetranslate.mobile.sync

import com.livetranslate.mobile.data.local.entity.CustomGlossaryEntity
import com.livetranslate.mobile.data.local.entity.GlossaryTermEntity
import com.livetranslate.mobile.data.local.entity.HistorySessionEntity
import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import com.livetranslate.mobile.data.local.entity.VocabularyEntryEntity
import com.livetranslate.mobile.domain.model.SyncStatus
import com.livetranslate.mobile.network.CustomGlossarySyncWireDto
import com.livetranslate.mobile.network.GlossaryTermWireDto
import com.livetranslate.mobile.network.HistorySessionSyncWireDto
import com.livetranslate.mobile.network.HistoryUtteranceSyncWireDto
import com.livetranslate.mobile.network.VocabularyEntrySyncWireDto
import java.time.Instant
import java.util.UUID

internal object CloudSyncMapper {
    fun toWire(
        entity: HistorySessionEntity,
        utterances: List<HistoryUtteranceEntity>,
    ): HistorySessionSyncWireDto =
        HistorySessionSyncWireDto(
            id = entity.id,
            title = entity.title,
            sourceLang = entity.sourceLang,
            targetLang = entity.targetLang,
            utteranceCount = entity.utteranceCount,
            isDeleted = entity.isDeleted,
            startedAt = Instant.ofEpochMilli(entity.startedAtUtcMs).toString(),
            endedAt = entity.endedAtUtcMs?.let { Instant.ofEpochMilli(it).toString() },
            updatedAt = Instant.ofEpochMilli(entity.updatedAtUtcMs).toString(),
            utterances =
                utterances.map {
                    HistoryUtteranceSyncWireDto(
                        id = it.id,
                        uttId = it.uttId,
                        sourceText = it.sourceText,
                        translatedText = it.translatedText,
                        speaker = it.speaker,
                        polishedByLlm = it.polishedByLlm,
                        spokenAt = Instant.ofEpochMilli(it.spokenAtUtcMs).toString(),
                    )
                },
        )

    fun toWire(entity: VocabularyEntryEntity): VocabularyEntrySyncWireDto =
        VocabularyEntrySyncWireDto(
            id = entity.id,
            term = entity.term,
            translation = entity.translation,
            sourceLang = entity.sourceLang,
            targetLang = entity.targetLang,
            contextSourceSentence = entity.contextSourceSentence,
            contextTranslatedSentence = entity.contextTranslatedSentence,
            isDeleted = entity.isDeleted,
            createdAt = Instant.ofEpochMilli(entity.createdAtUtcMs).toString(),
            updatedAt = Instant.ofEpochMilli(entity.updatedAtUtcMs).toString(),
        )

    fun toWire(
        entity: CustomGlossaryEntity,
        terms: List<GlossaryTermEntity>,
    ): CustomGlossarySyncWireDto =
        CustomGlossarySyncWireDto(
            id = entity.id,
            name = entity.name,
            sourceLang = entity.sourceLang,
            targetLang = entity.targetLang,
            terms = terms.map { GlossaryTermWireDto(it.sourceTerm, it.targetTerm) },
            isDeleted = entity.isDeleted,
            updatedAt = Instant.ofEpochMilli(entity.updatedAtUtcMs).toString(),
        )

    fun toSessionEntity(dto: HistorySessionSyncWireDto): HistorySessionEntity =
        HistorySessionEntity(
            id = dto.id,
            title = dto.title,
            sourceLang = dto.sourceLang,
            targetLang = dto.targetLang,
            utteranceCount = dto.utteranceCount,
            syncStatus = SyncStatus.SYNCED,
            isDeleted = dto.isDeleted,
            startedAtUtcMs = parseIsoMs(dto.startedAt),
            endedAtUtcMs = dto.endedAt?.let { parseIsoMs(it) },
            updatedAtUtcMs = parseIsoMs(dto.updatedAt),
        )

    fun toUtteranceEntity(
        sessionId: String,
        dto: HistoryUtteranceSyncWireDto,
    ): HistoryUtteranceEntity =
        HistoryUtteranceEntity(
            id = dto.id,
            historySessionId = sessionId,
            uttId = dto.uttId,
            sourceText = dto.sourceText,
            translatedText = dto.translatedText,
            speaker = dto.speaker,
            polishedByLlm = dto.polishedByLlm,
            spokenAtUtcMs = parseIsoMs(dto.spokenAt),
        )

    fun toVocabEntity(dto: VocabularyEntrySyncWireDto): VocabularyEntryEntity =
        VocabularyEntryEntity(
            id = dto.id,
            term = dto.term,
            translation = dto.translation,
            sourceLang = dto.sourceLang,
            targetLang = dto.targetLang,
            contextSourceSentence = dto.contextSourceSentence,
            contextTranslatedSentence = dto.contextTranslatedSentence,
            syncStatus = SyncStatus.SYNCED,
            isDeleted = dto.isDeleted,
            createdAtUtcMs = parseIsoMs(dto.createdAt),
            updatedAtUtcMs = parseIsoMs(dto.updatedAt),
        )

    fun toGlossaryPair(dto: CustomGlossarySyncWireDto): Pair<CustomGlossaryEntity, List<GlossaryTermEntity>> {
        val serverMs = parseIsoMs(dto.updatedAt)
        val entity =
            CustomGlossaryEntity(
                id = dto.id,
                name = dto.name,
                sourceLang = dto.sourceLang,
                targetLang = dto.targetLang,
                syncStatus = SyncStatus.SYNCED,
                isDeleted = dto.isDeleted,
                createdAtUtcMs = serverMs,
                updatedAtUtcMs = serverMs,
            )
        val terms =
            dto.terms.mapIndexed { idx, t ->
                GlossaryTermEntity(
                    id = UUID.randomUUID().toString(),
                    glossaryId = dto.id,
                    sourceTerm = t.sourceTerm,
                    targetTerm = t.targetTerm,
                    sortOrder = idx,
                )
            }
        return entity to terms
    }

    fun parseIsoMs(iso: String): Long =
        runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
}
