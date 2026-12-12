package com.healthtrack.app.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.color.MaterialColors
import com.healthtrack.app.R
import com.healthtrack.app.databinding.FragmentTodayBinding
import com.healthtrack.app.domain.ActivityType
import com.healthtrack.app.domain.GlucoseContext
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.sync.SyncStatus
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.Dates
import com.healthtrack.app.ui.common.bindLevel
import com.healthtrack.app.ui.common.collectWhileStarted
import com.healthtrack.app.ui.common.openAccountScreen
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDate

@AndroidEntryPoint
class TodayFragment : BindingFragment<FragmentTodayBinding>() {

    private val vm: HomeViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentTodayBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        with(binding) {
            btnAddGlucose.setOnClickListener { findNavController().navigate(R.id.glucoseEntryFragment) }
            btnAddBp.setOnClickListener { findNavController().navigate(R.id.bpEntryFragment) }
            btnAddActivity.setOnClickListener { findNavController().navigate(R.id.activityEntryFragment) }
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

    private fun render(s: HomeState) = with(binding) {
        val unit = s.user?.glucoseUnit ?: GlucoseUnit.MG_DL
        toolbar.title = s.user?.name?.substringBefore(' ')?.takeIf { it.isNotBlank() }?.let { "Hello, $it" } ?: "Hello"
        toolbar.subtitle = Dates.day(LocalDate.now(Dates.zone))

        // Guest banner: data is on this phone only
        cardGuest.isVisible = s.isGuest
        tvGuestBanner.text = "Create a free account to back up your readings and use them on other devices. " +
            "Everything you've recorded so far will be uploaded."

        // Sync icon (accounts only)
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

        // Blood sugar
        val g = s.latestGlucose
        tvGlucoseEmpty.isVisible = g == null
        glucoseContent.isVisible = g != null
        if (g != null) {
            tvGlucoseValue.text = HealthMath.format(g.valueMgdl, unit)
            tvGlucoseUnit.text = unit.label
            badgeGlucose.root.bindLevel(s.targets.glucoseLevel(g.valueMgdl))
            tvGlucoseMeta.text = "${GlucoseContext.from(g.context).label} · " +
                "${Dates.relativeDay(Dates.toLocalDate(g.measuredAt))} ${Dates.time(g.measuredAt)}"
            tvGlucoseCount.text = "${s.todayGlucoseCount} reading(s) today"
        }

        // Blood pressure
        val b = s.latestBp
        tvBpEmpty.isVisible = b == null
        bpContent.isVisible = b != null
        if (b != null) {
            tvBpValue.text = "${b.systolic}/${b.diastolic}"
            badgeBp.root.bindLevel(s.targets.bpLevel(b.systolic, b.diastolic))
            tvBpMeta.text = listOfNotNull(
                b.pulse?.let { "Pulse $it bpm" },
                "${Dates.relativeDay(Dates.toLocalDate(b.measuredAt))} ${Dates.time(b.measuredAt)}",
            ).joinToString(" · ")
        }

        // Activity
        tvMinutes.text = s.todayMinutes.toString()
        tvCalories.text = s.todayCalories.toString()
        tvDistance.text = "%.1f".format(s.todayDistance)
        tvActivityList.isVisible = s.todayActivities.isNotEmpty()
        tvActivityList.text = s.todayActivities.joinToString(" · ") {
            "${ActivityType.from(it.type).label} ${it.durationMinutes} min"
        }
        Unit
    }
}
