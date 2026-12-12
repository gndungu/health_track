package com.healthtrack.app.data.remote

import com.healthtrack.app.data.session.SessionManager
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import javax.inject.Inject
import javax.inject.Singleton

/** Adds `Authorization: Bearer <token>` to every request except the public auth endpoints. */
@Singleton
class AuthInterceptor @Inject constructor(
    private val session: SessionManager,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        val isPublic = PUBLIC_PATHS.any { path.endsWith(it) }
        val token = if (isPublic) null else session.accessTokenBlocking()
        val authed = if (token != null) {
            request.newBuilder().header("Authorization", "Bearer $token").build()
        } else request
        return chain.proceed(authed)
    }

    companion object {
        val PUBLIC_PATHS = listOf(
            "auth/register", "auth/login", "auth/refresh",
            "auth/forgot-password", "auth/reset-password",
        )
    }
}

/**
 * Called by OkHttp when the server answers 401. Uses the refresh token to get a new
 * access token and retries once. If refresh fails, the user is logged out, and the
 * app's navigation returns to the login screen automatically.
 */
@Singleton
class TokenAuthenticator @Inject constructor(
    private val session: SessionManager,
    private val refreshService: AuthRefreshService,
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 2) return null // already retried
        val path = response.request.url.encodedPath
        if (AuthInterceptor.PUBLIC_PATHS.any { path.endsWith(it) }) return null

        synchronized(this) {
            val current = session.accessTokenBlocking() ?: return null
            val usedToken = response.request.header("Authorization")?.removePrefix("Bearer ")

            // Another request refreshed while we waited — just retry with the new token.
            if (usedToken != null && usedToken != current) {
                return response.request.newBuilder().header("Authorization", "Bearer $current").build()
            }

            val refresh = session.refreshTokenBlocking() ?: return null
            val result = runCatching { refreshService.refresh(RefreshRequest(refresh)).execute() }.getOrNull()
            val body = result?.body()
            if (result == null || !result.isSuccessful || body == null) {
                if (result != null && result.code() in listOf(400, 401, 403)) {
                    session.clearBlocking() // refresh token expired or revoked
                }
                return null
            }
            session.updateTokensBlocking(body.accessToken, body.refreshToken)
            return response.request.newBuilder()
                .header("Authorization", "Bearer ${body.accessToken}")
                .build()
        }
    }

    private fun responseCount(response: Response): Int {
        var r: Response? = response
        var count = 1
        while (r?.priorResponse != null) {
            count++
            r = r.priorResponse
        }
        return count
    }
}
