package com.healthtrack.app.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import retrofit2.HttpException
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val syncRepository: SyncRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        syncRepository.sync()
        Result.success()
    } catch (e: IOException) {
        Result.retry() // offline / timeout → WorkManager retries with backoff
    } catch (e: HttpException) {
        when (e.code()) {
            401, 403 -> Result.failure() // logged out; nothing to retry
            in 500..599 -> Result.retry()
            else -> Result.failure()
        }
    }
}

enum class SyncStatus { IDLE, SYNCING, FAILED }

@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val wm = WorkManager.getInstance(context)

    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /** Sync as soon as there is internet. Requests queue up so no change is missed. */
    fun syncNow() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork(ONE_TIME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Background safety net: also pulls changes made on the user's other devices. */
    fun startPeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun stop() {
        wm.cancelUniqueWork(ONE_TIME)
        wm.cancelUniqueWork(PERIODIC)
    }

    fun observeStatus(): Flow<SyncStatus> =
        wm.getWorkInfosForUniqueWorkFlow(ONE_TIME).map { infos ->
            when {
                infos.any { it.state == WorkInfo.State.RUNNING } -> SyncStatus.SYNCING
                infos.lastOrNull()?.state == WorkInfo.State.FAILED -> SyncStatus.FAILED
                else -> SyncStatus.IDLE
            }
        }

    private companion object {
        const val ONE_TIME = "sync_now"
        const val PERIODIC = "sync_periodic"
    }
}
