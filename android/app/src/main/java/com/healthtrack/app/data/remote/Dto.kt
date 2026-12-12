package com.healthtrack.app.data.remote

import kotlinx.serialization.Serializable

// All timestamps are epoch milliseconds (UTC). Glucose is always mg/dL.

@Serializable
data class RegisterRequest(
    val name: String,
    val email: String,
    val password: String,
    val weightKg: Double? = null,
    val glucoseUnit: String = "MG_DL",
)

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class ForgotPasswordRequest(val email: String)

@Serializable
data class ResetPasswordRequest(val email: String, val code: String, val newPassword: String)

@Serializable
data class UserDto(
    val id: String,
    val name: String,
    val email: String,
    val weightKg: Double? = null,
    val glucoseUnit: String = "MG_DL",
)

@Serializable
data class AuthResponse(
    val accessToken: String,
    val refreshToken: String,
    val user: UserDto,
)

@Serializable
data class TokenResponse(val accessToken: String, val refreshToken: String)

@Serializable
data class UpdateProfileRequest(
    val name: String,
    val weightKg: Double?,
    val glucoseUnit: String,
)

@Serializable
data class MessageResponse(val message: String = "")

@Serializable
data class ErrorResponse(val message: String = "Something went wrong")

@Serializable
data class GlucoseDto(
    val id: String,
    val measuredAt: Long,
    val valueMgdl: Double,
    val context: String,
    val note: String? = null,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class BloodPressureDto(
    val id: String,
    val measuredAt: Long,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int? = null,
    val note: String? = null,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class ActivityDto(
    val id: String,
    val performedAt: Long,
    val type: String,
    val durationMinutes: Int,
    val distanceKm: Double? = null,
    val caloriesBurned: Int,
    val note: String? = null,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class Hba1cDto(
    val id: String,
    val measuredAt: Long,
    val percent: Double,
    val note: String? = null,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class SyncPushRequest(
    val glucose: List<GlucoseDto> = emptyList(),
    val bloodPressure: List<BloodPressureDto> = emptyList(),
    val activities: List<ActivityDto> = emptyList(),
    val hba1c: List<Hba1cDto> = emptyList(),
)

@Serializable
data class SyncPushResponse(
    /** IDs the server accepted (or already had a newer version of). */
    val acceptedIds: List<String> = emptyList(),
)

@Serializable
data class SyncPullResponse(
    val glucose: List<GlucoseDto> = emptyList(),
    val bloodPressure: List<BloodPressureDto> = emptyList(),
    val activities: List<ActivityDto> = emptyList(),
    val hba1c: List<Hba1cDto> = emptyList(),
    /** Server clock at the time of the query; the app sends it back as `since` next time. */
    val serverTime: Long,
)
