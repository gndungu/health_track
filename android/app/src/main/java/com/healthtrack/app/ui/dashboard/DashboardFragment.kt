package com.healthtrack.app.ui.dashboard

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import com.healthtrack.app.R
import com.healthtrack.app.databinding.FragmentDashboardBinding
import com.healthtrack.app.databinding.ViewMetricCardBinding
import com.healthtrack.app.domain.Feature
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

                // Only the cards for what this person tracks (Settings → What I track).
                val sugar = Feature.GLUCOSE in s.features
                val a1c = Feature.HBA1C in s.features
                val heart = Feature.BLOOD_PRESSURE in s.features
                val active = Feature.ACTIVITY in s.features
                headerSugar.isVisible = sugar || a1c
                rowSugar1.isVisible = sugar
                cardInRange.root.isVisible = sugar
                cardHba1c.root.isVisible = a1c
                rowSugar2.isVisible = sugar || a1c
                headerHeart.isVisible = heart
                rowHeart.isVisible = heart
                headerActivity.isVisible = active
                rowActivity.isVisible = active
                cardGlucose.show("Average blood sugar", Tint.GLUCOSE, s.glucose)
                cardFasting.show("Fasting average", Tint.GLUCOSE, s.fasting)
                cardInRange.show("Time in range", Tint.GLUCOSE, s.inRange)
                cardHba1c.show("HbA1c (latest lab)", Tint.HBA1C, s.hba1c)
                cardBp.show("Average blood pressure", Tint.PRESSURE, s.bp)
                cardPulse.show("Average pulse", Tint.PRESSURE, s.pulse)
                cardMinutes.show("Active minutes", Tint.ACTIVITY, s.minutes)
                cardCalories.show("Calories burned", Tint.ACTIVITY, s.calories)
            }
        }
    }

    /** Tile background and the text colour that goes on it. */
    private enum class Tint(val container: Int, val onContainer: Int) {
        GLUCOSE(R.color.glucose_container, R.color.on_glucose_container),
        PRESSURE(R.color.pressure_container, R.color.on_pressure_container),
        HBA1C(R.color.hba1c_container, R.color.on_hba1c_container),
        ACTIVITY(R.color.activity_container, R.color.on_activity_container),
    }

    private fun ViewMetricCardBinding.show(title: String, tint: Tint, m: Metric?) {
        val ctx = root.context
        val onTint = ContextCompat.getColor(ctx, tint.onContainer)
        root.setCardBackgroundColor(ContextCompat.getColor(ctx, tint.container))
        tvTitle.text = title
        tvTitle.setTextColor(onTint)
        tvValue.text = m?.value ?: "–"
        tvValue.setTextColor(onTint)
        tvUnit.text = m?.unit.orEmpty()
        tvUnit.setTextColor(onTint)
        tvDetail.setTextColor(onTint)
        tvTrend.isVisible = !m?.trend.isNullOrBlank()
        tvTrend.text = m?.trend
        val trendColor = when (m?.verdict) {
            Verdict.BETTER -> ContextCompat.getColor(ctx, R.color.level_normal)
            Verdict.WORSE -> ContextCompat.getColor(ctx, R.color.level_high)
            else -> onTint
        }
        tvTrend.setTextColor(trendColor)
        tvTrend.backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(trendColor, 36))
        tvDetail.text = m?.detail.orEmpty()
        // Screen readers: say whether the change is good or bad, not just the arrow.
        root.contentDescription = listOfNotNull(
            title, m?.let { "${it.value} ${it.unit}" }, m?.trend?.takeIf { it.isNotBlank() },
            when (m?.verdict) { Verdict.BETTER -> "improving"; Verdict.WORSE -> "getting worse"; else -> null },
            m?.detail,
        ).joinToString(", ")
    }
}
