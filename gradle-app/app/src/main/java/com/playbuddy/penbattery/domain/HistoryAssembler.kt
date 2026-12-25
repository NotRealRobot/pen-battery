package com.playbuddy.penbattery.domain

import com.playbuddy.penbattery.storage.Cycle
import com.playbuddy.penbattery.storage.DATE_FORMAT
import com.playbuddy.penbattery.storage.DayRecord
import com.playbuddy.penbattery.storage.HistoryStore
import com.playbuddy.penbattery.storage.SamplePoint
import com.playbuddy.penbattery.storage.SampleStore
import com.playbuddy.penbattery.storage.SealedCycle
import com.playbuddy.penbattery.storage.TIME_FORMAT
import com.playbuddy.penbattery.storage.dayOf
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.TreeMap

data class HistoryDayView(
    val date: String,
    val record: DayRecord?,
    val isToday: Boolean,
)

data class HistoryGroupView(
    val cycle: SealedCycle,
    val days: List<HistoryDayView>,
)

data class HistorySnapshot(
    val displayAddress: String?,
    val activeAddress: String?,
    val showLegacy: Boolean,
    val canToggleLegacy: Boolean,
    val points: List<SamplePoint>,
    val sealed: List<SealedCycle>,
    val cycle: Cycle,
    val recentDays: List<HistoryDayView>,
    val groups: List<HistoryGroupView>,
    val windowDays: Int,
)

/** Pure-ish coordinator for the 30-day history view; all I/O stays in the injected stores. */
class HistoryAssembler(
    private val history: HistoryStore,
    private val samples: SampleStore,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    fun snapshot(activeAddress: String?, requestedLegacy: Boolean): HistorySnapshot {
        val hasLegacy = samples.hasLegacyData()
        val canToggle = activeAddress != null && hasLegacy
        val showLegacy = hasLegacy && (activeAddress == null || requestedLegacy)
        val address = if (showLegacy) null else activeAddress

        samples.sealCompleted(address)
        val sealed = samples.sealed(address)
        val cycle = samples.cycle(address, WINDOW_DAYS, history.lastFullTs(address))
        val points = chartPoints(address)
        val recentDays = recentDays(address, sealed)
        val groups = sealed.asReversed().map { cycleGroup(address, it) }

        return HistorySnapshot(
            displayAddress = address,
            activeAddress = activeAddress,
            showLegacy = showLegacy,
            canToggleLegacy = canToggle,
            points = points,
            sealed = sealed,
            cycle = cycle,
            recentDays = recentDays,
            groups = groups,
            windowDays = WINDOW_DAYS,
        )
    }

    private fun recentDays(address: String?, sealed: List<SealedCycle>): List<HistoryDayView> {
        val boundary = sealed.maxOfOrNull { it.endTs } ?: -1L
        val firstNewDay = if (boundary > 0) dayOf(boundary, zone).format(DATE_FORMAT) else null
        val today = history.lastDays(1).first()
        return history.lastDays(WINDOW_DAYS).mapNotNull { date ->
            if (firstNewDay != null && date < firstNewDay) return@mapNotNull null
            var record = history.get(address, date)
            if (
                firstNewDay != null &&
                date == firstNewDay &&
                record != null &&
                record.timestampMillis(zone) <= boundary
            ) {
                record = null
            }
            HistoryDayView(date, record, date == today)
        }
    }

    private fun cycleGroup(address: String?, cycle: SealedCycle): HistoryGroupView {
        val days = mutableListOf<HistoryDayView>()
        val first = dayOf(cycle.startTs, zone)
        var cursor = dayOf(cycle.endTs, zone)
        val today = history.lastDays(1).first()
        while (!cursor.isBefore(first)) {
            val date = cursor.format(DATE_FORMAT)
            val from = maxOf(startOfDay(cursor), cycle.startTs)
            val to = minOf(startOfDay(cursor.plusDays(1)) - 1, cycle.endTs)
            val point = samples.lastBetween(address, from, to)
            var count = samples.countBetween(address, from, to)
            var record: DayRecord? = point?.let {
                DayRecord(date, it.pct, formatTime(it.ts), count)
            }
            if (point == null) {
                val daily = history.get(address, date)
                val timestamp = daily?.timestampMillis(zone) ?: -1L
                if (daily != null && timestamp in from..to) {
                    record = daily
                    count = daily.count
                }
            }
            days += HistoryDayView(date, record, date == today)
            cursor = cursor.minusDays(1)
        }
        return HistoryGroupView(cycle, days)
    }

    /**
     * One point per observed day. Daily history wins because it survives sample truncation.
     * Missing calendar days remain missing; the chart must not interpolate them.
     */
    private fun chartPoints(address: String?): List<SamplePoint> {
        val byDay = TreeMap<String, SamplePoint>()
        samples.recent(address, WINDOW_DAYS).forEach { point ->
            val day = dayOf(point.ts, zone).format(DATE_FORMAT)
            val previous = byDay[day]
            if (previous == null || point.ts > previous.ts) byDay[day] = point
        }
        history.lastDays(WINDOW_DAYS).forEach { date ->
            val daily = history.get(address, date) ?: return@forEach
            val ts = daily.timestampMillis(zone)
            if (ts > 0) byDay[date] = SamplePoint(ts, daily.pct)
        }
        return byDay.values.toList()
    }

    private fun startOfDay(date: LocalDate): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun formatTime(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(TIME_FORMAT)

    companion object {
        const val WINDOW_DAYS = 30
        val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

        /** Splits at any gap of one or more full missing days. */
        fun trendSegments(points: List<SamplePoint>, zone: ZoneId = ZoneId.systemDefault()): List<List<SamplePoint>> {
            val result = mutableListOf<MutableList<SamplePoint>>()
            var current = mutableListOf<SamplePoint>()
            var previous: LocalDate? = null
            points.forEach { point ->
                val date = dayOf(point.ts, zone)
                if (previous == null || date.isAfter(previous.plusDays(1))) {
                    current = mutableListOf<SamplePoint>()
                    result += current
                }
                current += point
                previous = date
            }
            return result
        }
    }
}
