package com.healthtrack.app.ui.trends

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import com.healthtrack.app.R
import com.healthtrack.app.databinding.FragmentTrendsBinding
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.Feature
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.ui.common.Dates
import com.healthtrack.app.ui.common.BindingFragment
import com.healthtrack.app.ui.common.collectWhileStarted
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class TrendsFragment : BindingFragment<FragmentTrendsBinding>() {

    private val vm: TrendsViewModel by viewModels()

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup?) =
        FragmentTrendsBinding.inflate(inflater, container, false)

    private fun color(res: Int) = ContextCompat.getColor(requireContext(), res)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.chipsRange.setOnCheckedStateChangeListener { _, ids ->
            when (ids.firstOrNull()) {
                R.id.chip7 -> vm.setRange(TrendRange.WEEK)
                R.id.chip30 -> vm.setRange(TrendRange.MONTH)
                R.id.chip90 -> vm.setRange(TrendRange.QUARTER)
            }
        }

        collectWhileStarted(vm.state) { s ->
            with(binding) {
                val chipId = when (s.range) {
                    TrendRange.WEEK -> R.id.chip7
                    TrendRange.MONTH -> R.id.chip30
                    TrendRange.QUARTER -> R.id.chip90
                }
                if (chipsRange.checkedChipId != chipId) chipsRange.check(chipId)

                // Only the charts for what this person tracks (Settings → What I track).
                cardGlucoseTrend.isVisible = Feature.GLUCOSE in s.features
                cardA1cTrend.isVisible = Feature.HBA1C in s.features
                cardBpTrend.isVisible = Feature.BLOOD_PRESSURE in s.features
                cardMinutesTrend.isVisible = Feature.ACTIVITY in s.features
                cardCaloriesTrend.isVisible = Feature.ACTIVITY in s.features

                // Blood sugar
                tvGlucoseSummary.text = s.glucoseOverall?.let {
                    "Average ${HealthMath.format(it, s.unit)} ${s.unit.label} · ${s.glucoseInRangePct}% in your range · ${s.glucoseCount} readings"
                } ?: "Unit: ${s.unit.label}"
                showChart(chartGlucose, tvGlucoseEmpty, s.glucoseAvg.any { it != null }, "No blood sugar readings in this period.")
                chartGlucose.setData(
                    listOf(LineSeries(color(R.color.glucose), s.glucoseAvg)),
                    s.labels,
                    listOf(
                        RefLine(HealthMath.toDisplay(s.targets.glucoseHighMgdl, s.unit).toFloat(), color(R.color.level_high)),
                        RefLine(HealthMath.toDisplay(s.targets.glucoseLowMgdl, s.unit).toFloat(), color(R.color.level_low)),
                    ),
                )

                // HbA1c ↔ blood sugar
                val lab = s.latestHba1c
                tvA1cLab.text = when {
                    lab == null -> "No HbA1c lab results yet. Add one from the Today screen."
                    s.hba1cInPeriod.size > 1 -> "Lab HbA1c in this period: " +
                        s.hba1cInPeriod.sortedBy { it.measuredAt }.joinToString(" → ") { A1cMath.format(it.percent) + "%" } +
                        ". Latest ${A1cMath.describe(lab.percent)} matches an average of about " +
                        "${HealthMath.format(A1cMath.eagMgdl(lab.percent), s.unit)} ${s.unit.label}."
                    else -> "Latest lab HbA1c: ${A1cMath.describe(lab.percent)} on ${Dates.day(Dates.toLocalDate(lab.measuredAt))}, " +
                        "matching an average of about ${HealthMath.format(A1cMath.eagMgdl(lab.percent), s.unit)} ${s.unit.label}."
                }
                val avg = s.glucoseOverall
                tvA1cEstimate.text = if (avg != null && s.glucoseCount >= A1cMath.MIN_READINGS_FOR_ESTIMATE) {
                    "Your ${s.glucoseCount} readings in this period average ${HealthMath.format(avg, s.unit)} ${s.unit.label}, " +
                        "which suggests an HbA1c of about ${A1cMath.format(A1cMath.a1cFromAverage(avg))}%."
                } else {
                    "Log at least ${A1cMath.MIN_READINGS_FOR_ESTIMATE} blood sugar readings in this period to see an estimated HbA1c."
                }

                // Blood pressure
                tvBpSummary.text = s.bpOverall?.let { "Average $it mmHg · ${s.bpCount} readings" } ?: ""
                showChart(chartBp, tvBpEmpty, s.systolicAvg.any { it != null }, "No blood pressure readings in this period.")
                chartBp.setData(
                    listOf(
                        LineSeries(color(R.color.pressure), s.systolicAvg),
                        LineSeries(color(R.color.diastolic), s.diastolicAvg),
                    ),
                    s.labels,
                    listOf(
                        RefLine(s.targets.systolicHigh.toFloat(), color(R.color.level_high)),
                        RefLine(s.targets.diastolicHigh.toFloat(), color(R.color.level_high)),
                    ),
                )

                // Activity
                tvMinutesSummary.text = "${s.totalMinutes} min total · active on ${s.activeDays} of ${s.range.days} days"
                showChart(chartMinutes, tvMinutesEmpty, s.totalMinutes > 0, "No activities in this period.")
                chartMinutes.setData(s.minutes, s.labels, color(R.color.activity))

                tvCaloriesSummary.text = "${s.totalCalories} kcal total"
                showChart(chartCalories, tvCaloriesEmpty, s.totalCalories > 0, "No activities in this period.")
                chartCalories.setData(s.calories, s.labels, ColorUtils.setAlphaComponent(color(R.color.activity), 190))
            }
        }
    }

    private fun showChart(chart: View, empty: TextView, hasData: Boolean, emptyText: String) {
        chart.isVisible = hasData
        empty.isVisible = !hasData
        empty.text = emptyText
    }
}
