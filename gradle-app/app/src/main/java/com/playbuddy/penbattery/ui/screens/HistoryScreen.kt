package com.playbuddy.penbattery.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.domain.HistoryAssembler
import com.playbuddy.penbattery.domain.HistoryDayView
import com.playbuddy.penbattery.domain.HistoryGroupView
import com.playbuddy.penbattery.domain.HistorySnapshot
import com.playbuddy.penbattery.storage.Cycle
import com.playbuddy.penbattery.storage.DATE_FORMAT
import com.playbuddy.penbattery.storage.DayRecord
import com.playbuddy.penbattery.ui.HistoryTarget
import com.playbuddy.penbattery.ui.PenBatteryUiState
import com.playbuddy.penbattery.ui.components.PageHeader
import com.playbuddy.penbattery.ui.components.PenPanel
import com.playbuddy.penbattery.ui.components.SectionTitle
import com.playbuddy.penbattery.ui.components.TrendChart
import com.playbuddy.penbattery.ui.theme.LocalPenBatteryPalette
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private enum class HistoryDialog { StartCycle, EndCycle, ClearHistory }

@Composable
fun HistoryScreen(
    state: PenBatteryUiState,
    onToggleLegacy: () -> Unit,
    onBrowseHistory: (String) -> Unit,
    onToggleCycle: (Int) -> Unit,
    onStartCycle: (HistoryTarget) -> Unit,
    onEndCycle: (HistoryTarget) -> Unit,
    onClearHistory: (HistoryTarget) -> Unit,
    onExport: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPenBatteryPalette.current
    val snapshot = state.history
    var pending by remember(state.historyRevision, snapshot?.displayAddress) {
        mutableStateOf<Pair<HistoryDialog, HistoryTarget>?>(null)
    }

    if (snapshot == null) {
        Box(
            modifier = modifier.fillMaxSize().background(palette.canvas),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }
    val target = state.historyTarget ?: return
    val scopeLabel = when {
        snapshot.showLegacy -> stringResource(R.string.history_legacy)
        target.address == null -> stringResource(R.string.status_no_target)
        target.address != state.connection.targetAddress -> target.address
        else -> listOf(state.connection.targetName, target.address.takeLast(8))
            .filter { it.isNotBlank() }.joinToString(" · ")
    }
    val hasScope = target.address != null || snapshot.showLegacy

    LazyColumn(
        modifier = modifier.fillMaxSize().background(palette.canvas),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item(key = "header") {
            PageHeader(
                title = stringResource(R.string.nav_history),
                subtitle = scopeLabel,
            )
        }
        if (state.savedPens.any { it != snapshot.activeAddress }) {
            item(key = "saved-pens") {
                var expanded by remember { mutableStateOf(false) }
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.history_saved_pens)) }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        state.savedPens.forEach { address ->
                            DropdownMenuItem(
                                text = { Text(address) },
                                onClick = {
                                    expanded = false
                                    onBrowseHistory(address)
                                },
                            )
                        }
                    }
                }
            }
        }
        if (snapshot.canToggleLegacy) {
            item(key = "scope") {
                TextButton(
                    onClick = onToggleLegacy,
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    Text(
                        stringResource(
                            if (snapshot.showLegacy) R.string.history_show_pen else R.string.history_show_legacy,
                        ),
                    )
                }
            }
        }
        item(key = "overview") {
            OverviewSection(
                snapshot = snapshot,
                editable = state.connection.supported && target.address != null &&
                    target.address == state.connection.targetAddress,
                onDialog = { pending = it to target },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        item(key = "trend") {
            TrendSection(
                snapshot = snapshot,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        item(key = "detail_title") {
            SectionTitle(
                text = stringResource(R.string.section_detail),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        item(key = "table_head") {
            TableHeader(Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        }
        items(
            items = snapshot.recentDays,
            key = { "recent-${it.date}" },
        ) { day ->
            DayRow(
                day = day,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 2.dp),
            )
        }
        items(
            items = snapshot.groups,
            key = { "cycle-${it.cycle.index}" },
        ) { group ->
            CycleGroup(
                group = group,
                expanded = group.cycle.index in state.openCycles,
                onToggle = { onToggleCycle(group.cycle.index) },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        item(key = "actions") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = { onExport(snapshot.displayAddress) },
                    enabled = hasScope,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.btn_export)) }
                OutlinedButton(
                    onClick = { pending = HistoryDialog.ClearHistory to target },
                    enabled = hasScope,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.btn_clear)) }
            }
        }
    }

    val (dialog, original) = pending ?: return
    if (dialog != HistoryDialog.ClearHistory && original.cycle != target.cycle) {
        LaunchedEffect(original) { pending = null }
        return
    }
    when (dialog) {
        HistoryDialog.StartCycle -> ConfirmDialog(
            title = R.string.dlg_start_title,
            body = R.string.dlg_start_body,
            confirm = R.string.dlg_start_ok,
            scopeLabel = scopeLabel,
            onConfirm = { onStartCycle(original) },
            onDismiss = { pending = null },
        )
        HistoryDialog.EndCycle -> ConfirmDialog(
            title = R.string.dlg_end_title,
            body = R.string.dlg_end_body,
            confirm = R.string.dlg_end_ok,
            scopeLabel = scopeLabel,
            onConfirm = { onEndCycle(original) },
            onDismiss = { pending = null },
        )
        HistoryDialog.ClearHistory -> ConfirmDialog(
            title = R.string.dlg_clear_title,
            body = R.string.dlg_clear_body,
            confirm = R.string.dlg_clear_ok,
            scopeLabel = scopeLabel,
            onConfirm = { onClearHistory(original) },
            onDismiss = { pending = null },
        )
    }
}

@Composable
private fun OverviewSection(
    snapshot: HistorySnapshot,
    editable: Boolean,
    onDialog: (HistoryDialog) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cycle = snapshot.cycle
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(cycle.startTs, cycle.endTs) {
        now = System.currentTimeMillis()
        while (cycle.startTs > 0 && cycle.endTs <= 0) {
            delay(1_000L - (System.currentTimeMillis() % 1_000L))
            now = System.currentTimeMillis()
        }
    }

    PenPanel(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.section_overview),
                style = MaterialTheme.typography.titleMedium,
            )
            RuntimeValue(cycle, now)
            RuntimeHint(
                cycle = cycle,
                editable = editable,
                onStart = { onDialog(HistoryDialog.StartCycle) },
                onEnd = { onDialog(HistoryDialog.EndCycle) },
            )
        }
    }
}

@Composable
private fun RuntimeValue(cycle: Cycle, now: Long) {
    when {
        cycle.startTs <= 0 -> Text(
            text = stringResource(R.string.runtime_none),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> {
            val done = cycle.endTs > 0
            val elapsed = (if (done) cycle.endTs else now) - cycle.startTs
            Column {
                Text(
                    text = stringResource(if (done) R.string.runtime_done else R.string.runtime_running),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = durationText(elapsed),
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun RuntimeHint(
    cycle: Cycle,
    editable: Boolean,
    onStart: () -> Unit,
    onEnd: () -> Unit,
) {
    when {
        cycle.startTs <= 0 -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.runtime_hint_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (editable) TextButton(onClick = onStart) { Text(stringResource(R.string.link_start_cycle)) }
        }
        cycle.endTs > 0 -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val format = rememberTimestampFormat()
            val hint = stringResource(
                if (cycle.manual) R.string.runtime_hint_done_manual else R.string.runtime_hint_done,
                format(cycle.startTs),
                format(cycle.endTs),
            )
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (editable) TextButton(onClick = onStart) { Text(stringResource(R.string.link_start_cycle)) }
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val format = rememberTimestampFormat()
            Text(
                stringResource(R.string.runtime_hint_running, format(cycle.startTs)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (editable) TextButton(onClick = onEnd) { Text(stringResource(R.string.link_end_cycle)) }
        }
    }
}

@Composable
private fun TrendSection(
    snapshot: HistorySnapshot,
    modifier: Modifier = Modifier,
) {
    val summary = buildString {
        append(
            stringResource(
                R.string.overview_summary,
                snapshot.windowDays,
                snapshot.points.size,
            ),
        )
        if (snapshot.displayAddress == null && snapshot.showLegacy) {
            append('\n')
            append(stringResource(R.string.history_legacy))
        }
        append('\n')
        append(stringResource(R.string.overview_sampling_note))
    }
    PenPanel(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp)) {
            Text(
                text = stringResource(R.string.section_trend),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            TrendChart(
                points = snapshot.points,
                sealedCycles = snapshot.sealed,
                currentCycleStart = snapshot.cycle.startTs,
                description = summary,
                modifier = Modifier.padding(top = 10.dp),
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun TableHeader(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val stacked = maxWidth < 360.dp || LocalDensity.current.fontScale > 1.4f
        if (!stacked) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                HeaderCell(stringResource(R.string.col_date), Modifier.weight(1.35f))
                HeaderCell(stringResource(R.string.col_level), Modifier.weight(0.75f))
                HeaderCell(stringResource(R.string.col_last), Modifier.weight(1.0f))
                HeaderCell(stringResource(R.string.col_count), Modifier.weight(0.8f), TextAlign.End)
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        modifier = modifier,
    )
}

@Composable
private fun DayRow(day: HistoryDayView, modifier: Modifier = Modifier) {
    val record = day.record
    val countText = when {
        record == null -> ""
        record.countExact -> "× " + record.count
        else -> stringResource(R.string.history_samples, record.count)
    }
    val low = record != null && record.pct <= 10
    val palette = LocalPenBatteryPalette.current
    Surface(
        color = if (low) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.34f) else palette.panel,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            val stacked = maxWidth < 330.dp || LocalDensity.current.fontScale > 1.4f
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(formatDate(day), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        DayValue(record?.let { "${it.pct}%" } ?: "—", record?.pct)
                        Text(
                            record?.time ?: stringResource(R.string.no_record),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (record != null) {
                            Text(
                                countText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        formatDate(day),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (day.isToday) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1.35f),
                    )
                    DayValue(record?.let { "${it.pct}%" } ?: "—", record?.pct, Modifier.weight(0.75f))
                    Text(
                        record?.time ?: stringResource(R.string.no_record),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        countText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.8f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayValue(text: String, pct: Int?, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        fontWeight = FontWeight.SemiBold,
        color = when {
            pct == null -> MaterialTheme.colorScheme.outline
            pct <= 20 -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        },
        modifier = modifier,
    )
}

@Composable
private fun CycleGroup(
    group: HistoryGroupView,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPenBatteryPalette.current
    val format = rememberTimestampFormat()
    val toggleDescription = stringResource(R.string.cycle_toggle)
    val stateLabel = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    PenPanel(modifier = modifier.fillMaxWidth().animateContentSize()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp)
                    .clickable(onClick = onToggle)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = toggleDescription
                        stateDescription = stateLabel
                    }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.cycle_sealed, group.number),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(
                            if (group.cycle.manual) R.string.cycle_range_manual else R.string.cycle_range,
                            format(group.cycle.startTs),
                            format(group.cycle.endTs),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Chevron(expanded)
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    HorizontalDivider(color = palette.divider)
                    group.days.forEach { day ->
                        DayRow(day, Modifier.padding(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Chevron(expanded: Boolean) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        modifier = Modifier
            .size(24.dp)
            .rotate(if (expanded) 180f else 0f),
    ) {
        val stroke = 2.dp.toPx()
        drawLine(color, Offset(size.width * 0.25f, size.height * 0.4f), Offset(size.width * 0.5f, size.height * 0.65f), stroke, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.5f, size.height * 0.65f), Offset(size.width * 0.75f, size.height * 0.4f), stroke, StrokeCap.Round)
    }
}

@Composable
private fun ConfirmDialog(
    title: Int,
    body: Int,
    confirm: Int,
    scopeLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(scopeLabel + "\n" + stringResource(body)) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dlg_cancel)) } },
        confirmButton = {
            Button(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(stringResource(confirm)) }
        },
    )
}

@Composable
private fun formatDate(day: HistoryDayView): String {
    val date = runCatching { LocalDate.parse(day.date, DATE_FORMAT) }.getOrNull()
    val weekdays = stringArrayResource(R.array.weekdays_short)
    val weekday = date?.let { weekdays.getOrNull(it.dayOfWeek.value - 1) }.orEmpty()
    return day.date.takeLast(5) + "  " + weekday
}

@Composable
private fun rememberTimestampFormat(): (Long) -> String {
    val zone = remember { ZoneId.systemDefault() }
    val formatter = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm") }
    return remember(zone, formatter) {
        { millis -> Instant.ofEpochMilli(millis).atZone(zone).format(formatter) }
    }
}

@Composable
private fun durationText(ms: Long): String {
    val minutes = (ms.coerceAtLeast(0) / 60_000L)
    val days = minutes / 1440
    val hours = (minutes % 1440) / 60
    val mins = minutes % 60
    return when {
        days > 0 -> stringResource(R.string.dur_dhm, days, hours, mins)
        hours > 0 -> stringResource(R.string.dur_hm, hours, mins)
        else -> stringResource(R.string.dur_m, mins)
    }
}
