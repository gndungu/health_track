package com.healthtrack.app.ui.dashboard

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import com.google.android.material.color.MaterialColors
import com.healthtrack.app.R
import com.healthtrack.app.databinding.FragmentDashboardBinding
import com.healthtrack.app.databinding.ViewMetricCardBinding
import com.healthtrack.app.domain.Verdict
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.collectWhileStarted
import com.healthtrack.app.ui.common.selectChoice
import com.healthtrack.app.ui.common.setupChoices
import dagger.hilt.android.AndroidEntryPoint

/** Averages for a period, latest readings, and whether each went up or down since the period before. */
@AndroidEntryPoint
class DashboardFragment : BindingFragment<FragmentDashboardBinding>() {

    private val vm: DashboardViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentDashboardBinding.inflate(inflater, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.chipsRange.setupChoices(DashRange.entries, { it.label }, vm::setRange)

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                chipsRange.selectChoice(s.range)
                tvPeriod.text = s.periodText
                cardGlucose.show("Average blood sugar", R.color.glucose, s.glucose)
                cardFasting.show("Fasting average", R.color.glucose, s.fasting)
                cardInRange.show("Time in range", R.color.glucose, s.inRange)
                cardHba1c.show("HbA1c (latest lab)", R.color.hba1c, s.hba1c)
                cardBp.show("Average blood pressure", R.color.pressure, s.bp)
                cardPulse.show("Average pulse", R.color.pressure, s.pulse)
                cardMinutes.show("Active minutes", R.color.activity, s.minutes)
                cardCalories.show("Calories burned", R.color.activity, s.calories)
            }
        }
    }

    private fun ViewMetricCardBinding.show(title: String, colorRes: Int, m: Metric?) {
        tvTitle.text = title
        tvTitle.setTextColor(ContextCompat.getColor(root.context, colorRes))
        tvValue.text = m?.value ?: "–"
        tvUnit.text = m?.unit.orEmpty()
        tvTrend.isVisible = !m?.trend.isNullOrBlank()
        tvTrend.text = m?.trend
        tvTrend.setTextColor(
            when (m?.verdict) {
                Verdict.BETTER -> ContextCompat.getColor(root.context, R.color.level_normal)
                Verdict.WORSE -> ContextCompat.getColor(root.context, R.color.level_high)
                else -> MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurfaceVariant)
            }
        )
        tvDetail.text = m?.detail.orEmpty()
        // Screen readers: say whether the change is good or bad, not just the arrow.
        root.contentDescription = listOfNotNull(
            title, m?.let { "${it.value} ${it.unit}" }, m?.trend?.takeIf { it.isNotBlank() },
            when (m?.verdict) { Verdict.BETTER -> "improving"; Verdict.WORSE -> "getting worse"; else -> null },
            m?.detail,
        ).joinToString(", ")
    }
}
