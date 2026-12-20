package com.healthtrack.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.data.local.ActivityEntity
import com.healthtrack.app.data.local.BloodPressureEntity
import com.healthtrack.app.data.local.GlucoseEntity
import com.healthtrack.app.data.local.Hba1cEntity
import com.healthtrack.app.data.repository.HealthRepository
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.data.session.user
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.Change
import com.healthtrack.app.domain.Direction
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.domain.StatsMath
import com.healthtrack.app.domain.Targets
import com.healthtrack.app.domain.Verdict
import com.healthtrack.app.ui.common.Dates
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt

enum class DashRange(val days: Long, val label: String) {
    WEEK(7, "7 days"), MONTH(30, "30 days"), QUARTER(90, "90 days")
}

/** One dashboard card. */
data class Metric(
    /** The main number, or "–" when there is no data this period. */
    val value: String,
    val unit: String,
    /** e.g. "↓ 12 mg/dL (8%)" — the change from the previous period. */
    val trend: String,
    val verdict: Verdict,
    val detail: String,
)

data class DashboardState(
    val range: DashRange = DashRange.MONTH,
    val periodText: String = "",
    val glucose: Metric? = null,
    val fasting: Metric? = null,
    val inRange: Metric? = null,
    val hba1c: Metric? = null,
    val bp: Metric? = null,
    val pulse: Metric? = null,
    val minutes: Metric? = null,
    val calories: Metric? = null,
    /** What the person tracks (Settings → What I track). */
    val features: Set<Feature> = Feature.ALL,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    session: SessionManager,
    repo: HealthRepository,
) : ViewModel() {

    private val range = MutableStateFlow(DashRange.MONTH)
    private val user = session.state.map { it.user }.filterNotNull().distinctUntilChanged()

    val state: StateFlow<DashboardState> = combine(user, range) { u, r -> u to r }
        .flatMapLatest { (u, r) ->
            val today = LocalDate.now(Dates.zone)
            val p = Periods(today, r.days)
            val from = Dates.startOfDay(p.prevStart)
            val to = Dates.endOfDay(today)
            combine(
                repo.glucoseInRange(u.id, from, to),
                repo.bpInRange(u.id, from, to),
                repo.activitiesInRange(u.id, from, to),
                repo.hba1cInRange(u.id, 0L, to), // lab results are months apart, so use them all
                combine(session.observeTargets(u.id), session.observeFeatures(u.id)) { t, f -> t to f },
            ) { g, b, a, h, tf -> build(r, p, u.glucoseUnit, tf.first, tf.second, g, b, a, h) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    fun setRange(r: DashRange) { range.value = r }
}

/** This period = the last N days including today; the previous period = the N days before that. */
private class Periods(today: LocalDate, days: Long) {
    val curStart: LocalDate = today.minusDays(days - 1)
    val prevStart: LocalDate = curStart.minusDays(days)
    val prevEnd: LocalDate = curStart.minusDays(1)
    val today: LocalDate = today
    private val split = Dates.startOfDay(curStart)
    fun isCurrent(time: Long) = time >= split
}

// ======================= Building the cards =======================

private const val NO_DATA = "–"

private fun build(
    r: DashRange, p: Periods, unit: GlucoseUnit, t: Targets, features: Set<Feature>,
    allGlucose: List<GlucoseEntity>, allBp: List<BloodPressureEntity>,
    allActs: List<ActivityEntity>, allA1c: List<Hba1cEntity>,
): DashboardState {
    // Leave out anything switched off in Settings → What I track.
    val glucose = if (Feature.GLUCOSE in features) allGlucose else emptyList()
    val bp = if (Feature.BLOOD_PRESSURE in features) allBp else emptyList()
    val acts = if (Feature.ACTIVITY in features) allActs else emptyList()
    val a1c = if (Feature.HBA1C in features) allA1c else emptyList()
    val (gNow, gPrev) = glucose.partition { p.isCurrent(it.measuredAt) }
    val (bNow, bPrev) = bp.partition { p.isCurrent(it.measuredAt) }
    val (aNow, aPrev) = acts.partition { p.isCurrent(it.performedAt) }
    val before = "the ${r.days} days before"

    return DashboardState(
        range = r,
        periodText = "${Dates.day(p.curStart)} – ${Dates.day(p.today)}, compared with " +
            "${Dates.day(p.prevStart)} – ${Dates.day(p.prevEnd)}",
        glucose = glucoseCard(gNow, gPrev, unit, t, before),
        fasting = fastingCard(gNow, gPrev, unit, t, before),
        inRange = inRangeCard(gNow, gPrev, t, before),
        hba1c = hba1cCard(a1c, gNow, unit, t),
        bp = bpCard(bNow, bPrev, t, before),
        pulse = pulseCard(bNow, bPrev, before),
        minutes = minutesCard(aNow, aPrev, r.days, before),
        calories = caloriesCard(aNow, aPrev, before),
        features = features,
    )
}

private fun List<Double>.avgOrNull(): Double? = if (isEmpty()) null else average()

private fun arrow(d: Direction) = when (d) { Direction.UP -> "↑"; Direction.DOWN -> "↓"; Direction.FLAT -> "→" }

/** "↑ 12 mg/dL (8%)", or "→ About the same". */
private fun trendText(c: Change, amount: String, showPercent: Boolean = true): String {
    if (c.direction == Direction.FLAT) return "→ About the same"
    val pct = c.percent?.takeIf { showPercent }?.let { " (${abs(it).roundToInt()}%)" }.orEmpty()
    return "${arrow(c.direction)} $amount$pct"
}

private fun noEarlier(before: String) = "No data for $before"

private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

private fun glucoseCard(
    now: List<GlucoseEntity>, prev: List<GlucoseEntity>, unit: GlucoseUnit, t: Targets, before: String,
    noun: String = "reading",
): Metric {
    val cur = now.map { it.valueMgdl }.avgOrNull()
    val old = prev.map { it.valueMgdl }.avgOrNull()
    val latest = now.maxByOrNull { it.measuredAt }
    val detail = if (latest == null) "No ${noun}s this period"
    else "Latest ${HealthMath.format(latest.valueMgdl, unit)} · ${plural(now.size, noun)}"
    if (cur == null) return Metric(NO_DATA, unit.label, "", Verdict.NEUTRAL, detail)
    if (old == null) return Metric(HealthMath.format(cur, unit), unit.label, noEarlier(before), Verdict.NEUTRAL, detail)
    val c = Change(cur, old, flatBelow = 2.0)
    return Metric(
        HealthMath.format(cur, unit), unit.label,
        trendText(c, "${HealthMath.format(abs(c.delta), unit)} ${unit.label}"),
        StatsMath.towardRange(c, t.glucoseLowMgdl, t.glucoseHighMgdl), detail,
    )
}

private fun fastingCard(now: List<GlucoseEntity>, prev: List<GlucoseEntity>, unit: GlucoseUnit, t: Targets, before: String): Metric {
    fun List<GlucoseEntity>.fasting() = filter { GlucoseContext.from(it.context) == GlucoseContext.FASTING }
    return glucoseCard(now.fasting(), prev.fasting(), unit, t, before, noun = "fasting reading")
}

private fun inRangeCard(now: List<GlucoseEntity>, prev: List<GlucoseEntity>, t: Targets, before: String): Metric {
    fun List<GlucoseEntity>.pct(): Double? =
        if (isEmpty()) null else count { it.valueMgdl in t.glucoseLowMgdl..t.glucoseHighMgdl } * 100.0 / size
    val cur = now.pct()
    val old = prev.pct()
    val high = now.count { it.valueMgdl > t.glucoseHighMgdl }
    val low = now.count { it.valueMgdl < t.glucoseLowMgdl }
    val detail = if (now.isEmpty()) "No readings this period" else "$high high · $low low"
    if (cur == null) return Metric(NO_DATA, "%", "", Verdict.NEUTRAL, detail)
    val value = cur.roundToInt().toString()
    if (old == null) return Metric(value, "%", noEarlier(before), Verdict.NEUTRAL, detail)
    val c = Change(cur, old, flatBelow = 2.0)
    // Percentage points, not percent of a percent.
    return Metric(value, "%", trendText(c, "${abs(c.delta).roundToInt()} points", showPercent = false),
        StatsMath.higherIsBetter(c), detail)
}

private fun hba1cCard(labs: List<Hba1cEntity>, glucoseNow: List<GlucoseEntity>, unit: GlucoseUnit, t: Targets): Metric {
    val sorted = labs.sortedByDescending { it.measuredAt }
    val latest = sorted.getOrNull(0)
    val previous = sorted.getOrNull(1)
    val avg = glucoseNow.map { it.valueMgdl }.avgOrNull()
    val estimate = if (avg != null && glucoseNow.size >= A1cMath.MIN_READINGS_FOR_ESTIMATE)
        "Estimate from this period: ${A1cMath.format(A1cMath.a1cFromAverage(avg))}%" else null

    if (latest == null) {
        return Metric(NO_DATA, "%", "No lab result yet", Verdict.NEUTRAL, estimate ?: "Add a result from the Today screen")
    }
    val detail = listOfNotNull(
        "Lab, ${Dates.day(Dates.toLocalDate(latest.measuredAt))} · ≈ ${HealthMath.format(A1cMath.eagMgdl(latest.percent), unit)} ${unit.label}",
        estimate,
    ).joinToString("\n")
    if (previous == null) return Metric(A1cMath.format(latest.percent), "%", "First lab result", Verdict.NEUTRAL, detail)
    val c = Change(latest.percent, previous.percent, flatBelow = 0.05)
    val trend = if (c.direction == Direction.FLAT) "→ Same as last test"
    else "${arrow(c.direction)} ${A1cMath.format(abs(c.delta))}% since last test"
    return Metric(A1cMath.format(latest.percent), "%", trend, StatsMath.towardRange(c, 0.0, t.hba1cHigh), detail)
}

private fun bpCard(now: List<BloodPressureEntity>, prev: List<BloodPressureEntity>, t: Targets, before: String): Metric {
    val sys = now.map { it.systolic.toDouble() }.avgOrNull()
    val dia = now.map { it.diastolic.toDouble() }.avgOrNull()
    val latest = now.maxByOrNull { it.measuredAt }
    val detail = if (latest == null) "No readings this period"
    else "Latest ${latest.systolic}/${latest.diastolic} · ${plural(now.size, "reading")}"
    if (sys == null || dia == null) return Metric(NO_DATA, "mmHg", "", Verdict.NEUTRAL, detail)
    val value = "${sys.roundToInt()}/${dia.roundToInt()}"
    val oldSys = prev.map { it.systolic.toDouble() }.avgOrNull()
    val oldDia = prev.map { it.diastolic.toDouble() }.avgOrNull()
    if (oldSys == null || oldDia == null) return Metric(value, "mmHg", noEarlier(before), Verdict.NEUTRAL, detail)

    val cs = Change(sys, oldSys, flatBelow = 2.0)
    val cd = Change(dia, oldDia, flatBelow = 2.0)
    val trend = if (cs.direction == Direction.FLAT && cd.direction == Direction.FLAT) "→ About the same"
    else "${arrow(cs.direction)} ${abs(cs.delta).roundToInt()} / ${arrow(cd.direction)} ${abs(cd.delta).roundToInt()} mmHg"
    // "High" starts at the target (e.g. 140), so the in-range top is just below it.
    val verdict = StatsMath.combine(
        StatsMath.towardRange(cs, t.systolicLow.toDouble(), t.systolicHigh - 1.0),
        StatsMath.towardRange(cd, t.diastolicLow.toDouble(), t.diastolicHigh - 1.0),
    )
    return Metric(value, "mmHg", trend, verdict, detail)
}

private fun pulseCard(now: List<BloodPressureEntity>, prev: List<BloodPressureEntity>, before: String): Metric {
    val curList = now.mapNotNull { it.pulse?.toDouble() }
    val cur = curList.avgOrNull()
    val old = prev.mapNotNull { it.pulse?.toDouble() }.avgOrNull()
    val detail = if (curList.isEmpty()) "Add pulse with your blood pressure" else plural(curList.size, "reading")
    if (cur == null) return Metric(NO_DATA, "bpm", "", Verdict.NEUTRAL, detail)
    val value = cur.roundToInt().toString()
    if (old == null) return Metric(value, "bpm", noEarlier(before), Verdict.NEUTRAL, detail)
    val c = Change(cur, old, flatBelow = 2.0)
    // A typical resting pulse for adults is 60–100 bpm.
    return Metric(value, "bpm", trendText(c, "${abs(c.delta).roundToInt()} bpm"), StatsMath.towardRange(c, 60.0, 100.0), detail)
}

private fun minutesCard(now: List<ActivityEntity>, prev: List<ActivityEntity>, days: Long, before: String): Metric {
    val cur = now.sumOf { it.durationMinutes }.toDouble()
    val old = prev.sumOf { it.durationMinutes }.toDouble()
    val activeDays = now.map { Dates.toLocalDate(it.performedAt) }.toSet().size
    val perDay = (cur / days).roundToInt()
    val detail = "${plural(activeDays, "active day")} · $perDay min/day"
    val value = cur.roundToInt().toString()
    if (now.isEmpty() && prev.isEmpty()) return Metric("0", "min", "", Verdict.NEUTRAL, "No activities logged yet")
    if (prev.isEmpty()) return Metric(value, "min", noEarlier(before), Verdict.NEUTRAL, detail)
    val c = Change(cur, old, flatBelow = maxOf(1.0, old * 0.02))
    return Metric(value, "min", trendText(c, "${abs(c.delta).roundToInt()} min"), StatsMath.higherIsBetter(c), detail)
}

private fun caloriesCard(now: List<ActivityEntity>, prev: List<ActivityEntity>, before: String): Metric {
    val cur = now.sumOf { it.caloriesBurned }.toDouble()
    val old = prev.sumOf { it.caloriesBurned }.toDouble()
    val km = now.sumOf { it.distanceKm ?: 0.0 }
    val detail = "${String.format(Locale.US, "%.1f", km)} km · ${plural(now.size, "activity", "activities")}"
    val value = cur.roundToInt().toString()
    if (now.isEmpty() && prev.isEmpty()) return Metric("0", "kcal", "", Verdict.NEUTRAL, "No activities logged yet")
    if (prev.isEmpty()) return Metric(value, "kcal", noEarlier(before), Verdict.NEUTRAL, detail)
    val c = Change(cur, old, flatBelow = maxOf(1.0, old * 0.02))
    return Metric(value, "kcal", trendText(c, "${abs(c.delta).roundToInt()} kcal"), StatsMath.higherIsBetter(c), detail)
}
