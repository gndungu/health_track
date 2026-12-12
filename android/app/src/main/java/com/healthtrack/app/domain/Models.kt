package com.healthtrack.app.domain

import java.util.Locale
import kotlin.math.roundToInt

enum class GlucoseContext(val label: String) {
    FASTING("Fasting"),
    BEFORE_MEAL("Before meal"),
    AFTER_MEAL("After meal"),
    BEDTIME("Bedtime"),
    RANDOM("Random");

    companion object {
        fun from(value: String) = entries.firstOrNull { it.name == value } ?: RANDOM
    }
}

/** MET values from the Compendium of Physical Activities (typical moderate intensity). */
enum class ActivityType(val label: String, val met: Double, val hasDistance: Boolean) {
    WALK("Walking", 3.5, true),
    BRISK_WALK("Brisk walking", 4.3, true),
    RUN("Running", 9.8, true),
    JOG("Jogging", 7.0, true),
    CYCLE("Cycling", 7.5, true),
    SWIM("Swimming", 6.0, true),
    GYM("Gym / weights", 5.0, false),
    YOGA("Yoga", 2.5, false),
    DANCE("Dancing", 5.5, false),
    OTHER("Other", 4.0, false);

    companion object {
        fun from(value: String) = entries.firstOrNull { it.name == value } ?: OTHER
    }
}

enum class GlucoseUnit(val label: String) {
    MG_DL("mg/dL"),
    MMOL_L("mmol/L");

    companion object {
        fun from(value: String?) = entries.firstOrNull { it.name == value } ?: MG_DL
    }
}

object HealthMath {
    private const val MGDL_PER_MMOL = 18.0182

    /** calories = MET × weight(kg) × hours */
    fun estimateCalories(type: ActivityType, weightKg: Double, minutes: Int): Int =
        (type.met * weightKg * (minutes / 60.0)).roundToInt()

    /** Values are always stored in mg/dL; convert only for display / input. */
    fun toDisplay(mgdl: Double, unit: GlucoseUnit): Double =
        if (unit == GlucoseUnit.MMOL_L) mgdl / MGDL_PER_MMOL else mgdl

    fun fromDisplay(value: Double, unit: GlucoseUnit): Double =
        if (unit == GlucoseUnit.MMOL_L) value * MGDL_PER_MMOL else value

    fun format(mgdl: Double, unit: GlucoseUnit): String =
        if (unit == GlucoseUnit.MMOL_L) "%.1f".format(toDisplay(mgdl, unit))
        else toDisplay(mgdl, unit).roundToInt().toString()
}

/**
 * HbA1c ↔ blood sugar. HbA1c reflects roughly the last 2–3 months of blood sugar.
 * Values are stored as a percentage (NGSP/DCCT); mmol/mol (IFCC) is for display/input.
 */
object A1cMath {
    /** Fewest blood sugar readings in 90 days before we show an estimate from them. */
    const val MIN_READINGS_FOR_ESTIMATE = 10

    /** Estimated average glucose (eAG) in mg/dL, ADAG study formula: 28.7 × A1c − 46.7. */
    fun eagMgdl(a1cPercent: Double): Double = 28.7 * a1cPercent - 46.7

    /** The same formula in reverse: an A1c estimate from an average blood sugar (mg/dL). */
    fun a1cFromAverage(avgMgdl: Double): Double = (avgMgdl + 46.7) / 28.7

    fun percentToMmolMol(percent: Double): Double = (percent - 2.15) * 10.929
    fun mmolMolToPercent(mmolMol: Double): Double = mmolMol / 10.929 + 2.15

    fun format(percent: Double): String = String.format(Locale.US, "%.1f", percent)

    /** e.g. "6.8% (51 mmol/mol)" */
    fun describe(percent: Double): String = "${format(percent)}% (${percentToMmolMol(percent).roundToInt()} mmol/mol)"
}

enum class Level { LOW, NORMAL, HIGH }

/**
 * Personal target ranges. Defaults are common general guidelines only —
 * users should set their own targets with their doctor (Settings screen).
 */
data class Targets(
    val glucoseLowMgdl: Double = 70.0,
    val glucoseHighMgdl: Double = 180.0,
    val systolicHigh: Int = 140,
    val diastolicHigh: Int = 90,
    val systolicLow: Int = 90,
    val diastolicLow: Int = 60,
    /** HbA1c goal (%). Many adults with diabetes aim for 7% or below; doctors set personal goals. */
    val hba1cHigh: Double = 7.0,
) {
    fun hba1cLevel(percent: Double) = if (percent > hba1cHigh) Level.HIGH else Level.NORMAL

    fun glucoseLevel(mgdl: Double) = when {
        mgdl < glucoseLowMgdl -> Level.LOW
        mgdl > glucoseHighMgdl -> Level.HIGH
        else -> Level.NORMAL
    }

    fun bpLevel(sys: Int, dia: Int) = when {
        sys >= systolicHigh || dia >= diastolicHigh -> Level.HIGH
        sys < systolicLow || dia < diastolicLow -> Level.LOW
        else -> Level.NORMAL
    }
}

data class UserProfile(
    val id: String,
    val name: String,
    val email: String,
    val weightKg: Double?,
    val glucoseUnit: GlucoseUnit,
)
