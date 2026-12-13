package com.healthtrack.app.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * One row of the combined records list (all four record types in one list).
 * What num1..num3 and tag hold depends on [kind]:
 *  - "G" blood sugar:    num1 = mg/dL, tag = context
 *  - "B" blood pressure: num1 = systolic, num2 = diastolic, num3 = pulse
 *  - "H" HbA1c:          num1 = percent
 *  - "A" activity:       num1 = minutes, num2 = km, num3 = kcal, tag = type
 */
data class RecordRow(
    val kind: String,
    val id: String,
    val time: Long,
    val pendingSync: Boolean,
    val num1: Double?,
    val num2: Double?,
    val num3: Double?,
    val tag: String?,
    val note: String?,
)

data class KindCount(val kind: String, val n: Int)

data class RecordKeyRow(val kind: String, val id: String)

/**
 * Every visible (not deleted) record of one user in a time window.
 * :g :b :h :a switch each record type on (1) or off (0) for the type filter.
 */
private const val ALL_RECORDS =
    "SELECT 'G' AS kind, id, measuredAt AS time, pendingSync, valueMgdl AS num1, NULL AS num2, NULL AS num3, " +
        "context AS tag, note FROM glucose_readings " +
        "WHERE userId = :userId AND deleted = 0 AND measuredAt BETWEEN :from AND :to AND :g = 1 " +
        "UNION ALL " +
        "SELECT 'B', id, measuredAt, pendingSync, systolic, diastolic, pulse, NULL, note FROM blood_pressure_readings " +
        "WHERE userId = :userId AND deleted = 0 AND measuredAt BETWEEN :from AND :to AND :b = 1 " +
        "UNION ALL " +
        "SELECT 'H', id, measuredAt, pendingSync, percent, NULL, NULL, NULL, note FROM hba1c_readings " +
        "WHERE userId = :userId AND deleted = 0 AND measuredAt BETWEEN :from AND :to AND :h = 1 " +
        "UNION ALL " +
        "SELECT 'A', id, performedAt, pendingSync, durationMinutes, distanceKm, caloriesBurned, type, note FROM activities " +
        "WHERE userId = :userId AND deleted = 0 AND performedAt BETWEEN :from AND :to AND :a = 1"

@Dao
interface RecordsDao {

    /** Newest first. [limit] grows as the user scrolls ("load more"). */
    @Query("SELECT * FROM (" + ALL_RECORDS + ") ORDER BY time DESC, id LIMIT :limit")
    fun observe(
        userId: String, from: Long, to: Long,
        g: Boolean, b: Boolean, h: Boolean, a: Boolean, limit: Int,
    ): Flow<List<RecordRow>>

    /** How many records of each type match the filter (for the summary line). */
    @Query("SELECT kind, COUNT(*) AS n FROM (" + ALL_RECORDS + ") GROUP BY kind")
    fun observeCounts(
        userId: String, from: Long, to: Long,
        g: Boolean, b: Boolean, h: Boolean, a: Boolean,
    ): Flow<List<KindCount>>

    /** Every record matching the filter, for "Select all" and "Delete all shown". */
    @Query("SELECT kind, id FROM (" + ALL_RECORDS + ")")
    suspend fun keys(
        userId: String, from: Long, to: Long,
        g: Boolean, b: Boolean, h: Boolean, a: Boolean,
    ): List<RecordKeyRow>

    // ---- Bulk soft delete / restore. Deletes stay soft so they sync to the server. ----
    // A new updatedAt makes the change win over older copies (last write wins), which is
    // also what makes Undo work after the delete has already been uploaded.

    @Query("UPDATE glucose_readings SET deleted = :deleted, pendingSync = 1, updatedAt = :now WHERE userId = :userId AND id IN (:ids)")
    suspend fun markGlucose(userId: String, ids: List<String>, deleted: Boolean, now: Long): Int

    @Query("UPDATE blood_pressure_readings SET deleted = :deleted, pendingSync = 1, updatedAt = :now WHERE userId = :userId AND id IN (:ids)")
    suspend fun markBp(userId: String, ids: List<String>, deleted: Boolean, now: Long): Int

    @Query("UPDATE hba1c_readings SET deleted = :deleted, pendingSync = 1, updatedAt = :now WHERE userId = :userId AND id IN (:ids)")
    suspend fun markHba1c(userId: String, ids: List<String>, deleted: Boolean, now: Long): Int

    @Query("UPDATE activities SET deleted = :deleted, pendingSync = 1, updatedAt = :now WHERE userId = :userId AND id IN (:ids)")
    suspend fun markActivities(userId: String, ids: List<String>, deleted: Boolean, now: Long): Int
}
