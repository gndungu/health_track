package com.healthtrack.app.domain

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
) {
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
