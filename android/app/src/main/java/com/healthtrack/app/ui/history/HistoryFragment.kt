package com.healthtrack.app.ui.history

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.healthtrack.app.R
import com.healthtrack.app.data.repository.RecordKey
import com.healthtrack.app.data.repository.describeKeys
import com.healthtrack.app.databinding.FragmentHistoryBinding
import com.healthtrack.app.databinding.ItemHistoryBinding
import com.healthtrack.app.databinding.ItemRecordHeaderBinding
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.Dates
import com.healthtrack.app.ui.common.bindLevel
import com.healthtrack.app.ui.common.collectWhileStarted
import com.healthtrack.app.ui.common.pickDate
import com.healthtrack.app.ui.common.selectChoice
import com.healthtrack.app.ui.common.setupChoices
import dagger.hilt.android.AndroidEntryPoint
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The Records tab.
 *  - All records: every record, newest first, with filters, swipe to delete,
 *    long-press to select several, "Delete all shown", and Undo.
 *  - By day: one day at a time with a daily summary (the original History screen).
 */
@AndroidEntryPoint
class HistoryFragment : BindingFragment<FragmentHistoryBinding>() {

    private val dayVm: HistoryViewModel by viewModels()
    private val vm: RecordsViewModel by viewModels()

    private lateinit var recordsAdapter: RecordsAdapter

    /** While records are selected, Back clears the selection instead of leaving the screen. */
    private val clearSelectionOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = vm.clearSelection()
    }

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentHistoryBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, clearSelectionOnBack)
        setUpToolbar()
        setUpList()
        setUpDay()

        binding.toggleMode.addOnButtonCheckedListener { _, id, checked ->
            if (checked) vm.setMode(if (id == R.id.btnModeDay) RecordsMode.DAY else RecordsMode.LIST)
        }

        collectWhileStarted(vm.state, ::render)
        collectWhileStarted(vm.events) { e ->
            when (e) {
                is RecordsEvent.ConfirmDelete -> confirmDelete(e.keys)
                is RecordsEvent.Deleted -> showUndo(e.keys)
            }
        }
    }

    private fun openRecord(item: HistoryItem) {
        val dest = when (item) {
            is HistoryItem.Glucose -> R.id.glucoseEntryFragment
            is HistoryItem.Bp -> R.id.bpEntryFragment
            is HistoryItem.Activity -> R.id.activityEntryFragment
            is HistoryItem.Hba1c -> R.id.hba1cEntryFragment
        }
        findNavController().navigate(dest, bundleOf("id" to item.id))
    }

    // ======================= Toolbar =======================

    private fun setUpToolbar() = with(binding.toolbar) {
        setNavigationOnClickListener { vm.clearSelection() }
        setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_pick_date -> { openDayPicker(); true }
                R.id.action_select_all -> { vm.selectAll(); true }
                R.id.action_delete_selected -> { vm.requestDeleteSelected(); true }
                R.id.action_delete_all -> { vm.requestDeleteAll(); true }
                else -> false
            }
        }
    }

    private fun renderToolbar(s: RecordsState) = with(binding.toolbar) {
        val selecting = s.mode == RecordsMode.LIST && s.selecting
        title = if (selecting) "${s.selected.size} selected" else "Records"
        navigationIcon = if (selecting) ContextCompat.getDrawable(context, R.drawable.ic_close) else null
        navigationContentDescription = if (selecting) "Cancel selection" else null
        menu.findItem(R.id.action_pick_date).isVisible = s.mode == RecordsMode.DAY
        menu.findItem(R.id.action_select_all).isVisible = selecting
        menu.findItem(R.id.action_delete_selected).isVisible = selecting
        menu.findItem(R.id.action_delete_all).isVisible = s.mode == RecordsMode.LIST && !selecting && s.total > 0
    }

    // ======================= All records =======================

    private fun setUpList() = with(binding) {
        recordsAdapter = RecordsAdapter(
            onClick = { item ->
                if (vm.state.value.selecting) vm.toggle(item.key) else openRecord(item)
            },
            onLongClick = { item -> vm.toggle(item.key) },
        )
        val lm = LinearLayoutManager(requireContext())
        rvRecords.layoutManager = lm
        rvRecords.adapter = recordsAdapter
        rvRecords.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && lm.findLastVisibleItemPosition() >= recordsAdapter.itemCount - 15) vm.loadMore()
            }
        })
        ItemTouchHelper(SwipeToDelete()).attachToRecyclerView(rvRecords)

        chipsType.setupChoices(TypeFilter.entries, { it.label }, vm::setType)
        chipsRange.setupChoices(RangeFilter.entries, { it.label }) { r ->
            // "Custom…" opens a date-range picker; the filter changes only once dates are picked.
            if (r == RangeFilter.CUSTOM) {
                if (vm.currentRange != RangeFilter.CUSTOM) openRangePicker()
            } else {
                vm.setRange(r)
            }
        }
        tvCustomRange.setOnClickListener { openRangePicker() }
    }

    private fun render(s: RecordsState) = with(binding) {
        renderToolbar(s)
        clearSelectionOnBack.isEnabled = s.mode == RecordsMode.LIST && s.selecting

        val modeButton = if (s.mode == RecordsMode.DAY) R.id.btnModeDay else R.id.btnModeList
        if (toggleMode.checkedButtonId != modeButton) toggleMode.check(modeButton)
        listContainer.isVisible = s.mode == RecordsMode.LIST
        dayContainer.isVisible = s.mode == RecordsMode.DAY

        chipsType.selectChoice(s.type)
        chipsRange.selectChoice(s.range)
        tvCustomRange.isVisible = s.range == RangeFilter.CUSTOM && s.customFrom != null
        if (s.customFrom != null && s.customTo != null) {
            tvCustomRange.text = "${Dates.day(s.customFrom)} – ${Dates.day(s.customTo)} · Change"
        }

        tvSummary.text = when {
            !s.loaded || s.total == 0 -> ""
            s.selecting -> "Tap records to select or unselect them. Select all picks every record these filters match."
            else -> {
                val n = if (s.total == 1) "1 record" else "${s.total} records"
                val parts = s.counts.entries.sortedBy { it.key.ordinal }.joinToString(" · ") { (k, c) -> k.count(c) }
                val line = if (s.counts.size > 1) "$n · $parts" else n
                "$line\nSwipe left to delete · long-press to select several"
            }
        }
        tvListEmpty.isVisible = s.loaded && s.items.isEmpty()

        recordsAdapter.unit = s.unit
        recordsAdapter.showPending = !s.isGuest
        recordsAdapter.selected = s.selected
        recordsAdapter.submitList(s.items)
    }

    private fun openRangePicker() {
        val s = vm.state.value
        val builder = MaterialDatePicker.Builder.dateRangePicker()
            .setTitleText("Show records from")
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointBackward.now()).build())
        if (s.customFrom != null && s.customTo != null) {
            builder.setSelection(androidx.core.util.Pair(utcMillis(s.customFrom), utcMillis(s.customTo)))
        }
        val picker = builder.build()
        picker.addOnPositiveButtonClickListener { sel ->
            val from = sel.first
            val to = sel.second
            if (from != null && to != null) vm.setCustomRange(utcDate(from), utcDate(to))
        }
        // Cancelled: put the chip back on the range that is actually in use.
        picker.addOnDismissListener { bindingOrNull()?.chipsRange?.selectChoice(vm.currentRange) }
        picker.show(childFragmentManager, "range_picker")
    }

    private fun bindingOrNull(): FragmentHistoryBinding? = if (view != null) binding else null

    // The date pickers work in UTC midnight.
    private fun utcMillis(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun utcDate(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

    // ======================= Delete & undo =======================

    /** Asks before deleting. Large deletes (20 or more) need the number typed in. */
    private fun confirmDelete(keys: List<RecordKey>) {
        val n = keys.size
        val guest = vm.state.value.isGuest
        val what = if (n == 1) "this record" else "these $n records"
        val where = if (guest) "They will be removed from this phone."
        else "They will be removed from this phone and from the server, and from your other devices when they sync."
        val message = "${describeKeys(keys)}.\n\n$where You can undo straight after."
        val title = if (n == 1) "Delete this record?" else "Delete $n records?"

        if (n < TYPE_TO_CONFIRM_FROM) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Delete") { _, _ -> vm.delete(keys) }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val input = TextInputEditText(requireContext()).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val field = TextInputLayout(requireContext()).apply {
            hint = "Type $n to confirm"
            addView(input)
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(requireContext()).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(field)
        }
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage("$message\n\nThis deletes $what at once.")
            .setView(box)
            .setPositiveButton("Delete $n") { _, _ -> vm.delete(keys) }
            .setNegativeButton("Cancel", null)
            .show()
        val confirmButton = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        confirmButton.isEnabled = false
        input.doAfterTextChanged { confirmButton.isEnabled = it?.toString()?.trim() == n.toString() }
    }

    private fun showUndo(keys: List<RecordKey>) {
        val n = keys.size
        Snackbar.make(binding.root, if (n == 1) "Record deleted" else "$n records deleted", UNDO_MS)
            .setAction("Undo") { vm.undo(keys) }
            .setAnchorView(requireActivity().findViewById<View>(R.id.bottomNav)) // sit above the tab bar
            .show()
    }

    /** Swipe a record left to delete it (Undo appears straight away). */
    private inner class SwipeToDelete : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
        private val icon by lazy { ContextCompat.getDrawable(requireContext(), R.drawable.ic_delete)!!.mutate() }
        private val background by lazy {
            ColorDrawable(MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorError))
        }

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = false

        override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
            val item = recordsAdapter.currentList.getOrNull(vh.bindingAdapterPosition)
            return if (item is RecordListItem.Entry && !vm.state.value.selecting) ItemTouchHelper.LEFT else 0
        }

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
            val entry = recordsAdapter.currentList.getOrNull(vh.bindingAdapterPosition) as? RecordListItem.Entry
            if (entry == null) {
                recordsAdapter.notifyItemChanged(vh.bindingAdapterPosition)
                return
            }
            vm.delete(listOf(entry.item.key))
        }

        override fun onChildDraw(
            c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
            dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean,
        ) {
            val v = vh.itemView
            if (dX < 0) {
                background.setBounds(v.right + dX.toInt(), v.top, v.right, v.bottom)
                background.draw(c)
                val size = icon.intrinsicWidth
                val margin = (v.height - size) / 2
                val right = v.right - margin.coerceAtMost(size)
                icon.setTint(MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorOnError))
                icon.setBounds(right - size, v.top + margin, right, v.top + margin + size)
                if (right - size > v.right + dX) icon.draw(c)
            }
            super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
        }
    }

    // ======================= By day =======================

    private fun setUpDay() {
        val adapter = HistoryAdapter(::openRecord)
        with(binding) {
            rvEntries.layoutManager = LinearLayoutManager(requireContext())
            rvEntries.adapter = adapter
            btnPrev.setOnClickListener { dayVm.previousDay() }
            btnNext.setOnClickListener { dayVm.nextDay() }
            tvDate.setOnClickListener { openDayPicker() }
        }

        collectWhileStarted(dayVm.state) { s ->
            with(binding) {
                tvDate.text = Dates.relativeDay(s.date)
                btnNext.isEnabled = s.date < LocalDate.now(Dates.zone)
                tvAvgSugar.text = s.avgGlucose?.let { HealthMath.format(it, s.unit) } ?: "–"
                tvAvgBp.text = s.avgBp ?: "–"
                tvActive.text = "${s.minutes} min"
                tvBurned.text = "${s.kcal} kcal"
                tvEmpty.isVisible = s.items.isEmpty()
            }
            adapter.unit = s.unit
            adapter.showPending = !s.isGuest // guests have nothing to upload to yet
            adapter.submitList(s.items)
        }
    }

    private fun openDayPicker() = pickDate(dayVm.state.value.date) { dayVm.pick(it) }

    private companion object {
        const val TYPE_TO_CONFIRM_FROM = 20
        const val UNDO_MS = 6000
    }
}

// ======================= Row binding (shared by both views) =======================

private data class Row(val icon: Int, val color: Int, val title: String, val subtitle: String, val note: String?)

private fun bindHistoryRow(b: ItemHistoryBinding, item: HistoryItem, unit: GlucoseUnit, showPending: Boolean) {
    val ctx = b.root.context
    b.ivPending.isVisible = showPending && item.pending
    val (icon, color, title, subtitle, note) = when (item) {
        is HistoryItem.Glucose -> Row(
            R.drawable.ic_drop, R.color.glucose,
            "${HealthMath.format(item.mgdl, unit)} ${unit.label}",
            item.context.label, item.note,
        ).also { b.badge.root.bindLevel(item.level) }
        is HistoryItem.Bp -> Row(
            R.drawable.ic_heart, R.color.pressure,
            "${item.sys}/${item.dia} mmHg",
            item.pulse?.let { "Pulse $it bpm" } ?: "Blood pressure", item.note,
        ).also { b.badge.root.bindLevel(item.level) }
        is HistoryItem.Activity -> Row(
            R.drawable.ic_activity, R.color.activity,
            "${item.type.label} · ${item.minutes} min",
            listOfNotNull(item.km?.let { "%.1f km".format(it) }, "${item.kcal} kcal").joinToString(" · "),
            item.note,
        ).also { b.badge.root.bindLevel(null) }
        is HistoryItem.Hba1c -> Row(
            R.drawable.ic_lab, R.color.hba1c,
            "HbA1c ${A1cMath.describe(item.percent)}",
            "≈ average ${HealthMath.format(A1cMath.eagMgdl(item.percent), unit)} ${unit.label}",
            item.note,
        ).also { b.badge.root.bindLevel(item.level) }
    }
    b.ivIcon.setImageResource(icon)
    b.ivIcon.setColorFilter(ContextCompat.getColor(ctx, color))
    b.tvTitle.text = title
    b.tvSubtitle.text = "${Dates.time(item.time)} · $subtitle"
    b.tvNote.text = note
    b.tvNote.isVisible = !note.isNullOrBlank()
}

/** By-day list. */
private class HistoryAdapter(
    private val onClick: (HistoryItem) -> Unit,
) : ListAdapter<HistoryItem, HistoryAdapter.VH>(Diff) {

    var unit: GlucoseUnit = GlucoseUnit.MG_DL
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) { field = value; notifyDataSetChanged() }
        }

    var showPending: Boolean = true
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) { field = value; notifyDataSetChanged() }
        }

    class VH(val b: ItemHistoryBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        holder.b.root.setOnClickListener { onClick(item) }
        bindHistoryRow(holder.b, item, unit, showPending)
    }

    private object Diff : DiffUtil.ItemCallback<HistoryItem>() {
        override fun areItemsTheSame(a: HistoryItem, b: HistoryItem) = a.id == b.id
        override fun areContentsTheSame(a: HistoryItem, b: HistoryItem) = a == b
    }
}

/** All-records list: date headers + records, with selection. */
private class RecordsAdapter(
    private val onClick: (HistoryItem) -> Unit,
    private val onLongClick: (HistoryItem) -> Unit,
) : ListAdapter<RecordListItem, RecyclerView.ViewHolder>(Diff) {

    var unit: GlucoseUnit = GlucoseUnit.MG_DL
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) { field = value; notifyDataSetChanged() }
        }

    var showPending: Boolean = true
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) { field = value; notifyDataSetChanged() }
        }

    var selected: Set<RecordKey> = emptySet()
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) { field = value; notifyDataSetChanged() }
        }

    class HeaderVH(val b: ItemRecordHeaderBinding) : RecyclerView.ViewHolder(b.root)
    class EntryVH(val b: ItemHistoryBinding) : RecyclerView.ViewHolder(b.root)

    override fun getItemViewType(position: Int) =
        if (getItem(position) is RecordListItem.Header) TYPE_HEADER else TYPE_ENTRY

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) HeaderVH(ItemRecordHeaderBinding.inflate(inflater, parent, false))
        else EntryVH(ItemHistoryBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is RecordListItem.Header -> (holder as HeaderVH).b.root.text = Dates.relativeDay(row.date)
            is RecordListItem.Entry -> {
                val b = (holder as EntryVH).b
                val item = row.item
                bindHistoryRow(b, item, unit, showPending)
                b.root.isCheckable = true
                b.root.isChecked = item.key in selected
                b.root.setOnClickListener { onClick(item) }
                b.root.setOnLongClickListener { onLongClick(item); true }
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<RecordListItem>() {
        override fun areItemsTheSame(a: RecordListItem, b: RecordListItem) = when {
            a is RecordListItem.Header && b is RecordListItem.Header -> a.date == b.date
            a is RecordListItem.Entry && b is RecordListItem.Entry -> a.item.key == b.item.key
            else -> false
        }
        override fun areContentsTheSame(a: RecordListItem, b: RecordListItem) = a == b
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_ENTRY = 1
    }
}
