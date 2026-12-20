package com.healthtrack.app.ui.history

import android.content.res.ColorStateList
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.healthtrack.app.R
import com.healthtrack.app.databinding.ItemHistoryBinding
import com.healthtrack.app.domain.A1cMath
import com.healthtrack.app.domain.GlucoseUnit
import com.healthtrack.app.domain.HealthMath
import com.healthtrack.app.ui.common.Dates
import com.healthtrack.app.ui.common.bindLevel

private data class Row(
    val icon: Int, val color: Int, val container: Int,
    val title: String, val subtitle: String, val note: String?,
)

/** Draws one record row. Shared by Records (both views) and the Today timeline. */
internal fun bindHistoryRow(b: ItemHistoryBinding, item: HistoryItem, unit: GlucoseUnit, showPending: Boolean) {
    val ctx = b.root.context
    b.ivPending.isVisible = showPending && item.pending
    val (icon, color, container, title, subtitle, note) = when (item) {
        is HistoryItem.Glucose -> Row(
            R.drawable.ic_drop, R.color.glucose, R.color.glucose_container,
            "${HealthMath.format(item.mgdl, unit)} ${unit.label}",
            item.context.label, item.note,
        ).also { b.badge.root.bindLevel(item.level) }
        is HistoryItem.Bp -> Row(
            R.drawable.ic_heart, R.color.pressure, R.color.pressure_container,
            "${item.sys}/${item.dia} mmHg",
            item.pulse?.let { "Pulse $it bpm" } ?: "Blood pressure", item.note,
        ).also { b.badge.root.bindLevel(item.level) }
        is HistoryItem.Activity -> Row(
            R.drawable.ic_activity, R.color.activity, R.color.activity_container,
            "${item.type.label} · ${item.minutes} min",
            listOfNotNull(item.km?.let { "%.1f km".format(it) }, "${item.kcal} kcal").joinToString(" · "),
            item.note,
        ).also { b.badge.root.bindLevel(null) }
        is HistoryItem.Hba1c -> Row(
            R.drawable.ic_lab, R.color.hba1c, R.color.hba1c_container,
            "HbA1c ${A1cMath.describe(item.percent)}",
            "≈ average ${HealthMath.format(A1cMath.eagMgdl(item.percent), unit)} ${unit.label}",
            item.note,
        ).also { b.badge.root.bindLevel(item.level) }
    }
    b.iconCircle.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, container))
    b.ivIcon.setImageResource(icon)
    b.ivIcon.setColorFilter(ContextCompat.getColor(ctx, color))
    b.tvTitle.text = title
    b.tvSubtitle.text = "${Dates.time(item.time)} · $subtitle"
    b.tvNote.text = note
    b.tvNote.isVisible = !note.isNullOrBlank()
}
