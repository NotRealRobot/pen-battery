package com.playbuddy.penbattery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.ui.ConnectionUiState
import com.playbuddy.penbattery.ui.PenBatteryUiState
import com.playbuddy.penbattery.ui.components.BatteryGauge
import com.playbuddy.penbattery.ui.components.DisabledPanel
import com.playbuddy.penbattery.ui.components.DisabledIf
import com.playbuddy.penbattery.ui.components.PageHeader
import com.playbuddy.penbattery.ui.components.PenPanel
import com.playbuddy.penbattery.ui.components.StatPanel
import com.playbuddy.penbattery.ui.components.energyColor
import com.playbuddy.penbattery.ui.theme.LocalPenBatteryPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatteryScreen(
    state: PenBatteryUiState,
    onRefresh: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onRequestPermission: () -> Unit,
    onChooseDevice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val connection = state.connection
    val palette = LocalPenBatteryPalette.current
    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .verticalScroll(rememberScrollState()),
        ) {
            PageHeader(
                title = stringResource(R.string.nav_battery),
                subtitle = connection.targetName.takeIf { it.isNotBlank() },
            )

            Column(
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BatteryHero(
                    connection = connection,
                    onEnableBluetooth = onEnableBluetooth,
                    onRequestPermission = onRequestPermission,
                    onChooseDevice = onChooseDevice,
                )
                StatsRow(state)
                Text(
                    text = stringResource(R.string.foot_source),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun BatteryHero(
    connection: ConnectionUiState,
    onEnableBluetooth: () -> Unit,
    onRequestPermission: () -> Unit,
    onChooseDevice: () -> Unit,
) {
    val palette = LocalPenBatteryPalette.current
    val energy = energyColor(connection.pct.coerceAtLeast(0), palette.energy)
    val dosage = if (connection.pct in 0..100) 0.10f + 0.10f * (1f - connection.pct / 100f) else 0f
    val heroColor = if (connection.pct in 0..100) lerp(palette.heroBase, energy, dosage) else palette.heroBase
    val heroShape = RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp, bottomStart = 40.dp, bottomEnd = 14.dp)
    val status = statusText(connection)
    val ready = connection.connected && connection.pct >= 0 && connection.statusRes == R.string.gatt_ready

    DisabledIf(
        enabled = connection.shouldMask,
        label = stringResource(R.string.disabled_level),
        actionLabel = stringResource(R.string.link_switch_device),
        onAction = onChooseDevice,
        modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
        shape = heroShape,
    ) {
        Surface(
            shape = heroShape,
            color = heroColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (ready) palette.positive else MaterialTheme.colorScheme.outline),
                    )
                    Text(
                        text = connection.targetName.ifBlank { stringResource(R.string.value_not_selected) },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (ready) {
                        Text(
                            text = stringResource(R.string.gatt_ready),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.positive,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                BatteryHeroBody(
                    connection = connection,
                    status = status,
                    energy = energy,
                    onEnableBluetooth = onEnableBluetooth,
                    onRequestPermission = onRequestPermission,
                    onChooseDevice = onChooseDevice,
                )
            }
        }
    }
}

@Composable
private fun BatteryHeroBody(
    connection: ConnectionUiState,
    status: String,
    energy: Color,
    onEnableBluetooth: () -> Unit,
    onRequestPermission: () -> Unit,
    onChooseDevice: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 430.dp || LocalDensity.current.fontScale > 1.4f
        if (stacked) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GaugeWithValue(connection.pct, energy, size = 210.dp)
                ConnectionInfo(
                    connection,
                    status,
                    onEnableBluetooth,
                    onRequestPermission,
                    onChooseDevice,
                    horizontal = Alignment.CenterHorizontally,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                GaugeWithValue(connection.pct, energy, size = 214.dp)
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    ConnectionInfo(
                        connection,
                        status,
                        onEnableBluetooth,
                        onRequestPermission,
                        onChooseDevice,
                        horizontal = Alignment.CenterHorizontally,
                    )
                }
            }
        }
    }
}

@Composable
private fun GaugeWithValue(
    percentage: Int,
    energy: Color,
    size: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        BatteryGauge(
            percentage = percentage,
            modifier = Modifier.fillMaxSize(),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (percentage in 0..100) "$percentage%" else "--",
                style = MaterialTheme.typography.displayMedium,
                color = if (percentage in 0..20) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.chip_level),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ConnectionInfo(
    connection: ConnectionUiState,
    status: String,
    onEnableBluetooth: () -> Unit,
    onRequestPermission: () -> Unit,
    onChooseDevice: () -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Alignment.Horizontal = Alignment.Start,
) {
    val updated = buildString {
        if (connection.lastUpdate.isNotBlank()) {
            append(stringResource(R.string.last_update))
            append(' ')
            append(connection.lastUpdate)
        }
        connection.sourceRes?.let { sourceRes ->
            if (isNotEmpty()) append(" · ")
            append(stringResource(sourceRes))
        }
    }
    Column(
        modifier = modifier,
        horizontalAlignment = horizontal,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = status,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ConnectionAction(connection, onEnableBluetooth, onRequestPermission, onChooseDevice)
        if (updated.isNotBlank()) {
            Text(
                text = updated,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ConnectionAction(
    connection: ConnectionUiState,
    onEnableBluetooth: () -> Unit,
    onRequestPermission: () -> Unit,
    onChooseDevice: () -> Unit,
) {
    when {
        !connection.hasPermission -> FilledTonalButton(onClick = onRequestPermission) {
            Text(stringResource(R.string.msg_need_perm))
        }
        !connection.bluetoothOn -> FilledTonalButton(onClick = onEnableBluetooth) {
            Text(stringResource(R.string.link_bt_on))
        }
        !connection.hasTarget || !connection.supported -> TextButton(onClick = onChooseDevice) {
            Text(stringResource(R.string.link_switch_device))
        }
    }
}

@Composable
private fun StatsRow(state: PenBatteryUiState) {
    val connection = state.connection
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val stack = maxWidth < 360.dp || LocalDensity.current.fontScale > 1.4f
        DisabledIf(
            enabled = connection.shouldMask,
            label = stringResource(R.string.disabled_stats),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (stack) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatPanel(
                        label = stringResource(R.string.today_reads),
                        value = connection.todayReads.toString(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    StatPanel(
                        label = stringResource(R.string.recorded_days),
                        value = connection.recordedDays.toString(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatPanel(
                        label = stringResource(R.string.today_reads),
                        value = connection.todayReads.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    StatPanel(
                        label = stringResource(R.string.recorded_days),
                        value = connection.recordedDays.toString(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun statusText(connection: ConnectionUiState): String {
    val base = connection.statusRes?.let { stringResource(it, *connection.statusArgs.toTypedArray()) }
        ?: stringResource(R.string.status_idle)
    return when {
        !connection.hasPermission -> stringResource(R.string.gatt_no_perm)
        !connection.bluetoothOn -> stringResource(R.string.status_bt_off)
        !connection.hasTarget -> stringResource(R.string.status_no_target)
        !connection.connected && connection.statusRes == R.string.gatt_disconnected -> stringResource(R.string.status_sleeping)
        !connection.connected && connection.statusRes == R.string.status_idle -> stringResource(R.string.status_not_connected)
        else -> base
    }
}
