package com.livetranslate.mobile.sync

import android.content.Context
import com.livetranslate.mobile.billing.BillingManager
import com.livetranslate.mobile.data.local.dao.GlossaryDao
import com.livetranslate.mobile.data.local.dao.HistoryDao
import com.livetranslate.mobile.data.local.dao.VocabularyDao
import com.livetranslate.mobile.data.local.entity.VocabularyEntryEntity
import com.livetranslate.mobile.domain.model.AppError
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.domain.model.SubscriptionTier
import com.livetranslate.mobile.domain.model.SyncStatus
import com.livetranslate.mobile.network.ApiResult
import com.livetranslate.mobile.network.BillingAndSyncApi
import com.livetranslate.mobile.network.GoogleVerifyPurchaseResDto
import com.livetranslate.mobile.network.SyncPullResDto
import com.livetranslate.mobile.network.SyncPushResDto
import com.livetranslate.mobile.network.VocabularyEntrySyncWireDto
import com.livetranslate.mobile.ui.home.InMemoryUserPrefsGateway
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CloudSyncAndBillingTest {
    @Test
    fun `CloudSyncEngine strictly skips on FREE tier, SELF_HOSTED mode, or disabled toggle`() =
        runTest {
            val prefs = InMemoryUserPrefsGateway()
            val api = mockk<BillingAndSyncApi>(relaxed = true)
            val engine =
                CloudSyncEngine(
                    prefsGateway = prefs,
                    historyDao = mockk(relaxed = true),
                    vocabularyDao = mockk(relaxed = true),
                    glossaryDao = mockk(relaxed = true),
                    api = api,
                )

            // Cloud + FREE + disabled -> skipped
            assertEquals(SyncRunOutcome.SKIPPED_GATED, engine.runSync(SubscriptionTier.FREE))

            // Cloud + PRO + disabled -> skipped
            assertEquals(SyncRunOutcome.SKIPPED_GATED, engine.runSync(SubscriptionTier.PRO))

            // Self-Hosted + PRO + enabled -> skipped
            prefs.setConnectionMode(ConnectionMode.SELF_HOSTED)
            prefs.setCloudSyncEnabled(true)
            assertEquals(SyncRunOutcome.SKIPPED_GATED, engine.runSync(SubscriptionTier.PRO))

            // Cloud + FREE + enabled -> skipped
            prefs.setConnectionMode(ConnectionMode.CLOUD)
            assertEquals(SyncRunOutcome.SKIPPED_GATED, engine.runSync(SubscriptionTier.FREE))

            coVerify(exactly = 0) { api.pushSync(any()) }
            coVerify(exactly = 0) { api.pullSync(any(), any()) }
        }

    @Test
    fun `CloudSyncEngine pushes pending deltas, marks accepted SYNCED, pulls server deltas and updates cursor`() =
        runTest {
            val prefs = InMemoryUserPrefsGateway()
            prefs.setConnectionMode(ConnectionMode.CLOUD)
            prefs.setCloudSyncEnabled(true)

            val historyDao = mockk<HistoryDao>(relaxed = true)
            val vocabDao = mockk<VocabularyDao>(relaxed = true)
            val glossaryDao = mockk<GlossaryDao>(relaxed = true)
            val api = mockk<BillingAndSyncApi>()

            val pendingVocab =
                VocabularyEntryEntity(
                    id = "v-local-1",
                    term = "backpressure",
                    translation = "geri basinc",
                    sourceLang = "en",
                    targetLang = "tr",
                    syncStatus = SyncStatus.PENDING_UPLOAD,
                    createdAtUtcMs = 1_700_000_000_000L,
                    updatedAtUtcMs = 1_700_000_000_000L,
                )
            coEvery { historyDao.getPendingSyncSessions() } returns emptyList()
            coEvery { vocabDao.getPendingSyncVocabulary() } returns listOf(pendingVocab)
            coEvery { glossaryDao.getPendingSyncGlossaries() } returns emptyList()
            coEvery { api.pushSync(any()) } returns
                ApiResult.Success(SyncPushResDto(serverTs = "2026-11-28T10:00:00Z", acceptedIds = listOf("v-local-1")))
            coEvery { api.pullSync(null, 100) } returns
                ApiResult.Success(
                    SyncPullResDto(
                        serverTs = "2026-11-28T10:05:00Z",
                        vocabulary =
                            listOf(
                                VocabularyEntrySyncWireDto(
                                    id = "v-remote-2",
                                    term = "sharding",
                                    translation = "parcalama",
                                    sourceLang = "en",
                                    targetLang = "tr",
                                    createdAt = "2026-11-28T10:01:00Z",
                                    updatedAt = "2026-11-28T10:02:00Z",
                                ),
                            ),
                    ),
                )

            val engine = CloudSyncEngine(prefs, historyDao, vocabDao, glossaryDao, api)
            assertEquals(SyncRunOutcome.SUCCEEDED, engine.runSync(SubscriptionTier.PRO))
            assertEquals("2026-11-28T10:05:00Z", prefs.prefsFlow.first().lastSyncCursorIso)
            coVerify { vocabDao.upsertVocabulary(match { it.id == "v-local-1" && it.syncStatus == SyncStatus.SYNCED }) }
            coVerify {
                vocabDao.upsertVocabulary(
                    match { it.id == "v-remote-2" && it.syncStatus == SyncStatus.SYNCED },
                )
            }
        }

    @Test
    fun `BillingManager verifies purchase token server-side and surfaces conflict errors`() =
        runTest {
            val api = mockk<BillingAndSyncApi>()
            val context = mockk<Context>(relaxed = true)
            val manager = BillingManager(context, api)

            coEvery { api.verifyGooglePurchase("livetranslate_pro_monthly", "tok-ok") } returns
                ApiResult.Success(
                    GoogleVerifyPurchaseResDto(
                        subscriptionTier = SubscriptionTier.PRO,
                        expiresAt = "2026-12-28T00:00:00Z",
                        remainingSeconds = 36_000L,
                        upgradeBonusSeconds = 34_200L,
                    ),
                )
            assertTrue(manager.verifyPurchaseTokenOnServer("livetranslate_pro_monthly", "tok-ok"))
            assertEquals(SubscriptionTier.PRO, manager.uiState.value.activeTier)
            assertEquals(36_000L, manager.uiState.value.remainingSeconds)

            coEvery { api.verifyGooglePurchase("livetranslate_pro_monthly", "tok-conflict") } returns
                ApiResult.Failure(
                    AppError.ServerError("BILLING_TOKEN_ALREADY_BOUND", "Already linked.", recoverable = false),
                )
            assertFalse(manager.verifyPurchaseTokenOnServer("livetranslate_pro_monthly", "tok-conflict"))
            assertEquals("Already linked.", manager.uiState.value.errorMessage)
        }
}
