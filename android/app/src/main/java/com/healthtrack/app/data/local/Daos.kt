package com.healthtrack.app.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface GlucoseDao {
    @Query(
        """SELECT * FROM glucose_readings
           WHERE userId = :userId AND deleted = 0 AND measuredAt BETWEEN :from AND :to
           ORDER BY measuredAt DESC"""
    )
    fun observeRange(userId: String, from: Long, to: Long): Flow<List<GlucoseEntity>>

    @Query("SELECT * FROM glucose_readings WHERE userId = :userId AND deleted = 0 ORDER BY measuredAt DESC LIMIT 1")
    fun observeLatest(userId: String): Flow<GlucoseEntity?>

    @Query("SELECT * FROM glucose_readings WHERE id = :id")
    suspend fun getById(id: String): GlucoseEntity?

    @Query("SELECT * FROM glucose_readings WHERE userId = :userId AND pendingSync = 1")
    suspend fun getPending(userId: String): List<GlucoseEntity>

    @Query("UPDATE glucose_readings SET pendingSync = 0 WHERE id IN (:ids) AND updatedAt <= :upTo")
    suspend fun markSynced(ids: List<String>, upTo: Long)

    @Query("SELECT COUNT(*) FROM glucose_readings WHERE userId = :userId AND pendingSync = 1")
    fun observePendingCount(userId: String): Flow<Int>

    @Upsert
    suspend fun upsert(item: GlucoseEntity)

    @Upsert
    suspend fun upsertAll(items: List<GlucoseEntity>)

    @Query("DELETE FROM glucose_readings WHERE userId = :userId")
    suspend fun deleteAllForUser(userId: String)

    // ---- Guest → account hand-over ----
    @Query("SELECT COUNT(*) FROM glucose_readings WHERE userId = :userId AND deleted = 0")
    suspend fun count(userId: String): Int

    /** Records the guest deleted never need to reach the server. */
    @Query("DELETE FROM glucose_readings WHERE userId = :userId AND deleted = 1")
    suspend fun purgeDeleted(userId: String)

    /** Gives every record to the new owner and queues it for upload. */
    @Query("UPDATE glucose_readings SET userId = :toUserId, pendingSync = 1 WHERE userId = :fromUserId")
    suspend fun reassign(fromUserId: String, toUserId: String)
}

@Dao
interface BloodPressureDao {
    @Query(
        """SELECT * FROM blood_pressure_readings
           WHERE userId = :userId AND deleted = 0 AND measuredAt BETWEEN :from AND :to
           ORDER BY measuredAt DESC"""
    )
    fun observeRange(userId: String, from: Long, to: Long): Flow<List<BloodPressureEntity>>

    @Query("SELECT * FROM blood_pressure_readings WHERE userId = :userId AND deleted = 0 ORDER BY measuredAt DESC LIMIT 1")
    fun observeLatest(userId: String): Flow<BloodPressureEntity?>

    @Query("SELECT * FROM blood_pressure_readings WHERE id = :id")
    suspend fun getById(id: String): BloodPressureEntity?

    @Query("SELECT * FROM blood_pressure_readings WHERE userId = :userId AND pendingSync = 1")
    suspend fun getPending(userId: String): List<BloodPressureEntity>

    @Query("UPDATE blood_pressure_readings SET pendingSync = 0 WHERE id IN (:ids) AND updatedAt <= :upTo")
    suspend fun markSynced(ids: List<String>, upTo: Long)

    @Query("SELECT COUNT(*) FROM blood_pressure_readings WHERE userId = :userId AND pendingSync = 1")
    fun observePendingCount(userId: String): Flow<Int>

    @Upsert
    suspend fun upsert(item: BloodPressureEntity)

    @Upsert
    suspend fun upsertAll(items: List<BloodPressureEntity>)

    @Query("DELETE FROM blood_pressure_readings WHERE userId = :userId")
    suspend fun deleteAllForUser(userId: String)

    // ---- Guest → account hand-over ----
    @Query("SELECT COUNT(*) FROM blood_pressure_readings WHERE userId = :userId AND deleted = 0")
    suspend fun count(userId: String): Int

    /** Records the guest deleted never need to reach the server. */
    @Query("DELETE FROM blood_pressure_readings WHERE userId = :userId AND deleted = 1")
    suspend fun purgeDeleted(userId: String)

    /** Gives every record to the new owner and queues it for upload. */
    @Query("UPDATE blood_pressure_readings SET userId = :toUserId, pendingSync = 1 WHERE userId = :fromUserId")
    suspend fun reassign(fromUserId: String, toUserId: String)
}

@Dao
interface ActivityDao {
    @Query(
        """SELECT * FROM activities
           WHERE userId = :userId AND deleted = 0 AND performedAt BETWEEN :from AND :to
           ORDER BY performedAt DESC"""
    )
    fun observeRange(userId: String, from: Long, to: Long): Flow<List<ActivityEntity>>

    @Query("SELECT * FROM activities WHERE id = :id")
    suspend fun getById(id: String): ActivityEntity?

    @Query("SELECT * FROM activities WHERE userId = :userId AND pendingSync = 1")
    suspend fun getPending(userId: String): List<ActivityEntity>

    @Query("UPDATE activities SET pendingSync = 0 WHERE id IN (:ids) AND updatedAt <= :upTo")
    suspend fun markSynced(ids: List<String>, upTo: Long)

    @Query("SELECT COUNT(*) FROM activities WHERE userId = :userId AND pendingSync = 1")
    fun observePendingCount(userId: String): Flow<Int>

    @Upsert
    suspend fun upsert(item: ActivityEntity)

    @Upsert
    suspend fun upsertAll(items: List<ActivityEntity>)

    @Query("DELETE FROM activities WHERE userId = :userId")
    suspend fun deleteAllForUser(userId: String)

    // ---- Guest → account hand-over ----
    @Query("SELECT COUNT(*) FROM activities WHERE userId = :userId AND deleted = 0")
    suspend fun count(userId: String): Int

    /** Records the guest deleted never need to reach the server. */
    @Query("DELETE FROM activities WHERE userId = :userId AND deleted = 1")
    suspend fun purgeDeleted(userId: String)

    /** Gives every record to the new owner and queues it for upload. */
    @Query("UPDATE activities SET userId = :toUserId, pendingSync = 1 WHERE userId = :fromUserId")
    suspend fun reassign(fromUserId: String, toUserId: String)
}

@Dao
interface Hba1cDao {
    @Query(
        """SELECT * FROM hba1c_readings
           WHERE userId = :userId AND deleted = 0 AND measuredAt BETWEEN :from AND :to
           ORDER BY measuredAt DESC"""
    )
    fun observeRange(userId: String, from: Long, to: Long): Flow<List<Hba1cEntity>>

    @Query("SELECT * FROM hba1c_readings WHERE userId = :userId AND deleted = 0 ORDER BY measuredAt DESC LIMIT 1")
    fun observeLatest(userId: String): Flow<Hba1cEntity?>

    @Query("SELECT * FROM hba1c_readings WHERE id = :id")
    suspend fun getById(id: String): Hba1cEntity?

    @Query("SELECT * FROM hba1c_readings WHERE userId = :userId AND pendingSync = 1")
    suspend fun getPending(userId: String): List<Hba1cEntity>

    @Query("UPDATE hba1c_readings SET pendingSync = 0 WHERE id IN (:ids) AND updatedAt <= :upTo")
    suspend fun markSynced(ids: List<String>, upTo: Long)

    @Query("SELECT COUNT(*) FROM hba1c_readings WHERE userId = :userId AND pendingSync = 1")
    fun observePendingCount(userId: String): Flow<Int>

    @Upsert
    suspend fun upsert(item: Hba1cEntity)

    @Upsert
    suspend fun upsertAll(items: List<Hba1cEntity>)

    @Query("DELETE FROM hba1c_readings WHERE userId = :userId")
    suspend fun deleteAllForUser(userId: String)

    // ---- Guest → account hand-over ----
    @Query("SELECT COUNT(*) FROM hba1c_readings WHERE userId = :userId AND deleted = 0")
    suspend fun count(userId: String): Int

    @Query("DELETE FROM hba1c_readings WHERE userId = :userId AND deleted = 1")
    suspend fun purgeDeleted(userId: String)

    @Query("UPDATE hba1c_readings SET userId = :toUserId, pendingSync = 1 WHERE userId = :fromUserId")
    suspend fun reassign(fromUserId: String, toUserId: String)
}
