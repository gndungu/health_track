package com.healthtrack.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.data.local.ActivityEntity
import com.healthtrack.app.data.local.BloodPressureEntity
import com.healthtrack.app.data.local.GlucoseEntity
import com.healthtrack.app.data.local.Hba1cEntity
import com.healthtrack.app.data.repository.HealthRepository
import com.healthtrack.app.data.session.GUEST_USER_ID
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.data.session.user
import com.healthtrack.app.domain.ActivityType
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.Level
import com.healthtrack.app.domain.Targets
import com.healthtrack.app.domain.UserProfile
import com.healthtrack.app.sync.SyncScheduler
import com.healthtrack.app.sync.SyncStatus
import com.healthtrack.app.ui.common.Dates
import com.healthtrack.app.ui.history.HistoryItem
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
import kotlin.math.roundToInt

enum class StatusKind { GOOD, WARN, NEUTRAL }

/** The one-line "how am I doing" summary at the top of Today (last 7 days). */
data class WeekStatus(val kind: StatusKind, val title: String, val body: String)

data class HomeState(
    val user: UserProfile? = null,
    val targets: Targets = Targets(),
    val latestGlucose: GlucoseEntity? = null,
    val latestBp: BloodPressureEntity? = null,
    val latestHba1c: Hba1cEntity? = null,
    /** Everything logged today, newest first. */
    val todayItems: List<HistoryItem> = emptyList(),
    val todayActivities: List<ActivityEntity> = emptyList(),
    /** Average of the user's blood sugar readings over the last 90 days (mg/dL), and how many there were. */
    val glucose90Avg: Double? = null,
    val glucose90Count: Int = 0,
    val status: WeekStatus? = null,
    /** What the person tracks (Settings → What I track). */
    val features: Set<Feature> = Feature.ALL,
    val pending: Int = 0,
    val syncStatus: SyncStatus = SyncStatus.IDLE,
) {
    /** Using the app without an account: data is on this phone only. */
    val isGuest get() = user?.id == GUEST_USER_ID
    val todayMinutes get() = todayActivities.sumOf { it.durationMinutes }
    val todayCalories get() = todayActivities.sumOf { it.caloriesBurned }
    val todayDistance get() = todayActivities.sumOf { it.distanceKm ?: 0.0 }
}

private data class Latest(
    val glucose: GlucoseEntity?,
    val bp: BloodPressureEntity?,
    val hba1c: Hba1cEntity?,
    val features: Set<Feature>,
)

private data class Lists(
    val glucose90: List<GlucoseEntity>,
    val bp7: List<BloodPressureEntity>,
    val acts7: List<ActivityEntity>,
    val a1cToday: List<Hba1cEntity>,
)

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
        val dayStart = Dates.startOfDay(today)
        val to = Dates.endOfDay(today)
        val from7 = Dates.startOfDay(today.minusDays(6))
        // HbA1c reflects about 3 months, so compare it with the last 90 days of readings.
        val from90 = Dates.startOfDay(today.minusDays(89))

        val latest = combine(
            repo.latestGlucose(u.id), repo.latestBp(u.id), repo.latestHba1c(u.id), session.observeFeatures(u.id),
        ) { g, b, h, f -> Latest(g, b, h, f) }
        val lists = combine(
            repo.glucoseInRange(u.id, from90, to),
            repo.bpInRange(u.id, from7, to),
            repo.activitiesInRange(u.id, from7, to),
            repo.hba1cInRange(u.id, dayStart, to),
        ) { g, b, a, h -> Lists(g, b, a, h) }
        val meta = combine(session.observeTargets(u.id), repo.pendingCount(u.id), sync.observeStatus()) { t, p, st -> Triple(t, p, st) }

        combine(latest, lists, meta) { l, all, m ->
            val t = m.first
            val f = l.features
            // Leave out anything the person has switched off, so it never shows or counts.
            val d = Lists(
                glucose90 = if (Feature.GLUCOSE in f) all.glucose90 else emptyList(),
                bp7 = if (Feature.BLOOD_PRESSURE in f) all.bp7 else emptyList(),
                acts7 = if (Feature.ACTIVITY in f) all.acts7 else emptyList(),
                a1cToday = if (Feature.HBA1C in f) all.a1cToday else emptyList(),
            )
            val g7 = d.glucose90.filter { it.measuredAt >= from7 }
            val actsToday = d.acts7.filter { it.performedAt >= dayStart }
            HomeState(
                user = u,
                targets = t,
                latestGlucose = l.glucose,
                latestBp = l.bp,
                latestHba1c = l.hba1c,
                todayItems = todayItems(d, dayStart, t),
                todayActivities = actsToday,
                glucose90Avg = d.glucose90.takeIf { it.isNotEmpty() }?.map { it.valueMgdl }?.average(),
                glucose90Count = d.glucose90.size,
                status = weekStatus(g7, d.bp7, d.acts7, t),
                features = f,
                pending = m.second,
                syncStatus = m.third,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun syncNow() = sync.syncNow()
}

private fun todayItems(d: Lists, dayStart: Long, t: Targets): List<HistoryItem> {
    val items = d.glucose90.filter { it.measuredAt >= dayStart }.map {
        HistoryItem.Glucose(it.id, it.measuredAt, it.pendingSync, it.valueMgdl,
            GlucoseContext.from(it.context), it.note, t.glucoseLevel(it.valueMgdl))
    } + d.bp7.filter { it.measuredAt >= dayStart }.map {
        HistoryItem.Bp(it.id, it.measuredAt, it.pendingSync, it.systolic, it.diastolic, it.pulse, it.note,
            t.bpLevel(it.systolic, it.diastolic))
    } + d.acts7.filter { it.performedAt >= dayStart }.map {
        HistoryItem.Activity(it.id, it.performedAt, it.pendingSync, ActivityType.from(it.type),
            it.durationMinutes, it.distanceKm, it.caloriesBurned, it.note)
    } + d.a1cToday.map {
        HistoryItem.Hba1c(it.id, it.measuredAt, it.pendingSync, it.percent, it.note, t.hba1cLevel(it.percent))
    }
    return items.sortedByDescending { it.time }
}

/** A short, plain summary of the last 7 days. */
private fun weekStatus(
    g7: List<GlucoseEntity>, b7: List<BloodPressureEntity>, a7: List<ActivityEntity>, t: Targets,
): WeekStatus {
    if (g7.isEmpty() && b7.isEmpty() && a7.isEmpty()) {
        return WeekStatus(StatusKind.NEUTRAL, "Let's get started",
            "Tap + Add to log a reading. A summary of your week will appear here.")
    }
    val inRange = g7.takeIf { it.isNotEmpty() }
        ?.let { list -> (list.count { it.valueMgdl in t.glucoseLowMgdl..t.glucoseHighMgdl } * 100.0 / list.size).roundToInt() }
    val sys = b7.takeIf { it.isNotEmpty() }?.map { it.systolic }?.average()?.roundToInt()
    val dia = b7.takeIf { it.isNotEmpty() }?.map { it.diastolic }?.average()?.roundToInt()
    val minutes = a7.sumOf { it.durationMinutes }

    val parts = listOfNotNull(
        inRange?.let { "Sugar $it% in range" },
        if (sys != null && dia != null) "BP avg $sys/$dia" else null,
        minutes.takeIf { it > 0 }?.let { "$it active min" },
    )
    val body = parts.joinToString(" · ") + " (last 7 days)"

    return when {
        inRange != null && inRange >= 70 -> WeekStatus(StatusKind.GOOD, "On track this week", body)
        inRange != null && inRange >= 50 -> WeekStatus(StatusKind.WARN, "Mostly on track", body)
        inRange != null -> WeekStatus(StatusKind.WARN, "Sugar often out of range", body)
        sys != null && dia != null && t.bpLevel(sys, dia) == Level.NORMAL ->
            WeekStatus(StatusKind.GOOD, "Blood pressure on track", body)
        sys != null && dia != null -> WeekStatus(StatusKind.WARN, "Blood pressure out of range", body)
        else -> WeekStatus(StatusKind.NEUTRAL, "Keep it up", body)
    }
}
