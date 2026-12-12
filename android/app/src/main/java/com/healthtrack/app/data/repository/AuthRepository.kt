package com.healthtrack.app.data.repository

import androidx.room.withTransaction
import com.healthtrack.app.data.local.ActivityDao
import com.healthtrack.app.data.local.AppDatabase
import com.healthtrack.app.data.local.BloodPressureDao
import com.healthtrack.app.data.local.GlucoseDao
import com.healthtrack.app.data.local.Hba1cDao
import com.healthtrack.app.data.remote.ApiService
import com.healthtrack.app.data.remote.ForgotPasswordRequest
import com.healthtrack.app.data.remote.LoginRequest
import com.healthtrack.app.data.remote.RefreshRequest
import com.healthtrack.app.data.remote.RegisterRequest
import com.healthtrack.app.data.remote.ResetPasswordRequest
import com.healthtrack.app.data.remote.UpdateProfileRequest
import com.healthtrack.app.data.remote.UserDto
import com.healthtrack.app.data.remote.toUserMessage
import com.healthtrack.app.data.session.GUEST_USER_ID
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.UserProfile
import com.healthtrack.app.sync.SyncScheduler
import javax.inject.Inject
import javax.inject.Singleton

/** Wraps a result so screens can show a friendly error message. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Err(val message: String) : Outcome<Nothing>
}

private inline fun <T> attempt(block: () -> T): Outcome<T> =
    try {
        Outcome.Ok(block())
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Throwable) {
        Outcome.Err(e.toUserMessage())
    }

fun UserDto.toProfile() = UserProfile(
    id = id, name = name, email = email, weightKg = weightKg,
    glucoseUnit = GlucoseUnit.from(glucoseUnit),
)

@Singleton
class AuthRepository @Inject constructor(
    private val db: AppDatabase,
    private val api: ApiService,
    private val session: SessionManager,
    private val glucoseDao: GlucoseDao,
    private val bpDao: BloodPressureDao,
    private val activityDao: ActivityDao,
    private val hba1cDao: Hba1cDao,
    private val syncScheduler: SyncScheduler,
) {
    suspend fun register(
        name: String, email: String, password: String,
        weightKg: Double?, unit: GlucoseUnit,
    ): Outcome<Unit> = attempt {
        val res = api.register(RegisterRequest(name.trim(), email.trim().lowercase(), password, weightKg, unit.name))
        claimGuestData(res.user.id)
        session.saveLogin(res.accessToken, res.refreshToken, res.user.toProfile())
        syncScheduler.startPeriodic()
        syncScheduler.syncNow() // uploads everything recorded as a guest
    }

    suspend fun login(email: String, password: String): Outcome<Unit> = attempt {
        val res = api.login(LoginRequest(email.trim().lowercase(), password))
        claimGuestData(res.user.id) // a guest logging in to an existing account keeps their records
        session.saveLogin(res.accessToken, res.refreshToken, res.user.toProfile())
        syncScheduler.startPeriodic()
        syncScheduler.syncNow() // uploads any guest records and downloads this user's history
    }

    /** Starts using the app without an account. */
    suspend fun continueAsGuest() = session.startGuest()

    /** How many records were captured as a guest (shown before they register or log in). */
    suspend fun guestRecordCount(): Int =
        glucoseDao.count(GUEST_USER_ID) + bpDao.count(GUEST_USER_ID) +
            activityDao.count(GUEST_USER_ID) + hba1cDao.count(GUEST_USER_ID)

    /**
     * Hands everything recorded as a guest to [userId] and marks it for upload.
     * Runs before the session is saved, so the screens never show an empty account.
     * Does nothing if the person was never a guest.
     */
    private suspend fun claimGuestData(userId: String) {
        if (!session.isGuest()) return
        db.withTransaction {
            glucoseDao.purgeDeleted(GUEST_USER_ID)
            bpDao.purgeDeleted(GUEST_USER_ID)
            activityDao.purgeDeleted(GUEST_USER_ID)
            hba1cDao.purgeDeleted(GUEST_USER_ID)
            glucoseDao.reassign(GUEST_USER_ID, userId)
            bpDao.reassign(GUEST_USER_ID, userId)
            activityDao.reassign(GUEST_USER_ID, userId)
            hba1cDao.reassign(GUEST_USER_ID, userId)
        }
        session.moveGuestTargets(userId)
    }

    suspend fun forgotPassword(email: String): Outcome<Unit> = attempt {
        api.forgotPassword(ForgotPasswordRequest(email.trim().lowercase()))
        Unit
    }

    suspend fun resetPassword(email: String, code: String, newPassword: String): Outcome<Unit> = attempt {
        api.resetPassword(ResetPasswordRequest(email.trim().lowercase(), code.trim(), newPassword))
        Unit
    }

    suspend fun updateProfile(name: String, weightKg: Double?, unit: GlucoseUnit): Outcome<Unit> = attempt {
        if (session.isGuest()) {
            session.updateGuestProfile(name.trim(), weightKg, unit) // no server for guests
            return@attempt
        }
        val current = session.current() ?: error("Not logged in")
        // Save locally first so the app reflects the change even offline.
        session.updateUser(current.user.copy(name = name.trim(), weightKg = weightKg, glucoseUnit = unit))
        val updated = api.updateMe(UpdateProfileRequest(name.trim(), weightKg, unit.name))
        session.updateUser(updated.toProfile())
    }

    /**
     * Logs out. Local data for this user stays on the phone (filtered by user id),
     * so it is not shown to the next person who logs in and is still there if
     * they log back in. Pass [wipeLocal] = true to remove it from this device.
     */
    suspend fun logout(wipeLocal: Boolean) {
        val s = session.current() ?: return
        runCatching { api.logout(RefreshRequest(s.refreshToken)) }
        if (wipeLocal) wipeLocalData(s.user.id)
        syncScheduler.stop()
        session.clear()
    }

    suspend fun deleteAccount(): Outcome<Unit> = attempt {
        val s = session.current() ?: error("Not logged in")
        api.deleteMe()
        wipeLocalData(s.user.id)
        syncScheduler.stop()
        session.clear()
    }

    private suspend fun wipeLocalData(userId: String) {
        glucoseDao.deleteAllForUser(userId)
        bpDao.deleteAllForUser(userId)
        activityDao.deleteAllForUser(userId)
        hba1cDao.deleteAllForUser(userId)
        session.setLastSyncAt(userId, 0L)
    }
}
