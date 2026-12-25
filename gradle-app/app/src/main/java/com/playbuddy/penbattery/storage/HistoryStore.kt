package com.playbuddy.penbattery.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * Daily history. On-disk format is a compatibility boundary for rollback and existing installs:
 * key="d:yyyy-MM-dd", value="pct|HH:mm:ss|count".
 */
class HistoryStore(
    context: Context,
    private val clock: Clock? = null,
    private val fixedZone: ZoneId? = clock?.zone,
) {
    internal val zone: ZoneId get() = fixedZone ?: ZoneId.systemDefault()
    private fun nowMillis() = clock?.millis() ?: System.currentTimeMillis()
    private val appContext = context.applicationContext

    fun prefs(address: String?): SharedPreferences =
        appContext.getSharedPreferences(PREFS + penStorageSuffix(address), Context.MODE_PRIVATE)

    fun record(address: String?, pct: Int) = recordAt(address, pct, nowMillis())

    fun recordAt(address: String?, pct: Int, receivedAt: Long, receivedZone: ZoneId = zone): Int {
        if (pct !in 0..100) return 0
        val time = Instant.ofEpochMilli(receivedAt).atZone(receivedZone)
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
        return previousCount + 1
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
        val today = dayOf(nowMillis(), zone)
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

    companion object {
        const val PREFS = "pen_battery_history"
    }
}
