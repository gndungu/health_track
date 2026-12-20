package com.healthtrack.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.data.repository.HealthRepository
import com.healthtrack.app.data.session.GUEST_USER_ID
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.data.session.user
import com.healthtrack.app.domain.ActivityType
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.domain.Level
import com.healthtrack.app.domain.Targets
import com.healthtrack.app.ui.common.Dates
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

sealed interface HistoryItem {
    val id: String
    val time: Long
    val pending: Boolean

    data class Glucose(override val id: String, override val time: Long, override val pending: Boolean,
                       val mgdl: Double, val context: GlucoseContext, val note: String?, val level: Level) : HistoryItem
    data class Bp(override val id: String, override val time: Long, override val pending: Boolean,
                  val sys: Int, val dia: Int, val pulse: Int?, val note: String?, val level: Level) : HistoryItem
    data class Activity(override val id: String, override val time: Long, override val pending: Boolean,
                        val type: ActivityType, val minutes: Int, val km: Double?, val kcal: Int, val note: String?) : HistoryItem
    data class Hba1c(override val id: String, override val time: Long, override val pending: Boolean,
                     val percent: Double, val note: String?, val level: Level) : HistoryItem
}

data class HistoryState(
    val date: LocalDate = LocalDate.now(Dates.zone),
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val items: List<HistoryItem> = emptyList(),
    val isGuest: Boolean = false,
) {
    private val glucose get() = items.filterIsInstance<HistoryItem.Glucose>()
    private val bp get() = items.filterIsInstance<HistoryItem.Bp>()
    private val acts get() = items.filterIsInstance<HistoryItem.Activity>()
    val avgGlucose: Double? get() = glucose.takeIf { it.isNotEmpty() }?.map { it.mgdl }?.average()
    val avgBp: String? get() = bp.takeIf { it.isNotEmpty() }?.let {
        "${it.map { b -> b.sys }.average().toInt()}/${it.map { b -> b.dia }.average().toInt()}"
    }
    val minutes get() = acts.sumOf { it.minutes }
    val kcal get() = acts.sumOf { it.kcal }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    session: SessionManager,
    repo: HealthRepository,
) : ViewModel() {
    private val date = MutableStateFlow(LocalDate.now(Dates.zone))
    private val user = session.state.map { it.user }.filterNotNull()

    val state: StateFlow<HistoryState> = combine(user, date) { u, d -> u to d }
        .flatMapLatest { (u, d) ->
            val from = Dates.startOfDay(d)
            val to = Dates.endOfDay(d)
            combine(
                repo.glucoseInRange(u.id, from, to),
                repo.bpInRange(u.id, from, to),
                repo.activitiesInRange(u.id, from, to),
                repo.hba1cInRange(u.id, from, to),
                combine(session.observeTargets(u.id), session.observeFeatures(u.id)) { t, f -> t to f },
            ) { g0, b0, a0, h0, tf ->
                // Leave out anything switched off in Settings → What I track.
                val (t, f) = tf
                val g = if (Feature.GLUCOSE in f) g0 else emptyList()
                val b = if (Feature.BLOOD_PRESSURE in f) b0 else emptyList()
                val a = if (Feature.ACTIVITY in f) a0 else emptyList()
                val h = if (Feature.HBA1C in f) h0 else emptyList()
                val items = g.map {
                    HistoryItem.Glucose(it.id, it.measuredAt, it.pendingSync, it.valueMgdl,
                        GlucoseContext.from(it.context), it.note, t.glucoseLevel(it.valueMgdl))
                } + b.map {
                    HistoryItem.Bp(it.id, it.measuredAt, it.pendingSync, it.systolic, it.diastolic,
                        it.pulse, it.note, t.bpLevel(it.systolic, it.diastolic))
                } + a.map {
                    HistoryItem.Activity(it.id, it.performedAt, it.pendingSync, ActivityType.from(it.type),
                        it.durationMinutes, it.distanceKm, it.caloriesBurned, it.note)
                } + h.map {
                    HistoryItem.Hba1c(it.id, it.measuredAt, it.pendingSync, it.percent, it.note, t.hba1cLevel(it.percent))
                }
                HistoryState(d, u.glucoseUnit, items.sortedByDescending { it.time }, isGuest = u.id == GUEST_USER_ID)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())

    fun previousDay() {
        date.value = date.value.minusDays(1)
    }

    fun nextDay() {
        val d = date.value
        if (d < LocalDate.now(Dates.zone)) date.value = d.plusDays(1)
    }
    fun pick(d: LocalDate) { date.value = d }
}
