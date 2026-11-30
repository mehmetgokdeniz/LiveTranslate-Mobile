package com.livetranslate.mobile.sync

import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.local.dao.GlossaryDao
import com.livetranslate.mobile.data.local.dao.HistoryDao
import com.livetranslate.mobile.data.local.dao.VocabularyDao
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.domain.model.SubscriptionTier
import com.livetranslate.mobile.domain.model.SyncStatus
import com.livetranslate.mobile.network.ApiResult
import com.livetranslate.mobile.network.BillingAndSyncApi
import com.livetranslate.mobile.network.SyncPullResDto
import com.livetranslate.mobile.network.SyncPushReqDto
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncRunOutcome { SKIPPED_GATED, SUCCEEDED, RETRYABLE_FAILURE }

/** Offline-first Cloud Sync engine strictly gated on CLOUD + PRO + cloudSyncEnabled == true. */
@Singleton
class CloudSyncEngine
    @Inject
    constructor(
        private val prefsGateway: UserPrefsGateway,
        private val historyDao: HistoryDao,
        private val vocabularyDao: VocabularyDao,
        private val glossaryDao: GlossaryDao,
        private val api: BillingAndSyncApi,
    ) {
        suspend fun runSync(currentTier: SubscriptionTier): SyncRunOutcome {
            val prefs = prefsGateway.prefsFlow.first()
            val allowed =
                prefs.connectionMode == ConnectionMode.CLOUD &&
                    currentTier == SubscriptionTier.PRO &&
                    prefs.cloudSyncEnabled
            return when {
                !allowed -> SyncRunOutcome.SKIPPED_GATED
                !pushPendingDeltas() -> SyncRunOutcome.RETRYABLE_FAILURE
                else -> pullAndPersist(prefs.lastSyncCursorIso)
            }
        }

        private suspend fun pullAndPersist(sinceIso: String?): SyncRunOutcome =
            when (val pulled = api.pullSync(sinceIso = sinceIso, limit = 100)) {
                is ApiResult.Success -> {
                    mergePulledDeltas(pulled.data)
                    prefsGateway.setLastSyncCursorIso(pulled.data.serverTs)
                    SyncRunOutcome.SUCCEEDED
                }

                is ApiResult.Failure -> SyncRunOutcome.RETRYABLE_FAILURE
            }

        private suspend fun pushPendingDeltas(): Boolean {
            val pendingSessions = historyDao.getPendingSyncSessions().take(50)
            val pendingVocab = vocabularyDao.getPendingSyncVocabulary().take(100)
            val pendingGlossaries = glossaryDao.getPendingSyncGlossaries().take(20)
            if (pendingSessions.isEmpty() && pendingVocab.isEmpty() && pendingGlossaries.isEmpty()) return true

            val req =
                SyncPushReqDto(
                    sessions =
                        pendingSessions.map { s ->
                            CloudSyncMapper.toWire(s, historyDao.observeUtterances(s.id).first())
                        },
                    vocabulary = pendingVocab.map { CloudSyncMapper.toWire(it) },
                    glossaries =
                        pendingGlossaries.map { g ->
                            CloudSyncMapper.toWire(g, glossaryDao.observeGlossaryTerms(g.id).first())
                        },
                )
            return when (val res = api.pushSync(req)) {
                is ApiResult.Success -> {
                    val accepted = res.data.acceptedIds.toHashSet()
                    pendingSessions.filter { it.id in accepted }.forEach {
                        historyDao.upsertSession(it.copy(syncStatus = SyncStatus.SYNCED))
                    }
                    pendingVocab.filter { it.id in accepted }.forEach {
                        vocabularyDao.upsertVocabulary(it.copy(syncStatus = SyncStatus.SYNCED))
                    }
                    pendingGlossaries.filter { it.id in accepted }.forEach {
                        glossaryDao.upsertGlossary(it.copy(syncStatus = SyncStatus.SYNCED))
                    }
                    true
                }

                is ApiResult.Failure -> false
            }
        }

        private suspend fun mergePulledDeltas(pulled: SyncPullResDto) {
            pulled.sessions.forEach { dto ->
                val serverMs = CloudSyncMapper.parseIsoMs(dto.updatedAt)
                val local = historyDao.getSessionById(dto.id)
                if (local == null || serverMs >= local.updatedAtUtcMs) {
                    historyDao.upsertSession(CloudSyncMapper.toSessionEntity(dto))
                    dto.utterances.forEach { u ->
                        historyDao.upsertUtterance(CloudSyncMapper.toUtteranceEntity(dto.id, u))
                    }
                }
            }
            pulled.vocabulary.forEach { dto ->
                vocabularyDao.upsertVocabulary(CloudSyncMapper.toVocabEntity(dto))
            }
            pulled.glossaries.forEach { dto ->
                val (entity, terms) = CloudSyncMapper.toGlossaryPair(dto)
                glossaryDao.saveGlossaryWithTerms(entity, terms)
            }
        }
    }
