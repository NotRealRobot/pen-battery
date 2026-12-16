package com.playbuddy.penbattery.ui.screens

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.ui.AboutStats
import com.playbuddy.penbattery.ui.ConnectionUiState
import com.playbuddy.penbattery.ui.PenBatteryUiState
import com.playbuddy.penbattery.ui.components.DisabledPanel
import com.playbuddy.penbattery.ui.components.DisabledIf
import com.playbuddy.penbattery.ui.components.PageHeader
import com.playbuddy.penbattery.ui.components.PenPanel
import com.playbuddy.penbattery.ui.theme.LocalPenBatteryPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PackageVersion(val version: String, val installed: String)

@Composable
fun AboutScreen(
    state: PenBatteryUiState,
    onSwitchDevice: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val palette = LocalPenBatteryPalette.current
    val packageVersion = remember(context, configuration) { readPackageVersion(context) }
    val connection = state.connection

    LazyColumn(
        modifier = modifier.fillMaxSize().background(palette.canvas),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            PageHeader(
                title = stringResource(R.string.nav_about),
                subtitle = stringResource(R.string.app_name),
            )
        }
        item(key = "app") {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_brand_mark),
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = stringResource(R.string.foot_source),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                InfoPanel(title = stringResource(R.string.section_app)) {
                    InfoRow(stringResource(R.string.spec_version), packageVersion.version)
                    InfoDivider()
                    InfoRow(stringResource(R.string.spec_installed), packageVersion.installed)
                }
                OutlinedButton(
                    onClick = onCopyDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.btn_copy_diag)) }
            }
        }
        item(key = "device") {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                InfoPanel(title = stringResource(R.string.section_device)) {
                    InfoRow(
                        stringResource(R.string.spec_device),
                        connection.targetName.ifBlank { stringResource(R.string.value_not_selected) },
                    )
                    InfoDivider()
                    InfoRow(
                        stringResource(R.string.spec_mac),
                        connection.targetAddress ?: stringResource(R.string.value_not_selected),
                    )
                    if (connection.targetName.uppercase(Locale.ROOT).contains("PN7522")) {
                        InfoDivider()
                        InfoRow(stringResource(R.string.spec_chip), "Nordic Semiconductor (89)")
                    }
                }
                OutlinedButton(
                    onClick = onSwitchDevice,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.action_switch_target)) }
            }
        }
        item(key = "source") {
            SourceCard(state.stats, connection, Modifier.padding(horizontal = 20.dp))
        }
        item(key = "notes") {
            InfoPanel(
                title = stringResource(R.string.section_notes),
                modifier = Modifier.padding(horizontal = 20.dp),
            ) {
                NoteBlock(stringResource(R.string.note_why), stringResource(R.string.note_why_body))
                InfoDivider()
                NoteBlock(stringResource(R.string.note_accuracy), stringResource(R.string.note_accuracy_body))
            }
        }
    }
}

@Composable
private fun SourceCard(stats: AboutStats, connection: ConnectionUiState, modifier: Modifier = Modifier) {
    DisabledIf(
        enabled = connection.shouldMask,
        label = stringResource(R.string.disabled_source),
        modifier = modifier.fillMaxWidth(),
    ) {
        SourceContent(stats, Modifier.fillMaxWidth())
    }
}

@Composable
private fun SourceContent(stats: AboutStats, modifier: Modifier = Modifier) {
    InfoPanel(
        title = stringResource(R.string.section_source),
        modifier = modifier.fillMaxWidth(),
    ) {
        InfoRow(
            stringResource(R.string.spec_service),
            if (stats.hasData) "0x180F Battery Service" else "—",
        )
        InfoDivider()
        InfoRow(
            stringResource(R.string.spec_char),
            if (stats.hasData) "0x2A19 Read + Notify" else "—",
        )
        InfoDivider()
        InfoRow(
            stringResource(R.string.spec_first),
            stats.firstRecord ?: stringResource(R.string.none_yet),
        )
        InfoDivider()
        InfoRow(
            stringResource(R.string.spec_total),
            stats.recordedDays.toString(),
        )
    }
}

@Composable
private fun InfoPanel(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    PenPanel(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.9f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.25f),
        )
    }
}

@Composable
private fun InfoDivider() {
    HorizontalDivider(color = LocalPenBatteryPalette.current.divider)
}

@Composable
private fun NoteBlock(title: String, body: String) {
    Column(modifier = Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun readPackageVersion(context: Context): PackageVersion =
    runCatching {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(0),
        )
        val installed = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(info.lastUpdateTime))
        PackageVersion("${info.versionName} (${info.longVersionCode})", installed)
    }.getOrElse {
        PackageVersion(context.getString(R.string.version_unavailable), "—")
    }
