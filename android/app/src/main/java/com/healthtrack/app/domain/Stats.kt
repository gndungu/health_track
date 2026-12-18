package com.healthtrack.app.domain

import kotlin.math.abs

enum class Direction { UP, DOWN, FLAT }

/** Whether a change is good for the user, bad, or neither. */
enum class Verdict { BETTER, WORSE, NEUTRAL }

/**
 * A value this period compared with the period before.
 * Changes smaller than [flatBelow] count as "about the same".
 */
data class Change(val current: Double, val previous: Double, val flatBelow: Double) {
    val delta: Double get() = current - previous
    val percent: Double? get() = if (previous != 0.0) delta / previous * 100 else null
    val direction: Direction
        get() = when {
            abs(delta) < flatBelow -> Direction.FLAT
            delta > 0 -> Direction.UP
            else -> Direction.DOWN
        }
}

object StatsMath {
    /** How far [x] is outside the range [low, high]; 0 when inside. */
    fun outside(x: Double, low: Double, high: Double): Double = when {
        x < low -> low - x
        x > high -> x - high
        else -> 0.0
    }

    /** Better when the value moves closer to (or into) the target range, worse when it moves away. */
    fun towardRange(c: Change, low: Double, high: Double): Verdict {
        if (c.direction == Direction.FLAT) return Verdict.NEUTRAL
        val before = outside(c.previous, low, high)
        val now = outside(c.current, low, high)
        return when {
            now < before -> Verdict.BETTER
            now > before -> Verdict.WORSE
            else -> Verdict.NEUTRAL // stayed inside the range
        }
    }

    /** For things you want more of, such as active minutes. */
    fun higherIsBetter(c: Change): Verdict = when (c.direction) {
        Direction.UP -> Verdict.BETTER
        Direction.DOWN -> Verdict.WORSE
        Direction.FLAT -> Verdict.NEUTRAL
    }

    /** Combines two verdicts: any worse wins, then any better. */
    fun combine(a: Verdict, b: Verdict): Verdict = when {
        a == Verdict.WORSE || b == Verdict.WORSE -> Verdict.WORSE
        a == Verdict.BETTER || b == Verdict.BETTER -> Verdict.BETTER
        else -> Verdict.NEUTRAL
    }
}
