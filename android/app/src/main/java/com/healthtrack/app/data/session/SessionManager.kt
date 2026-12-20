package com.healthtrack.app.data.session

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.Targets
import com.healthtrack.app.domain.UserProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "session")

data class Session(
    val accessToken: String,
    val refreshToken: String,
    val user: UserProfile,
)

sealed interface SessionState {
    data object Loading : SessionState
    data object LoggedOut : SessionState
    data class LoggedIn(val session: Session) : SessionState

    /** Using the app without an account. Data stays on this phone until they register or log in. */
    data class Guest(val user: UserProfile) : SessionState
}

/** The person whose data is shown: the logged-in user or the guest. Null when logged out. */
val SessionState.user: UserProfile?
    get() = when (this) {
        is SessionState.LoggedIn -> session.user
        is SessionState.Guest -> user
        else -> null
    }

/** Local-only user id for records captured without an account. */
const val GUEST_USER_ID = "guest"


/**
 * Stores the logged-in user and their tokens.
 *
 * Note: DataStore files live in the app's private storage (not readable by other apps).
 * For extra protection on rooted devices, wrap the tokens with the Android Keystore
 * (e.g. Tink / EncryptedFile) before production.
 */
@Singleton
class SessionManager @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val store = context.dataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private object Keys {
        val ACCESS = stringPreferencesKey("access_token")
        val REFRESH = stringPreferencesKey("refresh_token")
        val USER_ID = stringPreferencesKey("user_id")
        val NAME = stringPreferencesKey("name")
        val EMAIL = stringPreferencesKey("email")
        val WEIGHT = doublePreferencesKey("weight_kg")
        val UNIT = stringPreferencesKey("glucose_unit")

        val GUEST = booleanPreferencesKey("guest_mode")
        val GUEST_NAME = stringPreferencesKey("guest_name")
        val GUEST_WEIGHT = doublePreferencesKey("guest_weight_kg")
        val GUEST_UNIT = stringPreferencesKey("guest_glucose_unit")

        fun lastSync(uid: String) = longPreferencesKey("last_sync_$uid")
        fun gLow(uid: String) = doublePreferencesKey("t_glow_$uid")
        fun gHigh(uid: String) = doublePreferencesKey("t_ghigh_$uid")
        fun sysHigh(uid: String) = intPreferencesKey("t_syshigh_$uid")
        fun diaHigh(uid: String) = intPreferencesKey("t_diahigh_$uid")
        fun sysLow(uid: String) = intPreferencesKey("t_syslow_$uid")
        fun diaLow(uid: String) = intPreferencesKey("t_dialow_$uid")
        fun a1cHigh(uid: String) = doublePreferencesKey("t_a1chigh_$uid")
        fun features(uid: String) = stringSetPreferencesKey("features_$uid")
    }

    val state: StateFlow<SessionState> = store.data
        .map { p ->
            val session = p.toSession()
            when {
                session != null -> SessionState.LoggedIn(session)
                p[Keys.GUEST] == true -> SessionState.Guest(p.toGuest())
                else -> SessionState.LoggedOut
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, SessionState.Loading)

    private fun Preferences.toGuest() = UserProfile(
        id = GUEST_USER_ID,
        name = this[Keys.GUEST_NAME] ?: "",
        email = "",
        weightKg = this[Keys.GUEST_WEIGHT],
        glucoseUnit = GlucoseUnit.from(this[Keys.GUEST_UNIT]),
    )

    private fun Preferences.toSession(): Session? {
        val access = this[Keys.ACCESS] ?: return null
        val refresh = this[Keys.REFRESH] ?: return null
        val uid = this[Keys.USER_ID] ?: return null
        return Session(
            accessToken = access,
            refreshToken = refresh,
            user = UserProfile(
                id = uid,
                name = this[Keys.NAME].orEmpty(),
                email = this[Keys.EMAIL].orEmpty(),
                weightKg = this[Keys.WEIGHT],
                glucoseUnit = GlucoseUnit.from(this[Keys.UNIT]),
            ),
        )
    }

    /** The logged-in session (with tokens). Null for guests. */
    suspend fun current(): Session? = store.data.first().toSession()

    /** Whoever's data is being recorded: the logged-in user or the guest. */
    suspend fun currentUser(): UserProfile? {
        val p = store.data.first()
        return p.toSession()?.user ?: if (p[Keys.GUEST] == true) p.toGuest() else null
    }

    suspend fun isGuest(): Boolean = store.data.first().let { it.toSession() == null && it[Keys.GUEST] == true }

    /** Starts using the app without an account. */
    suspend fun startGuest() {
        store.edit { it[Keys.GUEST] = true }
    }

    suspend fun updateGuestProfile(name: String, weightKg: Double?, unit: GlucoseUnit) {
        store.edit { p ->
            p[Keys.GUEST_NAME] = name
            p[Keys.GUEST_UNIT] = unit.name
            if (weightKg != null) p[Keys.GUEST_WEIGHT] = weightKg else p.remove(Keys.GUEST_WEIGHT)
        }
    }

    /** Moves the guest's target ranges to a real account (when a guest registers or logs in). */
    suspend fun moveGuestTargets(toUserId: String) {
        store.edit { p ->
            fun <T> move(from: Preferences.Key<T>, to: Preferences.Key<T>) {
                p[from]?.let { p[to] = it }
                p.remove(from)
            }
            val g = GUEST_USER_ID
            move(Keys.gLow(g), Keys.gLow(toUserId))
            move(Keys.gHigh(g), Keys.gHigh(toUserId))
            move(Keys.sysHigh(g), Keys.sysHigh(toUserId))
            move(Keys.diaHigh(g), Keys.diaHigh(toUserId))
            move(Keys.sysLow(g), Keys.sysLow(toUserId))
            move(Keys.diaLow(g), Keys.diaLow(toUserId))
            move(Keys.a1cHigh(g), Keys.a1cHigh(toUserId))
            move(Keys.features(g), Keys.features(toUserId))
        }
    }

    /** Used by OkHttp interceptors, which run on background threads. */
    fun accessTokenBlocking(): String? = runBlocking { store.data.first()[Keys.ACCESS] }
    fun refreshTokenBlocking(): String? = runBlocking { store.data.first()[Keys.REFRESH] }

    suspend fun saveLogin(accessToken: String, refreshToken: String, user: UserProfile) {
        store.edit { p ->
            p[Keys.ACCESS] = accessToken
            p[Keys.REFRESH] = refreshToken
            writeUser(p, user)
            // Leaving guest mode: the guest's data now belongs to this account.
            p.remove(Keys.GUEST)
            p.remove(Keys.GUEST_NAME)
            p.remove(Keys.GUEST_WEIGHT)
            p.remove(Keys.GUEST_UNIT)
        }
    }

    fun updateTokensBlocking(accessToken: String, refreshToken: String) = runBlocking {
        store.edit { p ->
            p[Keys.ACCESS] = accessToken
            p[Keys.REFRESH] = refreshToken
        }
    }

    suspend fun updateUser(user: UserProfile) {
        store.edit { p -> writeUser(p, user) }
    }

    private fun writeUser(p: androidx.datastore.preferences.core.MutablePreferences, user: UserProfile) {
        p[Keys.USER_ID] = user.id
        p[Keys.NAME] = user.name
        p[Keys.EMAIL] = user.email
        p[Keys.UNIT] = user.glucoseUnit.name
        if (user.weightKg != null) p[Keys.WEIGHT] = user.weightKg else p.remove(Keys.WEIGHT)
    }

    /** Logs out: removes tokens and profile. Per-user sync times and targets are kept. */
    suspend fun clear() {
        store.edit { p ->
            listOf(Keys.ACCESS, Keys.REFRESH, Keys.USER_ID, Keys.NAME, Keys.EMAIL, Keys.UNIT).forEach { p.remove(it) }
            p.remove(Keys.WEIGHT)
        }
    }

    fun clearBlocking() = runBlocking { clear() }

    suspend fun lastSyncAt(userId: String): Long = store.data.first()[Keys.lastSync(userId)] ?: 0L

    suspend fun setLastSyncAt(userId: String, time: Long) {
        store.edit { it[Keys.lastSync(userId)] = time }
    }

    fun observeLastSyncAt(userId: String): Flow<Long> =
        store.data.map { it[Keys.lastSync(userId)] ?: 0L }

    fun observeTargets(userId: String): Flow<Targets> = store.data.map { p ->
        val d = Targets()
        Targets(
            glucoseLowMgdl = p[Keys.gLow(userId)] ?: d.glucoseLowMgdl,
            glucoseHighMgdl = p[Keys.gHigh(userId)] ?: d.glucoseHighMgdl,
            systolicHigh = p[Keys.sysHigh(userId)] ?: d.systolicHigh,
            diastolicHigh = p[Keys.diaHigh(userId)] ?: d.diastolicHigh,
            systolicLow = p[Keys.sysLow(userId)] ?: d.systolicLow,
            diastolicLow = p[Keys.diaLow(userId)] ?: d.diastolicLow,
            hba1cHigh = p[Keys.a1cHigh(userId)] ?: d.hba1cHigh,
        )
    }

    suspend fun saveTargets(userId: String, t: Targets) {
        store.edit { p ->
            p[Keys.gLow(userId)] = t.glucoseLowMgdl
            p[Keys.gHigh(userId)] = t.glucoseHighMgdl
            p[Keys.sysHigh(userId)] = t.systolicHigh
            p[Keys.diaHigh(userId)] = t.diastolicHigh
            p[Keys.sysLow(userId)] = t.systolicLow
            p[Keys.diaLow(userId)] = t.diastolicLow
            p[Keys.a1cHigh(userId)] = t.hba1cHigh
        }
    }

    // ---------------- What the person tracks ----------------

    /** Which features this person uses. Defaults to everything. */
    fun observeFeatures(userId: String): Flow<Set<Feature>> =
        store.data.map { Feature.parse(it[Keys.features(userId)]) }.distinctUntilChanged()

    /** Features for whoever is using the app right now (logged in or guest). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeCurrentFeatures(): Flow<Set<Feature>> =
        state.map { it.user?.id }.distinctUntilChanged()
            .flatMapLatest { uid -> if (uid == null) flowOf(Feature.ALL) else observeFeatures(uid) }

    /** Saves the choice. At least one feature must stay on. */
    suspend fun saveFeatures(userId: String, features: Set<Feature>) {
        require(features.isNotEmpty()) { "Keep at least one feature on" }
        store.edit { it[Keys.features(userId)] = features.map { f -> f.name }.toSet() }
    }
}
