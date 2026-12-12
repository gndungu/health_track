package com.healthtrack.app.data.remote

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Query

/** Endpoints the app uses. The full contract is documented in API.md. */
interface ApiService {

    // ---- Auth (no token needed) ----
    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): AuthResponse

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): AuthResponse

    @POST("auth/forgot-password")
    suspend fun forgotPassword(@Body body: ForgotPasswordRequest): MessageResponse

    @POST("auth/reset-password")
    suspend fun resetPassword(@Body body: ResetPasswordRequest): MessageResponse

    @POST("auth/logout")
    suspend fun logout(@Body body: RefreshRequest): MessageResponse

    // ---- Profile ----
    @GET("users/me")
    suspend fun me(): UserDto

    @PUT("users/me")
    suspend fun updateMe(@Body body: UpdateProfileRequest): UserDto

    @DELETE("users/me")
    suspend fun deleteMe(): MessageResponse

    // ---- Sync ----
    @POST("sync/push")
    suspend fun push(@Body body: SyncPushRequest): SyncPushResponse

    @GET("sync/pull")
    suspend fun pull(@Query("since") since: Long): SyncPullResponse
}

/** Separate interface used only by the token authenticator (avoids a dependency cycle). */
interface AuthRefreshService {
    @POST("auth/refresh")
    fun refresh(@Body body: RefreshRequest): retrofit2.Call<TokenResponse>
}
