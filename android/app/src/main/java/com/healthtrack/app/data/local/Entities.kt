package com.healthtrack.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Every row carries:
 *  - id         UUID generated on the phone, so offline entries never collide on the server
 *  - userId     owner — this is what makes the app multi-user
 *  - updatedAt  last change time (ms), used for last-write-wins sync
 *  - deleted    soft delete, so deletions also sync
 *  - pendingSync true until the server has accepted the latest version
 */

@Entity(
    tableName = "glucose_readings",
    indices = [Index("userId", "measuredAt"), Index("userId", "pendingSync")]
)
data class GlucoseEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val measuredAt: Long,
    val valueMgdl: Double,
    val context: String,
    val note: String?,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
)

@Entity(
    tableName = "blood_pressure_readings",
    indices = [Index("userId", "measuredAt"), Index("userId", "pendingSync")]
)
data class BloodPressureEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val measuredAt: Long,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int?,
    val note: String?,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
)

@Entity(
    tableName = "activities",
    indices = [Index("userId", "performedAt"), Index("userId", "pendingSync")]
)
data class ActivityEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val performedAt: Long,
    val type: String,
    val durationMinutes: Int,
    val distanceKm: Double?,
    val caloriesBurned: Int,
    val note: String?,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
)

/** HbA1c lab result, stored as a percentage (e.g. 6.8). */
@Entity(
    tableName = "hba1c_readings",
    indices = [Index("userId", "measuredAt"), Index("userId", "pendingSync")]
)
data class Hba1cEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val measuredAt: Long,
    val percent: Double,
    val note: String?,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val pendingSync: Boolean = true,
)
