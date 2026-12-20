package com.healthtrack.app.ui.entry

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.data.repository.HealthRepository
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.ActivityType
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.util.Locale
import javax.inject.Inject

private const val FUTURE_TOLERANCE_MS = 5 * 60 * 1000L

private fun Double.clean(): String =
    if (this % 1.0 == 0.0) toLong().toString() else String.format(Locale.US, "%.1f", this)

// ======================= Blood sugar =======================

data class GlucoseForm(
    val isEdit: Boolean = false,
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val value: String = "",
    val context: GlucoseContext = GlucoseContext.FASTING,
    val time: Long = System.currentTimeMillis(),
    val note: String = "",
    val valueError: String? = null,
    val error: String? = null,
    val done: Boolean = false,
)

@HiltViewModel
class GlucoseEntryViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: HealthRepository,
    private val session: SessionManager,
) : ViewModel() {
    private val id: String? = savedState["id"]
    private val _state = MutableStateFlow(GlucoseForm(isEdit = id != null))
    val state: StateFlow<GlucoseForm> = _state

    init {
        viewModelScope.launch {
            val unit = session.currentUser()?.glucoseUnit ?: GlucoseUnit.MG_DL
            _state.update { it.copy(unit = unit) }
            // New reading: guess the tag from the time of day (the user can change it).
            if (id == null) _state.update { it.copy(context = contextFor(LocalTime.now())) }
            id?.let { repo.getGlucose(it) }?.let { e ->
                _state.update {
                    it.copy(
                        value = HealthMath.toDisplay(e.valueMgdl, unit).clean(),
                        context = GlucoseContext.from(e.context),
                        time = e.measuredAt,
                        note = e.note.orEmpty(),
                    )
                }
            }
        }
    }

    fun onValue(v: String) = _state.update { it.copy(value = v, valueError = null) }
    fun onContext(v: GlucoseContext) = _state.update { it.copy(context = v) }
    fun onTime(v: Long) = _state.update { it.copy(time = v, error = null) }
    fun onNote(v: String) = _state.update { it.copy(note = v.take(500)) }

    fun save() {
        val s = _state.value
        val entered = s.value.toDoubleOrNull()
        val mgdl = entered?.let { HealthMath.fromDisplay(it, s.unit) }
        if (mgdl == null || mgdl !in 20.0..600.0) {
            val range = if (s.unit == GlucoseUnit.MMOL_L) "1.1 – 33.3" else "20 – 600"
            _state.update { it.copy(valueError = "Enter a value between $range ${s.unit.label}") }
            return
        }
        if (s.time > System.currentTimeMillis() + FUTURE_TOLERANCE_MS) {
            _state.update { it.copy(error = "The time can't be in the future") }
            return
        }
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            repo.saveGlucose(uid, id, s.time, mgdl, s.context.name, s.note)
            _state.update { it.copy(done = true) }
        }
    }

    fun delete() {
        val target = id ?: return
        viewModelScope.launch {
            repo.deleteGlucose(target)
            _state.update { it.copy(done = true) }
        }
    }
}

/** Early morning is usually fasting, late evening is bedtime; otherwise "Random". */
private fun contextFor(time: LocalTime): GlucoseContext = when (time.hour) {
    in 4..9 -> GlucoseContext.FASTING
    in 21..23, in 0..3 -> GlucoseContext.BEDTIME
    else -> GlucoseContext.RANDOM
}

// ======================= Blood pressure =======================

data class BpForm(
    val isEdit: Boolean = false,
    val systolic: String = "",
    val diastolic: String = "",
    val pulse: String = "",
    val time: Long = System.currentTimeMillis(),
    val note: String = "",
    val errors: Map<String, String> = emptyMap(),
    val error: String? = null,
    val done: Boolean = false,
)

@HiltViewModel
class BloodPressureEntryViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: HealthRepository,
    private val session: SessionManager,
) : ViewModel() {
    private val id: String? = savedState["id"]
    private val _state = MutableStateFlow(BpForm(isEdit = id != null))
    val state: StateFlow<BpForm> = _state

    init {
        id?.let { target ->
            viewModelScope.launch {
                repo.getBp(target)?.let { e ->
                    _state.update {
                        it.copy(
                            systolic = e.systolic.toString(),
                            diastolic = e.diastolic.toString(),
                            pulse = e.pulse?.toString().orEmpty(),
                            time = e.measuredAt,
                            note = e.note.orEmpty(),
                        )
                    }
                }
            }
        }
    }

    fun onSystolic(v: String) = _state.update { it.copy(systolic = v, errors = it.errors - "sys" - "pair") }
    fun onDiastolic(v: String) = _state.update { it.copy(diastolic = v, errors = it.errors - "dia" - "pair") }
    fun onPulse(v: String) = _state.update { it.copy(pulse = v, errors = it.errors - "pulse") }
    fun onTime(v: Long) = _state.update { it.copy(time = v, error = null) }
    fun onNote(v: String) = _state.update { it.copy(note = v.take(500)) }

    fun save() {
        val s = _state.value
        val sys = s.systolic.toIntOrNull()
        val dia = s.diastolic.toIntOrNull()
        val pulse = s.pulse.takeIf { it.isNotBlank() }?.toIntOrNull()
        val errors = buildMap {
            if (sys == null || sys !in 60..260) put("sys", "60 – 260")
            if (dia == null || dia !in 30..160) put("dia", "30 – 160")
            if (sys != null && dia != null && sys <= dia) put("pair", "Systolic (top) must be higher than diastolic (bottom)")
            if (s.pulse.isNotBlank() && (pulse == null || pulse !in 30..220)) put("pulse", "30 – 220")
        }
        if (errors.isNotEmpty()) { _state.update { it.copy(errors = errors) }; return }
        if (s.time > System.currentTimeMillis() + FUTURE_TOLERANCE_MS) {
            _state.update { it.copy(error = "The time can't be in the future") }
            return
        }
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            repo.saveBp(uid, id, s.time, sys!!, dia!!, pulse, s.note)
            _state.update { it.copy(done = true) }
        }
    }

    fun delete() {
        val target = id ?: return
        viewModelScope.launch {
            repo.deleteBp(target)
            _state.update { it.copy(done = true) }
        }
    }
}

// ======================= Activity =======================

data class ActivityForm(
    val isEdit: Boolean = false,
    val type: ActivityType = ActivityType.WALK,
    val duration: String = "",
    val distance: String = "",
    val calories: String = "",
    /** While true, calories are recalculated automatically from type + duration + weight. */
    val autoCalories: Boolean = true,
    val weightKg: Double = DEFAULT_WEIGHT,
    val weightKnown: Boolean = false,
    val time: Long = System.currentTimeMillis(),
    val note: String = "",
    val errors: Map<String, String> = emptyMap(),
    val error: String? = null,
    val done: Boolean = false,
) {
    companion object { const val DEFAULT_WEIGHT = 70.0 }
}

@HiltViewModel
class ActivityEntryViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: HealthRepository,
    private val session: SessionManager,
) : ViewModel() {
    private val id: String? = savedState["id"]
    private val _state = MutableStateFlow(ActivityForm(isEdit = id != null))
    val state: StateFlow<ActivityForm> = _state

    init {
        viewModelScope.launch {
            val w = session.currentUser()?.weightKg
            _state.update { it.copy(weightKg = w ?: ActivityForm.DEFAULT_WEIGHT, weightKnown = w != null) }
            id?.let { repo.getActivity(it) }?.let { e ->
                _state.update {
                    it.copy(
                        type = ActivityType.from(e.type),
                        duration = e.durationMinutes.toString(),
                        distance = e.distanceKm?.clean().orEmpty(),
                        calories = e.caloriesBurned.toString(),
                        autoCalories = false, // keep what was saved
                        time = e.performedAt,
                        note = e.note.orEmpty(),
                    )
                }
            }
        }
    }

    private fun recalc(s: ActivityForm): ActivityForm {
        if (!s.autoCalories) return s
        val minutes = s.duration.toIntOrNull() ?: return s.copy(calories = "")
        return s.copy(calories = HealthMath.estimateCalories(s.type, s.weightKg, minutes).toString())
    }

    fun onType(v: ActivityType) = _state.update {
        recalc(it.copy(type = v, distance = if (v.hasDistance) it.distance else ""))
    }
    fun onDuration(v: String) = _state.update { recalc(it.copy(duration = v, errors = it.errors - "duration")) }
    fun onDistance(v: String) = _state.update { it.copy(distance = v, errors = it.errors - "distance") }
    fun onCalories(v: String) = _state.update { it.copy(calories = v, autoCalories = false, errors = it.errors - "calories") }
    fun useEstimate() = _state.update { recalc(it.copy(autoCalories = true)) }
    fun onTime(v: Long) = _state.update { it.copy(time = v, error = null) }
    fun onNote(v: String) = _state.update { it.copy(note = v.take(500)) }

    fun save() {
        val s = _state.value
        val minutes = s.duration.toIntOrNull()
        val distance = s.distance.takeIf { it.isNotBlank() }?.toDoubleOrNull()
        val calories = s.calories.toIntOrNull()
        val errors = buildMap {
            if (minutes == null || minutes !in 1..1440) put("duration", "Enter 1 – 1440 minutes")
            if (s.distance.isNotBlank() && (distance == null || distance <= 0.0 || distance > 300.0)) put("distance", "Enter 0.1 – 300 km")
            if (calories == null || calories !in 0..10000) put("calories", "Enter 0 – 10000 kcal")
        }
        if (errors.isNotEmpty()) { _state.update { it.copy(errors = errors) }; return }
        if (s.time > System.currentTimeMillis() + FUTURE_TOLERANCE_MS) {
            _state.update { it.copy(error = "The time can't be in the future") }
            return
        }
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            repo.saveActivity(uid, id, s.time, s.type.name, minutes!!, distance, calories!!, s.note)
            _state.update { it.copy(done = true) }
        }
    }

    fun delete() {
        val target = id ?: return
        viewModelScope.launch {
            repo.deleteActivity(target)
            _state.update { it.copy(done = true) }
        }
    }
}

// ======================= HbA1c =======================

/** The unit printed on the lab report. Values are always saved as a percentage. */
enum class A1cInputUnit(val label: String, val suffix: String) {
    PERCENT("%", "%"),
    MMOL_MOL("mmol/mol", "mmol/mol"),
}

data class Hba1cForm(
    val isEdit: Boolean = false,
    val inputUnit: A1cInputUnit = A1cInputUnit.PERCENT,
    val value: String = "",
    val glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    val time: Long = System.currentTimeMillis(),
    val note: String = "",
    val valueError: String? = null,
    val error: String? = null,
    val done: Boolean = false,
) {
    /** The entered value as a percentage, or null if it isn't a number yet. */
    val percent: Double? get() = value.toDoubleOrNull()?.let {
        if (inputUnit == A1cInputUnit.MMOL_MOL) A1cMath.mmolMolToPercent(it) else it
    }
}

@HiltViewModel
class Hba1cEntryViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: HealthRepository,
    private val session: SessionManager,
) : ViewModel() {
    private val id: String? = savedState["id"]
    private val _state = MutableStateFlow(Hba1cForm(isEdit = id != null))
    val state: StateFlow<Hba1cForm> = _state

    init {
        viewModelScope.launch {
            val unit = session.currentUser()?.glucoseUnit ?: GlucoseUnit.MG_DL
            _state.update { it.copy(glucoseUnit = unit) }
            id?.let { repo.getHba1c(it) }?.let { e ->
                _state.update {
                    it.copy(value = A1cMath.format(e.percent), time = e.measuredAt, note = e.note.orEmpty())
                }
            }
        }
    }

    fun onValue(v: String) = _state.update { it.copy(value = v, valueError = null) }

    /** Switching units converts what was typed, so the meaning stays the same. */
    fun onInputUnit(u: A1cInputUnit) = _state.update { s ->
        if (s.inputUnit == u) return@update s
        val p = s.percent
        val converted = when {
            p == null -> s.value
            u == A1cInputUnit.MMOL_MOL -> Math.round(A1cMath.percentToMmolMol(p)).toString()
            else -> A1cMath.format(p)
        }
        s.copy(inputUnit = u, value = converted, valueError = null)
    }

    fun onTime(v: Long) = _state.update { it.copy(time = v, error = null) }
    fun onNote(v: String) = _state.update { it.copy(note = v.take(500)) }

    fun save() {
        val s = _state.value
        val p = s.percent
        if (p == null || p !in 3.0..20.0) {
            val range = if (s.inputUnit == A1cInputUnit.MMOL_MOL) "9 – 195 mmol/mol" else "3 – 20%"
            _state.update { it.copy(valueError = "Enter a value between $range") }
            return
        }
        if (s.time > System.currentTimeMillis() + FUTURE_TOLERANCE_MS) {
            _state.update { it.copy(error = "The date can't be in the future") }
            return
        }
        // Store with one decimal, as lab reports do.
        val rounded = Math.round(p * 10) / 10.0
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            repo.saveHba1c(uid, id, s.time, rounded, s.note)
            _state.update { it.copy(done = true) }
        }
    }

    fun delete() {
        val target = id ?: return
        viewModelScope.launch {
            repo.deleteHba1c(target)
            _state.update { it.copy(done = true) }
        }
    }
}
