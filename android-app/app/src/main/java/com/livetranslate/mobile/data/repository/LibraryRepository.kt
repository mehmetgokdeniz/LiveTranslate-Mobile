package com.livetranslate.mobile.data.repository

import com.livetranslate.mobile.data.local.dao.GlossaryDao
import com.livetranslate.mobile.data.local.dao.VocabularyDao
import com.livetranslate.mobile.data.local.entity.CustomGlossaryEntity
import com.livetranslate.mobile.data.local.entity.GlossaryTermEntity
import com.livetranslate.mobile.data.local.entity.VocabularyEntryEntity
import com.livetranslate.mobile.domain.model.SyncStatus
import com.livetranslate.mobile.domain.policy.GlossaryTermDraft
import com.livetranslate.mobile.domain.policy.GlossaryValidationResult
import com.livetranslate.mobile.domain.policy.GlossaryValidator
import com.livetranslate.mobile.network.GlossaryTermWireDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository
    @Inject
    constructor(
        private val vocabularyDao: VocabularyDao,
        private val glossaryDao: GlossaryDao,
    ) {
        fun observeVocabulary(): Flow<List<VocabularyEntryEntity>> = vocabularyDao.observeVocabulary()

        fun observeGlossaries(): Flow<List<CustomGlossaryEntity>> = glossaryDao.observeGlossaries()

        fun observeTerms(glossaryId: String): Flow<List<GlossaryTermEntity>> =
            glossaryDao.observeGlossaryTerms(glossaryId)

        suspend fun getGlossaryWithTerms(glossaryId: String): Pair<CustomGlossaryEntity, List<GlossaryTermEntity>>? {
            val glossary = glossaryDao.getGlossaryById(glossaryId) ?: return null
            return glossary to glossaryDao.observeGlossaryTerms(glossaryId).first()
        }

        suspend fun getActiveGlossaryWireTerms(glossaryId: String?): List<GlossaryTermWireDto> {
            if (glossaryId.isNullOrBlank()) return emptyList()
            return glossaryDao
                .observeGlossaryTerms(glossaryId)
                .first()
                .take(GlossaryValidator.MAX_TERMS_PER_GLOSSARY)
                .map { GlossaryTermWireDto(sourceTerm = it.sourceTerm, targetTerm = it.targetTerm) }
        }

        suspend fun saveVocabulary(
            term: String,
            translation: String,
            sourceLang: String,
            targetLang: String,
            contextSource: String?,
            contextTranslated: String?,
            cloudSyncActive: Boolean,
        ) {
            val now = System.currentTimeMillis()
            val sync = if (cloudSyncActive) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            vocabularyDao.upsertVocabulary(
                VocabularyEntryEntity(
                    id = UUID.randomUUID().toString(),
                    term = term.trim().take(120),
                    translation = translation.trim().take(200),
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    contextSourceSentence = contextSource,
                    contextTranslatedSentence = contextTranslated,
                    syncStatus = sync,
                    createdAtUtcMs = now,
                    updatedAtUtcMs = now,
                ),
            )
        }

        suspend fun deleteVocabulary(
            entryId: String,
            cloudSyncActive: Boolean,
        ) {
            val sync = if (cloudSyncActive) SyncStatus.PENDING_DELETE else SyncStatus.LOCAL_ONLY
            vocabularyDao.softDeleteVocabulary(entryId, System.currentTimeMillis(), sync)
        }

        suspend fun saveGlossary(
            glossaryId: String?,
            name: String,
            sourceLang: String,
            targetLang: String,
            terms: List<GlossaryTermDraft>,
            cloudSyncActive: Boolean,
        ): GlossaryValidationResult {
            val isNew = glossaryId.isNullOrBlank()
            val activeCount = glossaryDao.countActiveGlossaries()
            val validation = GlossaryValidator.validate(name, terms, activeCount, isNew)
            if (validation is GlossaryValidationResult.Valid) {
                val now = System.currentTimeMillis()
                val resolvedId = glossaryId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                val sync = if (cloudSyncActive) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
                val entity =
                    CustomGlossaryEntity(
                        id = resolvedId,
                        name = validation.normalizedName,
                        sourceLang = sourceLang,
                        targetLang = targetLang,
                        syncStatus = sync,
                        createdAtUtcMs = now,
                        updatedAtUtcMs = now,
                    )
                val termEntities =
                    validation.normalizedTerms.mapIndexed { idx, t ->
                        GlossaryTermEntity(
                            id = UUID.randomUUID().toString(),
                            glossaryId = resolvedId,
                            sourceTerm = t.sourceTerm,
                            targetTerm = t.targetTerm,
                            sortOrder = idx,
                        )
                    }
                glossaryDao.saveGlossaryWithTerms(entity, termEntities)
            }
            return validation
        }

        suspend fun deleteGlossary(
            glossaryId: String,
            cloudSyncActive: Boolean,
        ) {
            val sync = if (cloudSyncActive) SyncStatus.PENDING_DELETE else SyncStatus.LOCAL_ONLY
            glossaryDao.softDeleteGlossary(glossaryId, System.currentTimeMillis(), sync)
        }
    }
