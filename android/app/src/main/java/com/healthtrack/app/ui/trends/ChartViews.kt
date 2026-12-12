package com.healthtrack.app.ui.trends

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import com.google.android.material.color.MaterialColors
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

data class LineSeries(val color: Int, val values: List<Float?>)

/** A dashed horizontal reference line, e.g. a target limit. */
data class RefLine(val value: Float, val color: Int)

/** Shared axis and grid drawing for the two chart types. */
abstract class BaseChartView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Pixels per dp. Not named "density": inside Canvas extensions that would mean Canvas.density (screen DPI). */
    protected val dp = resources.displayMetrics.density
    protected val leftAxis = 40 * dp
    protected val bottomAxis = 22 * dp

    protected val axisText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
        color = MaterialColors.getColor(this@BaseChartView, com.google.android.material.R.attr.colorOnSurfaceVariant)
    }
    protected val gridPaint = Paint().apply {
        strokeWidth = 1f
        color = MaterialColors.getColor(this@BaseChartView, com.google.android.material.R.attr.colorOutlineVariant)
    }

    protected var labels: List<String> = emptyList()

    // The view's size. Plain width/height inside Canvas extensions would mean the canvas's size.
    protected val viewWidth get() = this@BaseChartView.width.toFloat()
    protected val viewHeight get() = this@BaseChartView.height.toFloat()

    protected fun niceRange(min: Float, max: Float): Pair<Float, Float> {
        val span = (max - min).coerceAtLeast(1f)
        val step = when {
            span <= 10 -> 2f
            span <= 50 -> 10f
            span <= 200 -> 20f
            span <= 1000 -> 100f
            else -> 500f
        }
        val lo = floor((min - span * 0.1f) / step) * step
        val hi = ceil((max + span * 0.1f) / step) * step
        return lo.coerceAtLeast(0f) to hi
    }

    protected fun Canvas.drawGrid(lo: Float, hi: Float, plotH: Float) {
        for (k in 0..3) {
            val v = lo + (hi - lo) * k / 3
            val y = plotH - plotH * k / 3
            drawLine(leftAxis, y, viewWidth, y, gridPaint)
            val text = if (hi - lo < 10) "%.1f".format(v) else v.toInt().toString()
            val tw = axisText.measureText(text)
            drawText(text, leftAxis - tw - 6 * dp, y + axisText.textSize / 3, axisText)
        }
    }

    /** Draws at most ~6 x labels so they don't overlap. */
    protected fun Canvas.drawXLabels(x: (Int) -> Float) {
        if (labels.isEmpty()) return
        val every = max(1, ceil(labels.size / 6f).toInt())
        labels.forEachIndexed { i, label ->
            val isLast = i == labels.lastIndex
            if (i % every != 0 && !isLast) return@forEachIndexed
            if (!isLast && labels.lastIndex - i < every / 2) return@forEachIndexed
            val tw = axisText.measureText(label)
            val cx = (x(i) - tw / 2).coerceIn(0f, viewWidth - tw)
            drawText(label, cx, viewHeight - 4 * dp, axisText)
        }
    }
}

/** Multi-series line chart. Null values leave a gap (no reading that day). */
class LineChartView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : BaseChartView(context, attrs) {

    private var series: List<LineSeries> = emptyList()
    private var refLines: List<RefLine> = emptyList()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * dp
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val refPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * dp
        pathEffect = DashPathEffect(floatArrayOf(6 * dp, 5 * dp), 0f)
    }

    fun setData(series: List<LineSeries>, labels: List<String>, refLines: List<RefLine> = emptyList()) {
        this.series = series
        this.labels = labels
        this.refLines = refLines
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val all = series.flatMap { it.values.filterNotNull() } + refLines.map { it.value }
        if (all.isEmpty()) return
        val (lo, hi) = niceRange(all.min(), all.max())
        val plotW = width - leftAxis
        val plotH = height - bottomAxis
        val n = labels.size
        val x = { i: Int -> leftAxis + if (n <= 1) plotW / 2 else plotW * i / (n - 1) }
        val y = { v: Float -> plotH - (v - lo) / (hi - lo) * plotH }

        canvas.drawGrid(lo, hi, plotH)
        canvas.drawXLabels(x)

        refLines.forEach { r ->
            refPaint.color = r.color
            refPaint.alpha = 150
            val path = Path().apply { moveTo(leftAxis, y(r.value)); lineTo(width.toFloat(), y(r.value)) }
            canvas.drawPath(path, refPaint)
        }

        val radius = (if (n > 40) 1.5f else 3f) * dp
        series.forEach { s ->
            linePaint.color = s.color
            dotPaint.color = s.color
            val path = Path()
            var started = false
            s.values.forEachIndexed { i, v ->
                if (v == null) {
                    started = false
                } else if (!started) {
                    path.moveTo(x(i), y(v)); started = true
                } else {
                    path.lineTo(x(i), y(v))
                }
            }
            canvas.drawPath(path, linePaint)
            s.values.forEachIndexed { i, v -> if (v != null) canvas.drawCircle(x(i), y(v), radius, dotPaint) }
        }
    }
}

class BarChartView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : BaseChartView(context, attrs) {

    private var values: List<Float> = emptyList()
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun setData(values: List<Float>, labels: List<String>, color: Int) {
        this.values = values
        this.labels = labels
        barPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return
        val hi = niceRange(0f, max(values.max(), 1f)).second
        val plotW = width - leftAxis
        val plotH = height - bottomAxis
        val slot = plotW / values.size
        val barW = (slot * 0.65f).coerceAtLeast(2f)

        canvas.drawGrid(0f, hi, plotH)
        canvas.drawXLabels { i -> leftAxis + slot * i + slot / 2 }

        val r = 3 * dp
        values.forEachIndexed { i, v ->
            if (v <= 0f) return@forEachIndexed
            val h = v / hi * plotH
            val left = leftAxis + slot * i + (slot - barW) / 2
            rect.set(left, plotH - h, left + barW, plotH)
            canvas.drawRoundRect(rect, r, r, barPaint)
        }
    }
}
