package com.healthtrack.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthtrack.app.data.local.RecordRow
import com.healthtrack.app.data.repository.RecordKey
import com.healthtrack.app.data.repository.RecordKind
import com.healthtrack.app.data.repository.RecordQuery
import com.healthtrack.app.data.repository.RecordsRepository
import com.healthtrack.app.data.session.GUEST_USER_ID
import com.healthtrack.app.data.session.SessionManager
import com.healthtrack.app.data.session.user
import com.healthtrack.app.domain.ActivityType
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.Targets
import com.healthtrack.app.ui.common.Dates
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

enum class RecordsMode { LIST, DAY }

/** The record type that belongs to each feature. */
fun Feature.recordKind(): RecordKind = when (this) {
    Feature.GLUCOSE -> RecordKind.GLUCOSE
    Feature.HBA1C -> RecordKind.HBA1C
    Feature.BLOOD_PRESSURE -> RecordKind.BLOOD_PRESSURE
    Feature.ACTIVITY -> RecordKind.ACTIVITY
}

enum class TypeFilter(val label: String, val kinds: Set<RecordKind>) {
    ALL("All", RecordKind.entries.toSet()),
    GLUCOSE("Blood sugar", setOf(RecordKind.GLUCOSE)),
    HBA1C("HbA1c", setOf(RecordKind.HBA1C)),
    BLOOD_PRESSURE("Blood pressure", setOf(RecordKind.BLOOD_PRESSURE)),
    ACTIVITY("Activity", setOf(RecordKind.ACTIVITY)),
}

enum class RangeFilter(val label: String, val days: Long?) {
    WEEK("7 days", 7), MONTH("30 days", 30), QUARTER("90 days", 90), ALL("All time", null), CUSTOM("Custom…", null)
}

sealed interface RecordListItem {
    data class Header(val date: LocalDate) : RecordListItem
    data class Entry(val item: HistoryItem) : RecordListItem
}

data class RecordsState(
    val mode: RecordsMode = RecordsMode.LIST,
    val type: TypeFilter = TypeFilter.ALL,
    val range: RangeFilter = RangeFilter.MONTH,
    val customFrom: LocalDate? = null,
    val customTo: LocalDate? = null,
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val isGuest: Boolean = false,
    val items: List<RecordListItem> = emptyList(),
    val hasMore: Boolean = false,
    val counts: Map<RecordKind, Int> = emptyMap(),
    val selected: Set<RecordKey> = emptySet(),
    val loaded: Boolean = false,
    /** Type chips to show: "All" plus each tracked feature. */
    val availableTypes: List<TypeFilter> = TypeFilter.entries,
) {
    val total: Int get() = counts.values.sum()
    val selecting: Boolean get() = selected.isNotEmpty()
}

sealed interface RecordsEvent {
    /** Ask the user to confirm before deleting these records. */
    data class ConfirmDelete(val keys: List<RecordKey>) : RecordsEvent
    /** Records were deleted; offer Undo. */
    data class Deleted(val keys: List<RecordKey>) : RecordsEvent
}

/** Which record a history row is. */
val HistoryItem.key: RecordKey
    get() = RecordKey(
        when (this) {
            is HistoryItem.Glucose -> RecordKind.GLUCOSE
            is HistoryItem.Bp -> RecordKind.BLOOD_PRESSURE
            is HistoryItem.Hba1c -> RecordKind.HBA1C
            is HistoryItem.Activity -> RecordKind.ACTIVITY
        },
        id,
    )

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RecordsViewModel @Inject constructor(
    private val session: SessionManager,
    private val repo: RecordsRepository,
) : ViewModel() {

    private data class Filter(
        val type: TypeFilter = TypeFilter.ALL,
        val range: RangeFilter = RangeFilter.MONTH,
        val customFrom: LocalDate? = null,
        val customTo: LocalDate? = null,
    ) {
        /** The type filter in effect: falls back to All if the chosen type has been switched off. */
        fun effectiveType(enabled: Set<RecordKind>): TypeFilter =
            if (type != TypeFilter.ALL && type.kinds.none { it in enabled }) TypeFilter.ALL else type

        fun toQuery(features: Set<Feature>): RecordQuery {
            val enabled = features.map { it.recordKind() }.toSet()
            val today = LocalDate.now(Dates.zone)
            val from = when {
                range == RangeFilter.CUSTOM && customFrom != null -> Dates.startOfDay(customFrom)
                range.days != null -> Dates.startOfDay(today.minusDays(range.days - 1))
                else -> 0L
            }
            val to = if (range == RangeFilter.CUSTOM && customTo != null) Dates.endOfDay(customTo) else Dates.endOfDay(today)
            // Never include record types switched off in Settings → What I track.
            return RecordQuery(effectiveType(enabled).kinds intersect enabled, from, to)
        }
    }

    private data class Loaded(
        val rows: List<RecordRow>,
        val counts: Map<RecordKind, Int>,
        val targets: Targets,
        val unit: GlucoseUnit,
        val isGuest: Boolean,
        val limit: Int,
    )

    private val filter = MutableStateFlow(Filter())
    private val limit = MutableStateFlow(PAGE)
    private val selected = MutableStateFlow<Set<RecordKey>>(emptySet())
    private val mode = MutableStateFlow(RecordsMode.LIST)
    private val features = session.observeCurrentFeatures()
        .stateIn(viewModelScope, SharingStarted.Eagerly, Feature.ALL)

    private val _events = Channel<RecordsEvent>(Channel.BUFFERED)
    val events: Flow<RecordsEvent> = _events.receiveAsFlow()

    private val user = session.state.map { it.user }.filterNotNull().distinctUntilChanged()

    private data class Inputs(val user: com.healthtrack.app.domain.UserProfile, val filter: Filter, val limit: Int, val features: Set<Feature>)

    private val loaded: Flow<Loaded> = combine(user, filter, limit, features) { u, f, l, fe -> Inputs(u, f, l, fe) }
        .flatMapLatest { (u, f, l, fe) ->
            val q = f.toQuery(fe)
            combine(repo.observe(u.id, q, l), repo.observeCounts(u.id, q), session.observeTargets(u.id)) { rows, counts, t ->
                Loaded(rows, counts, t, u.glucoseUnit, u.id == GUEST_USER_ID, l)
            }
        }

    val state: StateFlow<RecordsState> = combine(loaded, filter, selected, mode, features) { d, f, sel, m, fe ->
        val enabled = fe.map { it.recordKind() }.toSet()
        RecordsState(
            mode = m,
            type = f.effectiveType(enabled),
            availableTypes = TypeFilter.entries.filter { it == TypeFilter.ALL || it.kinds.any { k -> k in enabled } },
            range = f.range,
            customFrom = f.customFrom,
            customTo = f.customTo,
            unit = d.unit,
            isGuest = d.isGuest,
            items = withDateHeaders(d.rows.mapNotNull { it.toItem(d.targets) }),
            hasMore = d.rows.size >= d.limit,
            counts = d.counts,
            selected = sel,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecordsState())

    // ---------------- Mode & filters ----------------

    /** The range in use right now (updated immediately, unlike [state]). */
    val currentRange: RangeFilter get() = filter.value.range

    fun setMode(m: RecordsMode) {
        if (mode.value == m) return
        mode.value = m
        selected.value = emptySet()
    }

    fun setType(t: TypeFilter) = changeFilter { it.copy(type = t) }

    /** CUSTOM is set through [setCustomRange], once the user has picked the dates. */
    fun setRange(r: RangeFilter) {
        if (r != RangeFilter.CUSTOM) changeFilter { it.copy(range = r) }
    }

    fun setCustomRange(from: LocalDate, to: LocalDate) =
        changeFilter { it.copy(range = RangeFilter.CUSTOM, customFrom = minOf(from, to), customTo = maxOf(from, to)) }

    private fun changeFilter(f: (Filter) -> Filter) {
        val next = f(filter.value)
        if (next == filter.value) return
        filter.value = next
        limit.value = PAGE
        selected.value = emptySet()
    }

    /** Called when the list is scrolled near the bottom. */
    fun loadMore() {
        if (state.value.hasMore) limit.update { it + PAGE }
    }

    // ---------------- Selection ----------------

    fun toggle(key: RecordKey) = selected.update { if (key in it) it - key else it + key }

    fun clearSelection() { selected.value = emptySet() }

    /** Selects every record the current filters match, including ones not loaded yet. */
    fun selectAll() {
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            selected.value = repo.keys(uid, filter.value.toQuery(features.value)).toSet()
        }
    }

    // ---------------- Delete & undo ----------------

    fun requestDeleteSelected() {
        val keys = selected.value.toList()
        if (keys.isNotEmpty()) _events.trySend(RecordsEvent.ConfirmDelete(keys))
    }

    /** "Delete all shown": every record matching the current filters. */
    fun requestDeleteAll() {
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            val keys = repo.keys(uid, filter.value.toQuery(features.value))
            if (keys.isNotEmpty()) _events.send(RecordsEvent.ConfirmDelete(keys))
        }
    }

    fun delete(keys: List<RecordKey>) {
        if (keys.isEmpty()) return
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            repo.delete(uid, keys)
            selected.update { it - keys.toSet() }
            _events.send(RecordsEvent.Deleted(keys))
        }
    }

    fun undo(keys: List<RecordKey>) {
        viewModelScope.launch {
            val uid = session.currentUser()?.id ?: return@launch
            repo.restore(uid, keys)
        }
    }

    private companion object {
        const val PAGE = 100
    }
}

private fun withDateHeaders(items: List<HistoryItem>): List<RecordListItem> {
    val out = ArrayList<RecordListItem>(items.size + 16)
    var last: LocalDate? = null
    for (item in items) {
        val d = Dates.toLocalDate(item.time)
        if (d != last) {
            out += RecordListItem.Header(d)
            last = d
        }
        out += RecordListItem.Entry(item)
    }
    return out
}

private fun RecordRow.toItem(t: Targets): HistoryItem? = when (kind) {
    "G" -> {
        val mgdl = num1 ?: 0.0
        HistoryItem.Glucose(id, time, pendingSync, mgdl, GlucoseContext.from(tag.orEmpty()), note, t.glucoseLevel(mgdl))
    }
    "B" -> {
        val sys = num1?.toInt() ?: 0
        val dia = num2?.toInt() ?: 0
        HistoryItem.Bp(id, time, pendingSync, sys, dia, num3?.toInt(), note, t.bpLevel(sys, dia))
    }
    "H" -> {
        val p = num1 ?: 0.0
        HistoryItem.Hba1c(id, time, pendingSync, p, note, t.hba1cLevel(p))
    }
    "A" -> HistoryItem.Activity(
        id, time, pendingSync, ActivityType.from(tag.orEmpty()),
        num1?.toInt() ?: 0, num2, num3?.toInt() ?: 0, note,
    )
    else -> null
}
