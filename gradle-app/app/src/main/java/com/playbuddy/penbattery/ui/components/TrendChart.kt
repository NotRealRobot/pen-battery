package com.playbuddy.penbattery.ui.components

import android.graphics.Paint
import android.graphics.DashPathEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.domain.HistoryAssembler
import com.playbuddy.penbattery.storage.DATE_FORMAT
import com.playbuddy.penbattery.storage.SamplePoint
import com.playbuddy.penbattery.storage.SealedCycle
import com.playbuddy.penbattery.storage.dayOf
import com.playbuddy.penbattery.ui.theme.LocalPenBatteryPalette
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun TrendChart(
    points: List<SamplePoint>,
    sealedCycles: List<SealedCycle>,
    currentCycleStart: Long,
    description: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPenBatteryPalette.current
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val panel = palette.panel
    val density = LocalDensity.current
    val labelPx = with(density) { 11.sp.toPx() }
    val linePx = with(density) { 2.4.dp.toPx() }
    val pointRadius = with(density) { 3.2.dp.toPx() }
    val zone = ZoneId.systemDefault()
    val emptyLabel = stringResource(R.string.no_record)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(238.dp)
            .semantics { contentDescription = description },
    ) {
        val left = 8.dp.toPx()
        val right = 42.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = 32.dp.toPx()
        val plotWidth = (size.width - left - right).coerceAtLeast(1f)
        val plotHeight = (size.height - top - bottom).coerceAtLeast(1f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = variant.toArgb()
            textSize = labelPx
            textAlign = Paint.Align.LEFT
        }

        repeat(5) { index ->
            val value = index * 25
            val y = top + plotHeight * (1f - value / 100f)
            drawLine(
                color = grid.copy(alpha = if (index == 0) 0.75f else 0.45f),
                start = Offset(left, y),
                end = Offset(left + plotWidth, y),
                strokeWidth = 1.dp.toPx(),
            )
            drawContext.canvas.nativeCanvas.drawText(
                "$value%",
                left + plotWidth + 7.dp.toPx(),
                y + labelPx * 0.35f,
                paint,
            )
        }

        if (points.isEmpty()) {
            paint.textAlign = Paint.Align.CENTER
            drawContext.canvas.nativeCanvas.drawText(
                emptyLabel,
                left + plotWidth / 2,
                top + plotHeight / 2,
                paint,
            )
            return@Canvas
        }

        val day0 = dayOf(points.first().ts, zone)
        val lastTs = points.last().ts
        val maxDayX = maxOf(1f, chartX(day0, lastTs, zone))
        fun xFor(time: Long): Float = left + chartX(day0, time, zone) / maxDayX * plotWidth
        fun yFor(pct: Int): Float = top + plotHeight * (1f - pct.coerceIn(0, 100) / 100f)

        val boundaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.chart.copy(alpha = 0.55f).toArgb()
            strokeWidth = 1.5.dp.toPx()
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(9.dp.toPx(), 6.dp.toPx()), 0f)
        }
        val boundaries = buildList {
            sealedCycles.forEach {
                add(it.startTs)
                add(it.endTs)
            }
            if (currentCycleStart > 0) add(currentCycleStart)
        }
        boundaries.forEach { boundary ->
            val x = xFor(boundary)
            if (x in left..(left + plotWidth)) {
                drawContext.canvas.nativeCanvas.drawLine(x, top, x, top + plotHeight, boundaryPaint)
            }
        }

        HistoryAssembler.trendSegments(points, zone).forEach { segment ->
            val line = Path()
            segment.forEachIndexed { index, point ->
                val x = xFor(point.ts)
                val y = yFor(point.pct)
                if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            if (segment.size > 1) {
                val fill = Path().apply {
                    addPath(line)
                    lineTo(xFor(segment.last().ts), top + plotHeight)
                    lineTo(xFor(segment.first().ts), top + plotHeight)
                    close()
                }
                drawPath(fill, palette.chartFill)
            }
            drawPath(
                path = line,
                color = palette.chart,
                style = Stroke(width = linePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            segment.forEach { point ->
                drawCircle(
                    color = panel,
                    radius = pointRadius + 1.8.dp.toPx(),
                    center = Offset(xFor(point.ts), yFor(point.pct)),
                )
                drawCircle(
                    color = palette.chart,
                    radius = pointRadius,
                    center = Offset(xFor(point.ts), yFor(point.pct)),
                )
            }
        }

        paint.textAlign = Paint.Align.LEFT
        drawContext.canvas.nativeCanvas.drawText(
            day0.format(HistoryAssembler.SHORT_DATE),
            left,
            size.height - 6.dp.toPx(),
            paint,
        )
        paint.textAlign = Paint.Align.RIGHT
        drawContext.canvas.nativeCanvas.drawText(
            dayOf(lastTs, zone).format(HistoryAssembler.SHORT_DATE),
            left + plotWidth,
            size.height - 6.dp.toPx(),
            paint,
        )
    }
}

private fun chartX(first: LocalDate, time: Long, zone: ZoneId): Float {
    val date = dayOf(time, zone)
    val midnight = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayLength = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - midnight
    return (date.toEpochDay() - first.toEpochDay()).toFloat() + (time - midnight) / dayLength.toFloat()
}
