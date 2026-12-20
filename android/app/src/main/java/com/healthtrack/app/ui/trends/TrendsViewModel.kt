package com.healthtrack.app.ui.trends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.data.local.Hba1cEntity
import com.healthtrack.app.data.repository.HealthRepository
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.data.session.user
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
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

enum class TrendRange(val days: Int, val label: String) {
    WEEK(7, "7 days"), MONTH(30, "30 days"), QUARTER(90, "90 days")
}

data class TrendsState(
    val range: TrendRange = TrendRange.WEEK,
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val targets: Targets = Targets(),
    val labels: List<String> = emptyList(),
    val glucoseAvg: List<Float?> = emptyList(),     // per day, display unit
    val systolicAvg: List<Float?> = emptyList(),
    val diastolicAvg: List<Float?> = emptyList(),
    val minutes: List<Float> = emptyList(),
    val calories: List<Float> = emptyList(),
    // Period summary
    val glucoseOverall: Double? = null,             // mg/dL
    val glucoseInRangePct: Int? = null,
    val glucoseCount: Int = 0,
    val bpOverall: String? = null,
    val bpCount: Int = 0,
    val totalMinutes: Int = 0,
    val totalCalories: Int = 0,
    val activeDays: Int = 0,
    // HbA1c
    val latestHba1c: Hba1cEntity? = null,
    val hba1cInPeriod: List<Hba1cEntity> = emptyList(),
    /** What the person tracks (Settings → What I track). */
    val features: Set<Feature> = Feature.ALL,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TrendsViewModel @Inject constructor(
    session: SessionManager,
    repo: HealthRepository,
) : ViewModel() {
    private val range = MutableStateFlow(TrendRange.WEEK)
    private val user = session.state.map { it.user }.filterNotNull()

    val state: StateFlow<TrendsState> = combine(user, range) { u, r -> u to r }
        .flatMapLatest { (u, r) ->
            val today = LocalDate.now(Dates.zone)
            val days = (r.days - 1 downTo 0).map { today.minusDays(it.toLong()) }
            val from = Dates.startOfDay(days.first())
            val to = Dates.endOfDay(today)
            combine(
                repo.glucoseInRange(u.id, from, to),
                repo.bpInRange(u.id, from, to),
                repo.activitiesInRange(u.id, from, to),
                combine(repo.latestHba1c(u.id), repo.hba1cInRange(u.id, from, to)) { latest, list -> latest to list },
                combine(session.observeTargets(u.id), session.observeFeatures(u.id)) { t, f -> t to f },
            ) { g0, b0, a0, h0, tf ->
                // Leave out anything switched off in Settings → What I track.
                val (t, f) = tf
                val g = if (Feature.GLUCOSE in f) g0 else emptyList()
                val b = if (Feature.BLOOD_PRESSURE in f) b0 else emptyList()
                val a = if (Feature.ACTIVITY in f) a0 else emptyList()
                val h = if (Feature.HBA1C in f) h0 else (null to emptyList<Hba1cEntity>())
                val gByDay = g.groupBy { Dates.toLocalDate(it.measuredAt) }
                val bByDay = b.groupBy { Dates.toLocalDate(it.measuredAt) }
                val aByDay = a.groupBy { Dates.toLocalDate(it.performedAt) }
                TrendsState(
                    range = r,
                    unit = u.glucoseUnit,
                    targets = t,
                    labels = days.map { Dates.shortDay(it) },
                    glucoseAvg = days.map { d ->
                        gByDay[d]?.map { it.valueMgdl }?.average()?.let { HealthMath.toDisplay(it, u.glucoseUnit).toFloat() }
                    },
                    systolicAvg = days.map { d -> bByDay[d]?.map { it.systolic }?.average()?.toFloat() },
                    diastolicAvg = days.map { d -> bByDay[d]?.map { it.diastolic }?.average()?.toFloat() },
                    minutes = days.map { d -> (aByDay[d]?.sumOf { it.durationMinutes } ?: 0).toFloat() },
                    calories = days.map { d -> (aByDay[d]?.sumOf { it.caloriesBurned } ?: 0).toFloat() },
                    glucoseOverall = g.takeIf { it.isNotEmpty() }?.map { it.valueMgdl }?.average(),
                    glucoseInRangePct = g.takeIf { it.isNotEmpty() }?.let { list ->
                        list.count { it.valueMgdl in t.glucoseLowMgdl..t.glucoseHighMgdl } * 100 / list.size
                    },
                    glucoseCount = g.size,
                    bpOverall = b.takeIf { it.isNotEmpty() }?.let {
                        "${it.map { x -> x.systolic }.average().toInt()}/${it.map { x -> x.diastolic }.average().toInt()}"
                    },
                    bpCount = b.size,
                    totalMinutes = a.sumOf { it.durationMinutes },
                    totalCalories = a.sumOf { it.caloriesBurned },
                    activeDays = aByDay.size,
                    latestHba1c = h.first,
                    hba1cInPeriod = h.second,
                    features = f,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrendsState())

    fun setRange(r: TrendRange) { range.value = r }
}
