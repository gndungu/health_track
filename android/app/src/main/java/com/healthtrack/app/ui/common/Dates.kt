package com.healthtrack.app.ui.common

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Dates {
    val zone: ZoneId get() = ZoneId.systemDefault()
    private val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM yyyy")
    private val shortDayFmt = DateTimeFormatter.ofPattern("d MMM")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val dateTimeFmt = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")

    fun startOfDay(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()
    fun endOfDay(date: LocalDate): Long = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    fun toLocalDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    fun day(date: LocalDate): String = date.format(dayFmt)
    fun shortDay(date: LocalDate): String = date.format(shortDayFmt)
    fun time(millis: Long): String = Instant.ofEpochMilli(millis).atZone(zone).format(timeFmt)
    fun dateTime(millis: Long): String = Instant.ofEpochMilli(millis).atZone(zone).format(dateTimeFmt)

    fun relativeDay(date: LocalDate): String {
        val today = LocalDate.now(zone)
        return when (date) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> day(date)
        }
    }
}
