package com.livetranslate.mobile.data.repository

import com.livetranslate.mobile.data.local.dao.GlossaryDao
import com.livetranslate.mobile.data.local.dao.HistoryDao
import com.livetranslate.mobile.data.local.dao.VocabularyDao
import com.livetranslate.mobile.data.local.entity.GlossaryTermEntity
import com.livetranslate.mobile.domain.fsm.SubtitleLine
import com.livetranslate.mobile.domain.model.SubtitleStatus
import com.livetranslate.mobile.domain.model.SyncStatus
import com.livetranslate.mobile.domain.policy.GlossaryTermDraft
import com.livetranslate.mobile.domain.policy.GlossaryValidationResult
import com.livetranslate.mobile.domain.policy.GlossaryValidator
import com.livetranslate.mobile.network.SubtitleDiffDto
import com.livetranslate.mobile.service.OverlayQuickActionHandler
import com.livetranslate.mobile.ui.home.InMemoryUserPrefsGateway
import com.livetranslate.mobile.ui.overlay.OverlayStateStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HistoryAndLibraryRepositoryTest {
    @Test
    fun `sanitizes FTS4 query tokens and switches to full list when blank`() {
        val dao =
            mockk<HistoryDao> {
                every { observeSessions() } returns flowOf(emptyList())
                every { searchSessionsFts(any()) } returns flowOf(emptyList())
            }
        val repo = HistoryRepository(dao)

        repo.observeSessions("   ")
        verify(exactly = 1) { dao.observeSessions() }

        repo.observeSessions("sharding! latency?")
        verify(exactly = 1) { dao.searchSessionsFts("sharding* latency*") }
    }

    @Test
    fun `marks history utterances LOCAL_ONLY vs PENDING_UPLOAD according to cloudSyncActive`() =
        runTest {
            val dao = mockk<HistoryDao>(relaxed = true)
            val repo = HistoryRepository(dao)
            val line =
                SubtitleLine(
                    uttId = 1,
                    sourceText = "Distributed cache",
                    translatedText = "Dagitik onbellek",
                    status = SubtitleStatus.FINAL,
                )

            repo.recordFinalUtterance("sess-1", line, cloudSyncActive = false, spokenAtUtcMs = 1_000L)
            coVerify { dao.refreshSessionCount("sess-1", 1_000L, SyncStatus.LOCAL_ONLY) }

            repo.deleteSession("sess-1", cloudSyncActive = true)
            coVerify { dao.softDeleteSession("sess-1", any(), SyncStatus.PENDING_DELETE) }
        }

    @Test
    fun `caps wire glossary terms at 50 and blocks save when glossary limit reached`() =
        runTest {
            val vocabDao = mockk<VocabularyDao>(relaxed = true)
            val glossaryDao = mockk<GlossaryDao>(relaxed = true)
            val sixtyTerms =
                (1..60).map { i ->
                    GlossaryTermEntity("id-$i", "g1", "src-$i", "tr-$i", sortOrder = i)
                }
            every { glossaryDao.observeGlossaryTerms("g1") } returns flowOf(sixtyTerms)
            coEvery { glossaryDao.countActiveGlossaries() } returns GlossaryValidator.MAX_GLOSSARIES

            val repo = LibraryRepository(vocabDao, glossaryDao)
            val wire = repo.getActiveGlossaryWireTerms("g1")
            assertEquals(GlossaryValidator.MAX_TERMS_PER_GLOSSARY, wire.size)

            val rejected =
                repo.saveGlossary(
                    glossaryId = null,
                    name = "Overflow",
                    sourceLang = "en",
                    targetLang = "tr",
                    terms = listOf(GlossaryTermDraft("a", "b")),
                    cloudSyncActive = false,
                )
            assertTrue(rejected is GlossaryValidationResult.Invalid)
            coVerify(exactly = 0) { glossaryDao.saveGlossaryWithTerms(any(), any()) }
        }

    @Test
    fun `overlay quick-save persists latest finalized utterance to vocabulary`() =
        runTest {
            val vocabDao = mockk<VocabularyDao>(relaxed = true)
            val glossaryDao = mockk<GlossaryDao>(relaxed = true)
            val libraryRepo = LibraryRepository(vocabDao, glossaryDao)
            val prefs = InMemoryUserPrefsGateway()
            val overlayStore = OverlayStateStore()
            overlayStore.onSubtitleDiff(
                SubtitleDiffDto(
                    uttId = 1,
                    src = "Backpressure handling",
                    tr = "Geri basinc yonetimi",
                    status = SubtitleStatus.FINAL,
                    detectedLang = "en",
                    serverTs = 1_000L,
                ),
            )

            val handler = OverlayQuickActionHandler(overlayStore, prefs, libraryRepo)
            handler.quickSaveLastUtterance()

            coVerify(exactly = 1) {
                vocabDao.upsertVocabulary(
                    match { it.term == "Backpressure handling" && it.translation == "Geri basinc yonetimi" },
                )
            }
        }
}
