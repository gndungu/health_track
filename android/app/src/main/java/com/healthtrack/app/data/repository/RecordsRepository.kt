package com.healthtrack.app.data.repository

import androidx.room.withTransaction
import com.healthtrack.app.data.local.AppDatabase
import com.healthtrack.app.data.local.RecordRow
import com.healthtrack.app.data.local.RecordsDao
import com.healthtrack.app.sync.SyncScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class RecordKind(val code: String, private val one: String, private val many: String) {
    GLUCOSE("G", "blood sugar reading", "blood sugar readings"),
    HBA1C("H", "HbA1c result", "HbA1c results"),
    BLOOD_PRESSURE("B", "blood pressure reading", "blood pressure readings"),
    ACTIVITY("A", "activity", "activities");

    /** e.g. "1 activity", "3 activities" */
    fun count(n: Int) = "$n ${if (n == 1) one else many}"

    companion object {
        fun fromCode(code: String) = entries.first { it.code == code }
    }
}

/** Identifies one record across the four tables. */
data class RecordKey(val kind: RecordKind, val id: String)

/** Which records to show: record types plus a time window (epoch ms, inclusive). */
data class RecordQuery(val kinds: Set<RecordKind>, val from: Long, val to: Long)

/** "2 blood sugar readings, 1 activity" — in a fixed order. */
fun describeKeys(keys: Collection<RecordKey>): String {
    val byKind = keys.groupingBy { it.kind }.eachCount()
    return RecordKind.entries.mapNotNull { k -> byKind[k]?.let { k.count(it) } }.joinToString(", ")
}

/** The combined records list and bulk delete / undo. */
@Singleton
class RecordsRepository @Inject constructor(
    private val db: AppDatabase,
    private val dao: RecordsDao,
    private val syncScheduler: SyncScheduler,
) {
    fun observe(userId: String, q: RecordQuery, limit: Int): Flow<List<RecordRow>> =
        dao.observe(userId, q.from, q.to, RecordKind.GLUCOSE in q.kinds, RecordKind.BLOOD_PRESSURE in q.kinds,
            RecordKind.HBA1C in q.kinds, RecordKind.ACTIVITY in q.kinds, limit)

    fun observeCounts(userId: String, q: RecordQuery): Flow<Map<RecordKind, Int>> =
        dao.observeCounts(userId, q.from, q.to, RecordKind.GLUCOSE in q.kinds, RecordKind.BLOOD_PRESSURE in q.kinds,
            RecordKind.HBA1C in q.kinds, RecordKind.ACTIVITY in q.kinds)
            .map { list -> list.associate { RecordKind.fromCode(it.kind) to it.n } }

    suspend fun keys(userId: String, q: RecordQuery): List<RecordKey> =
        dao.keys(userId, q.from, q.to, RecordKind.GLUCOSE in q.kinds, RecordKind.BLOOD_PRESSURE in q.kinds,
            RecordKind.HBA1C in q.kinds, RecordKind.ACTIVITY in q.kinds)
            .map { RecordKey(RecordKind.fromCode(it.kind), it.id) }

    /** Soft-deletes the records (they are removed from the server at the next sync). Returns how many changed. */
    suspend fun delete(userId: String, keys: Collection<RecordKey>): Int = setDeleted(userId, keys, deleted = true)

    /** Undo: brings deleted records back, on this phone and on the server. */
    suspend fun restore(userId: String, keys: Collection<RecordKey>): Int = setDeleted(userId, keys, deleted = false)

    private suspend fun setDeleted(userId: String, keys: Collection<RecordKey>, deleted: Boolean): Int {
        if (keys.isEmpty()) return 0
        val now = System.currentTimeMillis()
        var changed = 0
        db.withTransaction {
            for ((kind, ids) in keys.groupBy({ it.kind }, { it.id })) {
                // SQLite limits how many values one query can take, so go in chunks.
                for (part in ids.chunked(CHUNK)) {
                    changed += when (kind) {
                        RecordKind.GLUCOSE -> dao.markGlucose(userId, part, deleted, now)
                        RecordKind.BLOOD_PRESSURE -> dao.markBp(userId, part, deleted, now)
                        RecordKind.HBA1C -> dao.markHba1c(userId, part, deleted, now)
                        RecordKind.ACTIVITY -> dao.markActivities(userId, part, deleted, now)
                    }
                }
            }
        }
        syncScheduler.syncNow() // one upload for the whole batch
        return changed
    }

    private companion object {
        const val CHUNK = 500
    }
}
