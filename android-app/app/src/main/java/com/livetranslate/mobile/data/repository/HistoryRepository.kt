package com.livetranslate.mobile.data.repository

import com.livetranslate.mobile.data.local.dao.HistoryDao
import com.livetranslate.mobile.data.local.entity.HistorySessionEntity
import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import com.livetranslate.mobile.domain.fsm.SubtitleLine
import com.livetranslate.mobile.domain.model.SyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HistoryRepository
    @Inject
    constructor(
        private val historyDao: HistoryDao,
    ) {
        fun observeSessions(query: String): Flow<List<HistorySessionEntity>> {
            val cleaned = sanitizeFtsQuery(query)
            return if (cleaned.isEmpty()) {
                historyDao.observeSessions()
            } else {
                historyDao.searchSessionsFts(cleaned)
            }
        }

        fun observeUtterances(sessionId: String): Flow<List<HistoryUtteranceEntity>> =
            historyDao.observeUtterances(sessionId)

        suspend fun getSessionAndUtterances(
            sessionId: String,
        ): Pair<HistorySessionEntity, List<HistoryUtteranceEntity>>? {
            val session = historyDao.getSessionById(sessionId) ?: return null
            return session to historyDao.observeUtterances(sessionId).first()
        }

        suspend fun startSession(
            title: String,
            sourceLang: String,
            targetLang: String,
            cloudSyncActive: Boolean,
            nowMs: Long = System.currentTimeMillis(),
        ): String {
            val id = UUID.randomUUID().toString()
            val sync = if (cloudSyncActive) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            historyDao.upsertSession(
                HistorySessionEntity(
                    id = id,
                    title = title.take(120),
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    syncStatus = sync,
                    startedAtUtcMs = nowMs,
                    updatedAtUtcMs = nowMs,
                ),
            )
            return id
        }

        suspend fun recordFinalUtterance(
            sessionId: String,
            line: SubtitleLine,
            cloudSyncActive: Boolean,
            spokenAtUtcMs: Long = System.currentTimeMillis(),
        ) {
            val sync = if (cloudSyncActive) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            historyDao.upsertUtterance(
                HistoryUtteranceEntity(
                    id = UUID.randomUUID().toString(),
                    historySessionId = sessionId,
                    uttId = line.uttId,
                    sourceText = line.sourceText,
                    translatedText = line.translatedText,
                    speaker = line.speaker,
                    polishedByLlm = line.polishedByLlm,
                    spokenAtUtcMs = spokenAtUtcMs,
                ),
            )
            historyDao.refreshSessionCount(sessionId, spokenAtUtcMs, sync)
        }

        suspend fun renameSession(
            sessionId: String,
            newTitle: String,
            cloudSyncActive: Boolean,
        ) {
            val sync = if (cloudSyncActive) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            historyDao.renameSession(sessionId, newTitle.trim().take(120), System.currentTimeMillis(), sync)
        }

        suspend fun deleteSession(
            sessionId: String,
            cloudSyncActive: Boolean,
        ) {
            val sync = if (cloudSyncActive) SyncStatus.PENDING_DELETE else SyncStatus.LOCAL_ONLY
            historyDao.softDeleteSession(sessionId, System.currentTimeMillis(), sync)
        }

        private fun sanitizeFtsQuery(raw: String): String =
            raw
                .trim()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .joinToString(" ") { "$it*" }
    }
