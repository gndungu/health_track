package com.healthtrack.app.domain

/**
 * The things HealthTrack can track. Each person chooses which ones they use in Settings;
 * the others are hidden on every screen. Hidden data is kept and still syncs.
 */
enum class Feature(val label: String, val description: String) {
    GLUCOSE("Blood sugar", "Finger-prick or meter readings, time in range"),
    HBA1C("HbA1c", "Lab results, usually every 3 months"),
    BLOOD_PRESSURE("Blood pressure", "Systolic, diastolic and pulse"),
    ACTIVITY("Activity", "Walking, running, minutes and calories");

    companion object {
        val ALL: Set<Feature> = entries.toSet()

        /** Reads saved names; anything missing or empty means "everything on". */
        fun parse(names: Set<String>?): Set<Feature> =
            names?.mapNotNull { n -> entries.firstOrNull { it.name == n } }?.toSet()?.takeIf { it.isNotEmpty() } ?: ALL
    }
}
