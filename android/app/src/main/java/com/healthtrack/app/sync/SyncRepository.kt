package com.healthtrack.app.sync

import com.healthtrack.app.data.local.ActivityDao
import com.healthtrack.app.data.local.ActivityEntity
import com.healthtrack.app.data.local.BloodPressureDao
import com.healthtrack.app.data.local.BloodPressureEntity
import com.healthtrack.app.data.local.GlucoseDao
import com.healthtrack.app.data.local.GlucoseEntity
import com.healthtrack.app.data.local.Hba1cDao
import com.healthtrack.app.data.local.Hba1cEntity
import com.healthtrack.app.data.remote.ActivityDto
import com.healthtrack.app.data.remote.ApiService
import com.healthtrack.app.data.remote.BloodPressureDto
import com.healthtrack.app.data.remote.GlucoseDto
import com.healthtrack.app.data.remote.Hba1cDto
import com.healthtrack.app.data.remote.SyncPushRequest
import com.healthtrack.app.data.session.SessionManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Two-way sync, last-write-wins on `updatedAt`.
 *
 *  1. PUSH every row marked pendingSync (including soft-deleted rows).
 *  2. PULL everything the server changed since the last successful sync.
 *     A server row replaces the local row unless the local row has a newer
 *     unsynced edit.
 */
@Singleton
class SyncRepository @Inject constructor(
    private val api: ApiService,
    private val session: SessionManager,
    private val glucoseDao: GlucoseDao,
    private val bpDao: BloodPressureDao,
    private val activityDao: ActivityDao,
    private val hba1cDao: Hba1cDao,
) {
    suspend fun sync() {
        val userId = session.current()?.user?.id ?: return
        push(userId)
        pull(userId)
    }

    private suspend fun push(userId: String) {
        val startedAt = System.currentTimeMillis()
        val g = glucoseDao.getPending(userId)
        val b = bpDao.getPending(userId)
        val a = activityDao.getPending(userId)
        val h = hba1cDao.getPending(userId)
        if (g.isEmpty() && b.isEmpty() && a.isEmpty() && h.isEmpty()) return

        // Send in chunks so a large offline backlog doesn't create one huge request.
        val chunk = 200
        val all = g.map { it.id to 'g' } + b.map { it.id to 'b' } + a.map { it.id to 'a' } + h.map { it.id to 'h' }
        val gById = g.associateBy { it.id }
        val bById = b.associateBy { it.id }
        val aById = a.associateBy { it.id }
        val hById = h.associateBy { it.id }

        for (part in all.chunked(chunk)) {
            val req = SyncPushRequest(
                glucose = part.filter { it.second == 'g' }.mapNotNull { gById[it.first]?.toDto() },
                bloodPressure = part.filter { it.second == 'b' }.mapNotNull { bById[it.first]?.toDto() },
                activities = part.filter { it.second == 'a' }.mapNotNull { aById[it.first]?.toDto() },
                hba1c = part.filter { it.second == 'h' }.mapNotNull { hById[it.first]?.toDto() },
            )
            val accepted = api.push(req).acceptedIds
            if (accepted.isNotEmpty()) {
                // Only rows not edited again during the push are marked synced.
                glucoseDao.markSynced(accepted, startedAt)
                bpDao.markSynced(accepted, startedAt)
                activityDao.markSynced(accepted, startedAt)
                hba1cDao.markSynced(accepted, startedAt)
            }
        }
    }

    private suspend fun pull(userId: String) {
        val since = session.lastSyncAt(userId)
        val res = api.pull(since)

        val glucose = res.glucose.filter { remote ->
            val local = glucoseDao.getById(remote.id)
            local == null || !local.pendingSync || remote.updatedAt >= local.updatedAt
        }.map { it.toEntity(userId) }
        if (glucose.isNotEmpty()) glucoseDao.upsertAll(glucose)

        val bp = res.bloodPressure.filter { remote ->
            val local = bpDao.getById(remote.id)
            local == null || !local.pendingSync || remote.updatedAt >= local.updatedAt
        }.map { it.toEntity(userId) }
        if (bp.isNotEmpty()) bpDao.upsertAll(bp)

        val act = res.activities.filter { remote ->
            val local = activityDao.getById(remote.id)
            local == null || !local.pendingSync || remote.updatedAt >= local.updatedAt
        }.map { it.toEntity(userId) }
        if (act.isNotEmpty()) activityDao.upsertAll(act)

        val a1c = res.hba1c.filter { remote ->
            val local = hba1cDao.getById(remote.id)
            local == null || !local.pendingSync || remote.updatedAt >= local.updatedAt
        }.map { it.toEntity(userId) }
        if (a1c.isNotEmpty()) hba1cDao.upsertAll(a1c)

        session.setLastSyncAt(userId, res.serverTime)
    }
}

// ---------- Mappers ----------
private fun GlucoseEntity.toDto() = GlucoseDto(id, measuredAt, valueMgdl, context, note, updatedAt, deleted)
private fun BloodPressureEntity.toDto() =
    BloodPressureDto(id, measuredAt, systolic, diastolic, pulse, note, updatedAt, deleted)
private fun ActivityEntity.toDto() =
    ActivityDto(id, performedAt, type, durationMinutes, distanceKm, caloriesBurned, note, updatedAt, deleted)

private fun GlucoseDto.toEntity(userId: String) = GlucoseEntity(
    id, userId, measuredAt, valueMgdl, context, note, updatedAt, deleted, pendingSync = false,
)
private fun BloodPressureDto.toEntity(userId: String) = BloodPressureEntity(
    id, userId, measuredAt, systolic, diastolic, pulse, note, updatedAt, deleted, pendingSync = false,
)
private fun ActivityDto.toEntity(userId: String) = ActivityEntity(
    id, userId, performedAt, type, durationMinutes, distanceKm, caloriesBurned, note, updatedAt, deleted,
    pendingSync = false,
)

private fun Hba1cEntity.toDto() = Hba1cDto(id, measuredAt, percent, note, updatedAt, deleted)
private fun Hba1cDto.toEntity(userId: String) = Hba1cEntity(
    id, userId, measuredAt, percent, note, updatedAt, deleted, pendingSync = false,
)
