package com.livetranslate.mobile.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.livetranslate.mobile.domain.model.SubscriptionTier
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CloudSyncWorkerEntryPoint {
    fun cloudSyncEngine(): CloudSyncEngine
}

/** WorkManager CoroutineWorker for opt-in PRO Cloud Sync with exponential backoff. */
class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val rawTier = inputData.getString(KEY_SUBSCRIPTION_TIER) ?: SubscriptionTier.FREE.name
        val tier = runCatching { SubscriptionTier.valueOf(rawTier) }.getOrDefault(SubscriptionTier.FREE)
        val entryPoint = EntryPointAccessors.fromApplication(applicationContext, CloudSyncWorkerEntryPoint::class.java)
        return when (entryPoint.cloudSyncEngine().runSync(tier)) {
            SyncRunOutcome.SKIPPED_GATED, SyncRunOutcome.SUCCEEDED -> Result.success()
            SyncRunOutcome.RETRYABLE_FAILURE -> Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME: String = "livetranslate_cloud_sync"
        private const val KEY_SUBSCRIPTION_TIER: String = "subscription_tier"

        fun enqueueImmediate(
            context: Context,
            tier: SubscriptionTier,
        ) {
            if (tier != SubscriptionTier.PRO) return
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val req =
                OneTimeWorkRequestBuilder<CloudSyncWorker>()
                    .setConstraints(constraints)
                    .setInputData(workDataOf(KEY_SUBSCRIPTION_TIER to tier.name))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                    .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, req)
        }
    }
}
