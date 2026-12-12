package com.healthtrack.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.data.local.ActivityEntity
import com.healthtrack.app.data.local.BloodPressureEntity
import com.healthtrack.app.data.local.GlucoseEntity
import com.healthtrack.app.data.repository.HealthRepository
import com.healthtrack.app.data.session.GUEST_USER_ID
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.data.session.user
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.domain.Targets
import com.healthtrack.app.domain.UserProfile
import com.healthtrack.app.sync.SyncScheduler
import com.healthtrack.app.sync.SyncStatus
import com.healthtrack.app.ui.common.Dates
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

data class HomeState(
    val user: UserProfile? = null,
    val targets: Targets = Targets(),
    val latestGlucose: GlucoseEntity? = null,
    val latestBp: BloodPressureEntity? = null,
    val todayGlucoseCount: Int = 0,
    val todayActivities: List<ActivityEntity> = emptyList(),
    val pending: Int = 0,
    val syncStatus: SyncStatus = SyncStatus.IDLE,
) {
    /** Using the app without an account: data is on this phone only. */
    val isGuest get() = user?.id == GUEST_USER_ID
    val todayMinutes get() = todayActivities.sumOf { it.durationMinutes }
    val todayCalories get() = todayActivities.sumOf { it.caloriesBurned }
    val todayDistance get() = todayActivities.sumOf { it.distanceKm ?: 0.0 }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    session: SessionManager,
    repo: HealthRepository,
    private val sync: SyncScheduler,
) : ViewModel() {

    private val user = session.state.map { it.user }.filterNotNull()

    val state: StateFlow<HomeState> = user.flatMapLatest { u ->
        val today = LocalDate.now(Dates.zone)
        val from = Dates.startOfDay(today)
        val to = Dates.endOfDay(today)
        val readings = combine(
            repo.latestGlucose(u.id),
            repo.latestBp(u.id),
            repo.glucoseInRange(u.id, from, to),
            repo.activitiesInRange(u.id, from, to),
        ) { g, b, todayG, acts -> HomeState(u, latestGlucose = g, latestBp = b, todayGlucoseCount = todayG.size, todayActivities = acts) }

        combine(readings, session.observeTargets(u.id), repo.pendingCount(u.id), sync.observeStatus()) { s, t, p, st ->
            s.copy(targets = t, pending = p, syncStatus = st)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun syncNow() = sync.syncNow()
}
