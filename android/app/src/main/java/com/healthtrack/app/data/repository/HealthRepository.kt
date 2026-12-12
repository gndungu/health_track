package com.healthtrack.app.data.repository

import com.healthtrack.app.data.local.ActivityDao
import com.healthtrack.app.data.local.ActivityEntity
import com.healthtrack.app.data.local.BloodPressureDao
import com.healthtrack.app.data.local.BloodPressureEntity
import com.healthtrack.app.data.local.GlucoseDao
import com.healthtrack.app.data.local.GlucoseEntity
import com.healthtrack.app.sync.SyncScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single place the UI reads and writes health data.
 * Writes always go to Room first (works offline), are marked pendingSync,
 * and a background sync is requested.
 */
@Singleton
class HealthRepository @Inject constructor(
    private val glucoseDao: GlucoseDao,
    private val bpDao: BloodPressureDao,
    private val activityDao: ActivityDao,
    private val syncScheduler: SyncScheduler,
) {
    // ---------- Reads ----------
    fun glucoseInRange(userId: String, from: Long, to: Long) = glucoseDao.observeRange(userId, from, to)
    fun bpInRange(userId: String, from: Long, to: Long) = bpDao.observeRange(userId, from, to)
    fun activitiesInRange(userId: String, from: Long, to: Long) = activityDao.observeRange(userId, from, to)
    fun latestGlucose(userId: String) = glucoseDao.observeLatest(userId)
    fun latestBp(userId: String) = bpDao.observeLatest(userId)

    fun pendingCount(userId: String): Flow<Int> = combine(
        glucoseDao.observePendingCount(userId),
        bpDao.observePendingCount(userId),
        activityDao.observePendingCount(userId),
    ) { a, b, c -> a + b + c }

    suspend fun getGlucose(id: String) = glucoseDao.getById(id)
    suspend fun getBp(id: String) = bpDao.getById(id)
    suspend fun getActivity(id: String) = activityDao.getById(id)

    // ---------- Writes ----------
    suspend fun saveGlucose(
        userId: String, id: String?, measuredAt: Long, valueMgdl: Double, context: String, note: String?,
    ) {
        glucoseDao.upsert(
            GlucoseEntity(
                id = id ?: UUID.randomUUID().toString(), userId = userId, measuredAt = measuredAt,
                valueMgdl = valueMgdl, context = context, note = note?.ifBlank { null },
                updatedAt = System.currentTimeMillis(), pendingSync = true,
            )
        )
        syncScheduler.syncNow()
    }

    suspend fun saveBp(
        userId: String, id: String?, measuredAt: Long, systolic: Int, diastolic: Int, pulse: Int?, note: String?,
    ) {
        bpDao.upsert(
            BloodPressureEntity(
                id = id ?: UUID.randomUUID().toString(), userId = userId, measuredAt = measuredAt,
                systolic = systolic, diastolic = diastolic, pulse = pulse, note = note?.ifBlank { null },
                updatedAt = System.currentTimeMillis(), pendingSync = true,
            )
        )
        syncScheduler.syncNow()
    }

    suspend fun saveActivity(
        userId: String, id: String?, performedAt: Long, type: String, durationMinutes: Int,
        distanceKm: Double?, calories: Int, note: String?,
    ) {
        activityDao.upsert(
            ActivityEntity(
                id = id ?: UUID.randomUUID().toString(), userId = userId, performedAt = performedAt,
                type = type, durationMinutes = durationMinutes, distanceKm = distanceKm,
                caloriesBurned = calories, note = note?.ifBlank { null },
                updatedAt = System.currentTimeMillis(), pendingSync = true,
            )
        )
        syncScheduler.syncNow()
    }

    // Soft deletes, so the deletion reaches the server too.
    suspend fun deleteGlucose(id: String) {
        glucoseDao.getById(id)?.let {
            glucoseDao.upsert(it.copy(deleted = true, pendingSync = true, updatedAt = System.currentTimeMillis()))
            syncScheduler.syncNow()
        }
    }

    suspend fun deleteBp(id: String) {
        bpDao.getById(id)?.let {
            bpDao.upsert(it.copy(deleted = true, pendingSync = true, updatedAt = System.currentTimeMillis()))
            syncScheduler.syncNow()
        }
    }

    suspend fun deleteActivity(id: String) {
        activityDao.getById(id)?.let {
            activityDao.upsert(it.copy(deleted = true, pendingSync = true, updatedAt = System.currentTimeMillis()))
            syncScheduler.syncNow()
        }
    }
}
