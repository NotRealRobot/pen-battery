package com.playbuddy.penbattery.storage

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
internal val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

data class DayRecord(
    val date: String,
    val pct: Int,
    val time: String,
    val count: Int,
    val countExact: Boolean = true,
) {
    fun timestampMillis(zone: ZoneId = ZoneId.systemDefault()): Long =
        runCatching {
            val day = LocalDate.parse(date, DATE_FORMAT)
            val clock = if (time.isBlank()) LocalTime.MIDNIGHT else LocalTime.parse(time, TIME_FORMAT)
            LocalDateTime.of(day, clock).atZone(zone).toInstant().toEpochMilli()
        }.getOrDefault(-1L)
}

data class SamplePoint(val ts: Long, val pct: Int)

data class Cycle(val startTs: Long, val endTs: Long, val manual: Boolean)

data class SealedCycle(
    val index: Int,
    val startTs: Long,
    val endTs: Long,
    val manual: Boolean,
)

data class DeviceChoice(
    val address: String,
    val name: String,
    val label: String,
    val current: Boolean,
)

fun penStorageSuffix(address: String?): String {
    if (address == null) return ""
    return "_" + address.uppercase(Locale.ROOT).replace(':', '_')
}

internal fun dayOf(epochMillis: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
