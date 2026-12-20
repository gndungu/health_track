package com.healthtrack.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.BuildConfig
import com.healthtrack.app.data.repository.AuthRepository
import com.healthtrack.app.data.repository.HealthRepository
import com.healthtrack.app.data.repository.Outcome
import com.healthtrack.app.data.session.GUEST_USER_ID
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.domain.Targets
import com.healthtrack.app.sync.SyncScheduler
import com.healthtrack.app.sync.SyncStatus
import com.healthtrack.app.ui.common.Dates
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt

data class SettingsForm(
    val email: String = "",
    val name: String = "",
    val weight: String = "",
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val gLow: String = "",
    val gHigh: String = "",
    val sysHigh: String = "",
    val diaHigh: String = "",
    val sysLow: String = "",
    val diaLow: String = "",
    val a1cHigh: String = "",
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
    val message: String? = null,
    val deleting: Boolean = false,
    /** No account yet: profile and targets are saved on this phone only. */
    val isGuest: Boolean = false,
)

data class SyncInfo(val status: SyncStatus = SyncStatus.IDLE, val pending: Int = 0, val lastSync: Long = 0)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val session: SessionManager,
    private val auth: AuthRepository,
    private val sync: SyncScheduler,
    health: HealthRepository,
) : ViewModel() {

    private val _form = MutableStateFlow(SettingsForm())
    val form: StateFlow<SettingsForm> = _form

    val syncInfo: StateFlow<SyncInfo> = kotlinx.coroutines.flow.flow { emit(session.currentUser()?.id) }
        .flatMapLatest { uid ->
            if (uid == null) flowOf(SyncInfo())
            else combine(sync.observeStatus(), health.pendingCount(uid), session.observeLastSyncAt(uid)) { st, p, l ->
                SyncInfo(st, p, l)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncInfo())

    /** What this person tracks; switches in "What I track". */
    val features: StateFlow<Set<Feature>> = session.observeCurrentFeatures()
        .stateIn(viewModelScope, SharingStarted.Eagerly, Feature.ALL)

    /**
     * Turns a feature on or off everywhere. Returns false (and changes nothing)
     * when it would turn off the last one, because the app needs something to show.
     */
    fun setFeature(feature: Feature, on: Boolean): Boolean {
        val current = features.value
        val next = if (on) current + feature else current - feature
        if (next == current) return true
        if (next.isEmpty()) return false
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            session.saveFeatures(uid, next)
        }
        return true
    }

    init { load() }

    private fun fmtGlucose(mgdl: Double, unit: GlucoseUnit) =
        if (unit == GlucoseUnit.MMOL_L) String.format(Locale.US, "%.1f", HealthMath.toDisplay(mgdl, unit))
        else mgdl.roundToInt().toString()

    private fun load() = viewModelScope.launch {
        val user = session.currentUser() ?: return@launch
        val t = session.observeTargets(user.id).first()
        _form.value = SettingsForm(
            isGuest = user.id == GUEST_USER_ID,
            email = user.email,
            name = user.name,
            weight = user.weightKg?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty(),
            unit = user.glucoseUnit,
            gLow = fmtGlucose(t.glucoseLowMgdl, user.glucoseUnit),
            gHigh = fmtGlucose(t.glucoseHighMgdl, user.glucoseUnit),
            sysHigh = t.systolicHigh.toString(),
            diaHigh = t.diastolicHigh.toString(),
            sysLow = t.systolicLow.toString(),
            diaLow = t.diastolicLow.toString(),
            a1cHigh = A1cMath.format(t.hba1cHigh),
        )
    }

    fun edit(f: (SettingsForm) -> SettingsForm) = _form.update { f(it).copy(errors = emptyMap(), message = null) }

    /** Switching units converts the target fields so they keep the same meaning. */
    fun onUnit(newUnit: GlucoseUnit) = _form.update { s ->
        if (s.unit == newUnit) return@update s
        fun conv(v: String) = v.toDoubleOrNull()?.let { fmtGlucose(HealthMath.fromDisplay(it, s.unit), newUnit) } ?: v
        s.copy(unit = newUnit, gLow = conv(s.gLow), gHigh = conv(s.gHigh), message = null)
    }

    fun save() {
        val s = _form.value
        val weight = s.weight.takeIf { it.isNotBlank() }?.toDoubleOrNull()
        val gLow = s.gLow.toDoubleOrNull()?.let { HealthMath.fromDisplay(it, s.unit) }
        val gHigh = s.gHigh.toDoubleOrNull()?.let { HealthMath.fromDisplay(it, s.unit) }
        val sysH = s.sysHigh.toIntOrNull(); val diaH = s.diaHigh.toIntOrNull()
        val sysL = s.sysLow.toIntOrNull(); val diaL = s.diaLow.toIntOrNull()
        val a1c = s.a1cHigh.toDoubleOrNull()
        val errors = buildMap {
            if (s.name.isBlank()) put("name", "Enter your name")
            if (s.weight.isNotBlank() && (weight == null || weight !in 20.0..350.0)) put("weight", "20 – 350 kg")
            if (gLow == null || gLow !in 40.0..150.0) put("gLow", "Check value")
            if (gHigh == null || gHigh !in 100.0..400.0) put("gHigh", "Check value")
            if (gLow != null && gHigh != null && gLow >= gHigh) put("gHigh", "Must be above low")
            if (sysH == null || sysH !in 90..220) put("sysHigh", "90 – 220")
            if (diaH == null || diaH !in 50..140) put("diaHigh", "50 – 140")
            if (sysL == null || sysL !in 60..140) put("sysLow", "60 – 140")
            if (diaL == null || diaL !in 30..100) put("diaLow", "30 – 100")
            if (a1c == null || a1c !in 5.0..12.0) put("a1cHigh", "5 – 12%")
        }
        if (errors.isNotEmpty()) { _form.update { it.copy(errors = errors) }; return }

        _form.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            session.saveTargets(uid, Targets(gLow!!, gHigh!!, sysH!!, diaH!!, sysL!!, diaL!!, hba1cHigh = a1c!!))
            val msg = when (val r = auth.updateProfile(s.name, weight, s.unit)) {
                is Outcome.Ok -> if (s.isGuest) "Saved on this phone" else "Saved"
                is Outcome.Err -> "Saved on this phone. Server update failed: ${r.message}"
            }
            _form.update { it.copy(saving = false, message = msg) }
        }
    }

    fun syncNow() = sync.syncNow()

    fun logout(wipeLocal: Boolean) = viewModelScope.launch { auth.logout(wipeLocal) }

    fun deleteAccount() {
        _form.update { it.copy(deleting = true) }
        viewModelScope.launch {
            if (auth.deleteAccount() is Outcome.Err) {
                _form.update { it.copy(deleting = false, message = "Couldn't delete the account. Check your connection and try again.") }
            }
        }
    }
}
