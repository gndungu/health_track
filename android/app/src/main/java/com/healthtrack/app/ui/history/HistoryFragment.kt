package com.healthtrack.app.ui.history

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.healthtrack.app.R
import com.healthtrack.app.databinding.FragmentHistoryBinding
import com.healthtrack.app.databinding.ItemHistoryBinding
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.Dates
import com.healthtrack.app.ui.common.bindLevel
import com.healthtrack.app.ui.common.collectWhileStarted
import com.healthtrack.app.ui.common.pickDate
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDate

@AndroidEntryPoint
class HistoryFragment : BindingFragment<FragmentHistoryBinding>() {

    private val vm: HistoryViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentHistoryBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val adapter = HistoryAdapter { item ->
            val dest = when (item) {
                is HistoryItem.Glucose -> R.id.glucoseEntryFragment
                is HistoryItem.Bp -> R.id.bpEntryFragment
                is HistoryItem.Activity -> R.id.activityEntryFragment
                is HistoryItem.Hba1c -> R.id.hba1cEntryFragment
            }
            findNavController().navigate(dest, bundleOf("id" to item.id))
        }

        with(binding) {
            rvEntries.layoutManager = LinearLayoutManager(requireContext())
            rvEntries.adapter = adapter
            btnPrev.setOnClickListener { vm.previousDay() }
            btnNext.setOnClickListener { vm.nextDay() }
            tvDate.setOnClickListener { openPicker() }
            toolbar.setOnMenuItemClickListener { item ->
                if (item.itemId == R.id.action_pick_date) { openPicker(); true } else false
            }
        }

        collectWhileStarted(vm.state) { s ->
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

    private fun openPicker() = pickDate(vm.state.value.date) { vm.pick(it) }
}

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
        val b = holder.b
        val ctx = b.root.context
        b.root.setOnClickListener { onClick(item) }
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

    private data class Row(val icon: Int, val color: Int, val title: String, val subtitle: String, val note: String?)

    private object Diff : DiffUtil.ItemCallback<HistoryItem>() {
        override fun areItemsTheSame(a: HistoryItem, b: HistoryItem) = a.id == b.id
        override fun areContentsTheSame(a: HistoryItem, b: HistoryItem) = a == b
    }
}
