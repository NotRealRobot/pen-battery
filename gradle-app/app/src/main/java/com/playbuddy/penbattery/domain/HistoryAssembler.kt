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
    val number: Int,
    val days: List<HistoryDayView>,
)

sealed interface HistoryDetail {
    val key: String

    data class Day(val day: HistoryDayView) : HistoryDetail {
        override val key: String = "day-${day.date}"
    }

    data class Cycle(val group: HistoryGroupView) : HistoryDetail {
        override val key: String = "cycle-${group.cycle.index}"
    }
}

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
    val details: List<HistoryDetail>,
    val windowDays: Int,
)

data class HistoryExport(val csv: String, val rows: Int)

/** 只读取已准备好的历史。图表、导出和分组共用同一套日记录选择规则。 */
class HistoryAssembler(
    private val history: HistoryStore,
    private val samples: SampleStore,
    private val fixedZone: ZoneId? = null,
) {
    private val zone: ZoneId get() = fixedZone ?: history.zone

    fun snapshot(
        activeAddress: String?,
        requestedLegacy: Boolean,
        expanded: Set<Int> = emptySet(),
    ): HistorySnapshot {
        val window = history.lastDays(WINDOW_DAYS)
        val today = window.first()
        val hasLegacy = samples.hasLegacyData()
        val showLegacy = hasLegacy && (activeAddress == null || requestedLegacy)
        val address = if (showLegacy) null else activeAddress
        val sealed = samples.sealed(address)
            .filter { dayOf(it.endTs, zone).format(DATE_FORMAT) <= today }
            .sortedBy { it.startTs }
        val days = loadDays(address, today)
        val points = window.asReversed().mapNotNull { date ->
            val record = days[date]?.summary ?: return@mapNotNull null
            val ts = record.timestampMillis(zone)
            if (ts > 0) SamplePoint(ts, record.pct) else null
        }
        val groups = sealed.mapIndexed { index, cycle ->
            val rows = if (cycle.index in expanded) cycleDays(cycle, days, today) else emptyList()
            HistoryGroupView(cycle, index + 1, rows)
        }.asReversed()
        val recentDays = ungroupedDays(days, sealed, window)
        return HistorySnapshot(
            displayAddress = address,
            activeAddress = activeAddress,
            showLegacy = showLegacy,
            canToggleLegacy = activeAddress != null && hasLegacy,
            points = points,
            sealed = sealed,
            cycle = samples.cycle(address),
            recentDays = recentDays,
            groups = groups,
            details = detailItems(recentDays, groups),
            windowDays = WINDOW_DAYS,
        )
    }

    fun export(address: String?, header: String): HistoryExport {
        val today = history.lastDays(1).first()
        val records = loadDays(address, today).values.map { it.summary }
        val csv = buildString {
            append('\uFEFF').append(header).append("\r\n")
            for (day in records) {
                append(day.date).append(',').append(day.pct).append(',').append(day.time).append(',')
                // 去重后无法推出实际读取次数，保持四列，未知值留空。
                if (day.countExact) append(day.count)
                append("\r\n")
            }
        }
        return HistoryExport(csv, records.size)
    }

    private data class Day(val summary: DayRecord, val points: List<SamplePoint>)

    private fun sampled(date: String, points: List<SamplePoint>): DayRecord? {
        val last = points.lastOrNull() ?: return null
        val time = Instant.ofEpochMilli(last.ts).atZone(zone).format(TIME_FORMAT)
        return DayRecord(date, last.pct, time, points.size, countExact = false)
    }

    private fun loadDays(address: String?, today: String): Map<String, Day> {
        val daily = history.dailyRecords(address)
            .filter { it.date <= today }
            .associateBy { it.date }
        // 一次有上限的查询，代替每个周期每天两次开库。日表可覆盖已裁剪的旧日期。
        val localZone = zone
        val points = samples.points(address).groupBy { dayOf(it.ts, localZone).format(DATE_FORMAT) }
        val days = sortedMapOf<String, Day>()
        for (date in daily.keys + points.keys) {
            if (date > today) continue
            val retained = points[date].orEmpty()
            val row = daily[date]
            val latest = retained.lastOrNull()
            val summary = when {
                row == null -> sampled(date, retained)
                latest == null || row.timestampMillis(zone) + 999 >= latest.ts -> row
                else -> sampled(date, retained)
            }
            if (summary != null) days[date] = Day(summary, retained)
        }
        return days
    }

    private fun portion(date: String, day: Day, includes: (Long) -> Boolean): DayRecord? {
        val matching = day.points.filter { includes(it.ts) }
        val ts = day.summary.timestampMillis(zone)
        // 日表只精确到秒，用同一秒的原始采样判断它位于边界的哪一侧。
        val event = day.points.lastOrNull()?.ts?.takeIf { it in ts..(ts + 999) } ?: ts
        return when {
            !includes(event) -> sampled(date, matching)
            matching.size == day.points.size -> day.summary
            else -> day.summary.copy(count = matching.size.coerceAtLeast(1), countExact = false)
        }
    }

    private fun ungroupedDays(
        days: Map<String, Day>,
        sealed: List<SealedCycle>,
        window: List<String>,
    ): List<HistoryDayView> {
        // 老库可能已有相交区间，使用按起点排序的最大终点，不能简单地截掉最后一轮以前的日期。
        var end = -1L
        val ranges = TreeMap<Long, Long>()
        for (cycle in sealed) {
            end = maxOf(end, cycle.endTs)
            ranges[cycle.startTs] = end
        }
        fun covered(ts: Long): Boolean = (ranges.floorEntry(ts)?.value ?: -1L) >= ts
        val today = window.first()
        val boundary = if (end > 0) dayOf(end, zone).format(DATE_FORMAT) else null
        val rows = sortedMapOf<String, HistoryDayView>(reverseOrder())
        for (date in window) {
            if (boundary == null || date > boundary) rows[date] = HistoryDayView(date, null, date == today)
        }
        for ((date, day) in days) {
            if (date > today) continue
            val record = portion(date, day) { !covered(it) }
            if (record != null) rows[date] = HistoryDayView(date, record, date == today)
        }
        return rows.values.toList()
    }

    private fun detailItems(
        recentDays: List<HistoryDayView>,
        groups: List<HistoryGroupView>,
    ): List<HistoryDetail> {
        data class Entry(
            val timestamp: Long,
            val date: String,
            val cycleFirst: Boolean,
            val detail: HistoryDetail,
        )

        val entries = buildList {
            recentDays.forEach { day ->
                add(
                    Entry(
                        timestamp = day.record?.timestampMillis(zone) ?: startOfDayMillis(day.date),
                        date = day.date,
                        cycleFirst = false,
                        detail = HistoryDetail.Day(day),
                    ),
                )
            }
            groups.forEach { group ->
                add(
                    Entry(
                        timestamp = group.cycle.endTs,
                        date = dayOf(group.cycle.endTs, zone).format(DATE_FORMAT),
                        cycleFirst = true,
                        detail = HistoryDetail.Cycle(group),
                    ),
                )
            }
        }
        return entries.sortedWith(
            compareByDescending<Entry> { it.timestamp }
                .thenByDescending { it.date }
                .thenByDescending { it.cycleFirst },
        ).map { it.detail }
    }

    private fun startOfDayMillis(date: String): Long =
        runCatching {
            LocalDate.parse(date, DATE_FORMAT).atStartOfDay(zone).toInstant().toEpochMilli()
        }.getOrDefault(Long.MIN_VALUE)

    private fun cycleDays(cycle: SealedCycle, days: Map<String, Day>, today: String): List<HistoryDayView> {
        val first = dayOf(cycle.startTs, zone)
        var cursor = dayOf(cycle.endTs, zone)
        val interval = cycle.startTs..cycle.endTs
        return buildList {
            while (!cursor.isBefore(first)) {
                val date = cursor.format(DATE_FORMAT)
                val record = days[date]?.let { day -> portion(date, day) { it in interval } }
                add(HistoryDayView(date, record, date == today))
                cursor = cursor.minusDays(1)
            }
        }
    }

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
