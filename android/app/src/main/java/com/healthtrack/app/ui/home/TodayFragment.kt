package com.healthtrack.app.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.color.MaterialColors
import com.healthtrack.app.R
import com.healthtrack.app.databinding.FragmentTodayBinding
import com.healthtrack.app.databinding.ItemHistoryBinding
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.sync.SyncStatus
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.Dates
import com.healthtrack.app.ui.common.bindLevel
import com.healthtrack.app.ui.common.collectWhileStarted
import com.healthtrack.app.ui.common.openAccountScreen
import com.healthtrack.app.ui.history.HistoryItem
import com.healthtrack.app.ui.history.bindHistoryRow
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

@AndroidEntryPoint
class TodayFragment : BindingFragment<FragmentTodayBinding>() {

    private val vm: HomeViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentTodayBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            // Tap a tile to add that kind of reading.
            tileGlucose.setOnClickListener { findNavController().navigate(R.id.glucoseEntryFragment) }
            tileBp.setOnClickListener { findNavController().navigate(R.id.bpEntryFragment) }
            tileA1c.setOnClickListener { findNavController().navigate(R.id.hba1cEntryFragment) }
            tileActivity.setOnClickListener { findNavController().navigate(R.id.activityEntryFragment) }
            btnGuestRegister.setOnClickListener { openAccountScreen(register = true) }
            btnGuestLogin.setOnClickListener { openAccountScreen(register = false) }
            toolbar.setOnMenuItemClickListener { item ->
                if (item.itemId == R.id.action_sync) {
                    vm.syncNow()
                    Toast.makeText(requireContext(), "Syncing…", Toast.LENGTH_SHORT).show()
                    true
                } else false
            }
        }
        collectWhileStarted(vm.state, ::render)
    }

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)

    private fun render(s: HomeState) = with(binding) {
        val unit = s.user?.glucoseUnit ?: GlucoseUnit.MG_DL
        val firstName = s.user?.name?.substringBefore(' ')?.takeIf { it.isNotBlank() }
        val hour = LocalTime.now(Dates.zone).hour
        val greeting = when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
        toolbar.title = if (firstName != null) "$greeting, $firstName" else greeting
        toolbar.subtitle = Dates.day(LocalDate.now(Dates.zone))

        // Guest banner: data is on this phone only
        cardGuest.isVisible = s.isGuest
        tvGuestBanner.text = "Create a free account to back up your readings and use them on other devices. " +
            "Everything you've recorded so far will be uploaded."

        renderSyncIcon(s)
        renderStatus(s)

        // Only the tiles for what this person tracks (Settings → What I track).
        tileGlucose.isVisible = Feature.GLUCOSE in s.features
        tileBp.isVisible = Feature.BLOOD_PRESSURE in s.features
        tileA1c.isVisible = Feature.HBA1C in s.features
        tileActivity.isVisible = Feature.ACTIVITY in s.features
        rowTiles1.isVisible = tileGlucose.isVisible || tileBp.isVisible
        rowTiles2.isVisible = tileA1c.isVisible || tileActivity.isVisible
        // The HbA1c estimate needs both blood sugar readings and HbA1c.
        tvA1cEstimate.isVisible = Feature.GLUCOSE in s.features && Feature.HBA1C in s.features

        // ---- Blood sugar tile ----
        val g = s.latestGlucose
        tvGlucoseValue.text = g?.let { HealthMath.format(it.valueMgdl, unit) } ?: "–"
        tvGlucoseUnit.text = unit.label
        badgeGlucose.root.bindLevel(g?.let { s.targets.glucoseLevel(it.valueMgdl) })
        tvGlucoseMeta.text = g?.let {
            "${GlucoseContext.from(it.context).label} · ${Dates.relativeDay(Dates.toLocalDate(it.measuredAt))} ${Dates.time(it.measuredAt)}"
        } ?: "Tap to add a reading"

        // ---- Blood pressure tile ----
        val b = s.latestBp
        tvBpValue.text = b?.let { "${it.systolic}/${it.diastolic}" } ?: "–"
        badgeBp.root.bindLevel(b?.let { s.targets.bpLevel(it.systolic, it.diastolic) })
        tvBpMeta.text = b?.let {
            listOfNotNull(
                it.pulse?.let { p -> "Pulse $p" },
                "${Dates.relativeDay(Dates.toLocalDate(it.measuredAt))} ${Dates.time(it.measuredAt)}",
            ).joinToString(" · ")
        } ?: "Tap to add a reading"

        // ---- HbA1c tile ----
        val a = s.latestHba1c
        tvA1cValue.text = a?.let { A1cMath.format(it.percent) } ?: "–"
        badgeA1c.root.bindLevel(a?.let { s.targets.hba1cLevel(it.percent) })
        tvA1cMeta.text = a?.let {
            "≈ ${HealthMath.format(A1cMath.eagMgdl(it.percent), unit)} ${unit.label} average · ${Dates.day(Dates.toLocalDate(it.measuredAt))}"
        } ?: "Tap to add a lab result"

        // ---- Activity tile ----
        tvActivityValue.text = s.todayMinutes.toString()
        tvActivityMeta.text = if (s.todayActivities.isEmpty()) "Tap to add an activity"
        else "${s.todayCalories} kcal · ${String.format(Locale.US, "%.1f", s.todayDistance)} km"

        tvA1cEstimate.text = a1cEstimateText(s, unit)

        renderTimeline(s.todayItems, unit, showPending = !s.isGuest)
        Unit
    }

    private fun renderSyncIcon(s: HomeState) = with(binding) {
        val syncItem = toolbar.menu.findItem(R.id.action_sync)
        syncItem.isVisible = !s.isGuest
        val (icon, title) = when {
            s.syncStatus == SyncStatus.SYNCING -> R.drawable.ic_sync to "Syncing"
            s.pending > 0 || s.syncStatus == SyncStatus.FAILED -> R.drawable.ic_cloud_upload to "${s.pending} change(s) waiting to sync. Tap to retry."
            else -> R.drawable.ic_cloud_done to "All changes synced"
        }
        syncItem.setIcon(icon)
        syncItem.title = title
        syncItem.icon?.setTint(
            if (s.pending > 0) MaterialColors.getColor(toolbar, com.google.android.material.R.attr.colorError)
            else MaterialColors.getColor(toolbar, com.google.android.material.R.attr.colorPrimary)
        )
    }

    private fun renderStatus(s: HomeState) = with(binding) {
        val st = s.status
        cardStatus.isVisible = st != null
        if (st == null) return@with
        val (bg, fg, icon) = when (st.kind) {
            StatusKind.GOOD -> Triple(R.color.good_container, R.color.on_good_container, R.drawable.ic_check)
            StatusKind.WARN -> Triple(R.color.warn_container, R.color.on_warn_container, R.drawable.ic_info)
            StatusKind.NEUTRAL -> Triple(R.color.surface_variant, R.color.on_surface, R.drawable.ic_info)
        }
        cardStatus.setCardBackgroundColor(color(bg))
        ivStatus.setImageResource(icon)
        ivStatus.setColorFilter(color(fg))
        tvStatusTitle.text = st.title
        tvStatusTitle.setTextColor(color(fg))
        tvStatusBody.text = st.body
        tvStatusBody.setTextColor(color(fg))
    }

    /** Today's records, newest first. Tap one to edit it. */
    private fun renderTimeline(items: List<HistoryItem>, unit: GlucoseUnit, showPending: Boolean) = with(binding) {
        llToday.removeAllViews()
        tvTodayEmpty.isVisible = items.isEmpty()
        val inflater = LayoutInflater.from(requireContext())
        for (item in items) {
            val row = ItemHistoryBinding.inflate(inflater, llToday, false)
            bindHistoryRow(row, item, unit, showPending)
            row.root.setOnClickListener {
                val dest = when (item) {
                    is HistoryItem.Glucose -> R.id.glucoseEntryFragment
                    is HistoryItem.Bp -> R.id.bpEntryFragment
                    is HistoryItem.Activity -> R.id.activityEntryFragment
                    is HistoryItem.Hba1c -> R.id.hba1cEntryFragment
                }
                findNavController().navigate(dest, bundleOf("id" to item.id))
            }
            llToday.addView(row.root)
        }
    }

    /** Estimated A1c from the user's own readings, compared with the latest lab result when there is one. */
    private fun a1cEstimateText(s: HomeState, unit: GlucoseUnit): String {
        val avg = s.glucose90Avg
        if (avg == null || s.glucose90Count < A1cMath.MIN_READINGS_FOR_ESTIMATE) {
            return "Log at least ${A1cMath.MIN_READINGS_FOR_ESTIMATE} blood sugar readings to see an estimated HbA1c " +
                "from your own readings (${s.glucose90Count} in the last 90 days so far)."
        }
        val est = A1cMath.a1cFromAverage(avg)
        val base = "Your ${s.glucose90Count} readings from the last 90 days average " +
            "${HealthMath.format(avg, unit)} ${unit.label}, which suggests an HbA1c of about ${A1cMath.format(est)}%."
        val lab = s.latestHba1c ?: return "$base This is a rough guide. Only a lab test gives your real HbA1c."
        val diff = est - lab.percent
        val compare = when {
            kotlin.math.abs(diff) < 0.5 -> "That is close to your lab result."
            diff > 0 -> "That is higher than your lab result. Readings taken mostly after meals can push the average up."
            else -> "That is lower than your lab result. Readings taken mostly when fasting can pull the average down."
        }
        return "$base $compare"
    }
}
