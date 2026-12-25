package com.playbuddy.penbattery.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Daily history. On-disk format is a compatibility boundary for rollback and existing installs:
 * key="d:yyyy-MM-dd", value="pct|HH:mm:ss|count".
 */
class HistoryStore(
    context: Context,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val zone: ZoneId = clock.zone,
) {
    private val appContext = context.applicationContext

    fun prefs(address: String?): SharedPreferences =
        appContext.getSharedPreferences(PREFS + penStorageSuffix(address), Context.MODE_PRIVATE)

    fun record(address: String?, pct: Int) = recordAt(address, pct, clock.millis())

    fun recordAt(address: String?, pct: Int, receivedAt: Long) {
        if (pct !in 0..100) return
        val time = Instant.ofEpochMilli(receivedAt).atZone(zone)
        val key = "d:" + time.format(DATE_FORMAT)
        val prefs = prefs(address)
        val previousCount = prefs.getString(key, null)
            ?.split('|')
            ?.getOrNull(2)
            ?.toIntOrNull()
            ?: 0
        prefs.edit {
            putString(key, "$pct|${time.format(TIME_FORMAT)}|${previousCount + 1}")
        }
    }

    fun get(address: String?, date: String): DayRecord? {
        return parse(date, prefs(address).getString("d:$date", null))
    }

    private fun parse(date: String, value: String?): DayRecord? {
        val parts = value?.split('|') ?: return null
        val pct = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..100 } ?: return null
        val time = parts.getOrNull(1).orEmpty()
        val count = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it >= 1 } ?: 1
        return DayRecord(date, pct, time, count)
    }

    fun countDays(address: String?): Int = prefs(address).all.keys.count { it.startsWith("d:") }

    fun clear(address: String?) {
        prefs(address).edit { clear() }
    }

    fun lastDays(count: Int): List<String> {
        val today = LocalDate.now(clock)
        return List(count) { offset -> today.minusDays(offset.toLong()).format(DATE_FORMAT) }
    }

    fun allDates(address: String?): List<String> =
        prefs(address).all.keys
            .asSequence()
            .filter { it.startsWith("d:") }
            .map { it.removePrefix("d:") }
            .sorted()
            .toList()

    fun dailyRecords(address: String?): List<DayRecord> =
        prefs(address).all.mapNotNull { (key, value) ->
            if (key.startsWith("d:")) parse(key.removePrefix("d:"), value as? String) else null
        }.sortedBy { it.date }

    fun fullTimes(address: String?): List<Long> =
        dailyRecords(address).filter { it.pct == 100 }.map { it.timestampMillis(zone) }.filter { it > 0 }

    fun lastFullBefore(address: String?, beforeMs: Long): Long =
        fullTimes(address).lastOrNull { it < beforeMs } ?: -1L

    fun csv(address: String?, header: String): String = buildString {
        append('\uFEFF')
        append(header).append("\r\n")
        allDates(address).forEach { date ->
            val day = get(address, date) ?: return@forEach
            append(day.date).append(',')
                .append(day.pct).append(',')
                .append(day.time).append(',')
                .append(day.count).append("\r\n")
        }
    }

    companion object {
        const val PREFS = "pen_battery_history"
    }
}
