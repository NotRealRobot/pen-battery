package com.playbuddy.penbattery.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.ui.screens.AboutScreen
import com.playbuddy.penbattery.ui.screens.BatteryScreen
import com.playbuddy.penbattery.ui.screens.HistoryScreen
import com.playbuddy.penbattery.ui.theme.LocalPenBatteryPalette
import com.playbuddy.penbattery.ui.theme.PenBatteryTheme
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
fun PenBatteryApp(viewModel: PenBatteryViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var exportPending by rememberSaveable { mutableStateOf(false) }
    var exportAddress by rememberSaveable { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onPermissionResult(granted) }
    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.onBluetoothStateChanged() }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null && exportPending) viewModel.exportHistory(uri, exportAddress)
        exportPending = false
        exportAddress = null
    }

    fun requestEnableBluetooth() {
        runCatching {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }.onFailure {
            val settings = Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
            runCatching { context.startActivity(settings) }
                .onFailure { scope.launch { snackbarHost.showSnackbar(resources.getString(R.string.need_bt_first)) } }
        }
    }

    fun requestPermission() {
        permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }

    fun showMessage(message: String) {
        scope.launch { snackbarHost.showSnackbar(message) }
    }

    LaunchedEffect(Unit) {
        if (!ui.connection.hasPermission) requestPermission()
    }

    LaunchedEffect(viewModel, resources) {
        viewModel.events.collect { event ->
            when (event) {
                is PenBatteryEvent.ShowMessage -> showMessage(
                    resources.getString(event.messageRes, *event.args.toTypedArray()),
                )
                is PenBatteryEvent.ShowText -> showMessage(event.message)
                PenBatteryEvent.RequestEnableBluetooth -> requestEnableBluetooth()
                PenBatteryEvent.PromptChooseDevice -> viewModel.openDevicePicker()
            }
        }
    }

    PenBatteryTheme {
        val palette = LocalPenBatteryPalette.current
        BoxWithConstraints(modifier = Modifier.fillMaxSize().background(palette.canvas)) {
            val wide = maxWidth >= 720.dp
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = palette.canvas,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHost) },
                bottomBar = {
                    if (!wide) {
                        FloatingBottomNavigation(
                            selected = ui.tab,
                            onSelect = viewModel::setTab,
                            onSettings = { showSettings = true },
                        )
                    }
                },
            ) { padding ->
                Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                    if (wide) {
                        Surface(
                            shape = RoundedCornerShape(32.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .padding(start = 16.dp, top = 16.dp, bottom = 16.dp)
                                .fillMaxHeight()
                                .width(88.dp),
                        ) {
                            NavigationRail(
                                containerColor = Color.Transparent,
                                modifier = Modifier.fillMaxHeight(),
                                windowInsets = WindowInsets(0, 0, 0, 0),
                                header = {
                                    Image(
                                        painter = painterResource(R.drawable.ic_brand_mark),
                                        contentDescription = null,
                                        modifier = Modifier.padding(top = 12.dp).size(56.dp),
                                    )
                                },
                            ) {
                                NavigationItems(
                                    selected = ui.tab,
                                    onSelect = viewModel::setTab,
                                    onSettings = { showSettings = true },
                                    item = { tab, label, icon, selected, onClick ->
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = onClick,
                                            icon = icon,
                                            label = label,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        AnimatedContent(
                            targetState = ui.tab,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "primary destination",
                        ) { tab ->
                            when (tab) {
                                AppTab.Battery -> BatteryScreen(
                                    state = ui,
                                    onRefresh = viewModel::refreshNow,
                                    onEnableBluetooth = ::requestEnableBluetooth,
                                    onRequestPermission = ::requestPermission,
                                    onChooseDevice = viewModel::openDevicePicker,
                                )
                                AppTab.History -> HistoryScreen(
                                    state = ui,
                                    onToggleLegacy = viewModel::toggleLegacyHistory,
                                    onBrowseHistory = viewModel::browseHistory,
                                    onToggleCycle = viewModel::toggleCycle,
                                    onStartCycle = viewModel::startCycle,
                                    onEndCycle = viewModel::endCycle,
                                    onClearHistory = viewModel::clearDisplayedHistory,
                                    onExport = { address ->
                                        exportAddress = address
                                        exportPending = true
                                        exportLauncher.launch("pen-battery-history-${LocalDate.now()}.csv")
                                    },
                                )
                                AppTab.About -> AboutScreen(
                                    state = ui,
                                    onSwitchDevice = viewModel::openDevicePicker,
                                    onCopyDiagnostics = {
                                        val text = viewModel.diagnosticsText()
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("PenBattery diagnostics", text))
                                        showMessage(resources.getString(R.string.msg_copied))
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showSettings) {
            LanguageDialog(
                onDismiss = { showSettings = false },
            )
        }
        ui.deviceChoices?.let { choices ->
            AlertDialog(
                onDismissRequest = viewModel::dismissDevicePicker,
                title = { Text(stringResource(R.string.dlg_pick_title)) },
                text = {
                    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        choices.forEach { device ->
                            TextButton(
                                onClick = { viewModel.pickDevice(device.address) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) {
                                Text(
                                    text = device.label + if (device.current) {
                                        stringResource(R.string.current_suffix)
                                    } else {
                                        ""
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDevicePicker) {
                        Text(stringResource(R.string.dlg_cancel))
                    }
                },
                confirmButton = {},
            )
        }
    }
}

@Composable
private fun FloatingBottomNavigation(
    selected: AppTab,
    onSelect: (AppTab) -> Unit,
    onSettings: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 10.dp),
    ) {
        NavigationBar(
            containerColor = Color.Transparent,
            tonalElevation = 0.dp,
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            NavigationItems(
                selected = selected,
                onSelect = onSelect,
                onSettings = onSettings,
                item = { tab, label, icon, isSelected, onClick ->
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = onClick,
                        icon = icon,
                        label = label,
                    )
                },
            )
        }
    }
}

@Composable
private fun <T> NavigationItems(
    selected: AppTab,
    onSelect: (AppTab) -> Unit,
    onSettings: () -> Unit,
    item: @Composable (
        tab: AppTab,
        label: @Composable () -> Unit,
        icon: @Composable () -> Unit,
        selected: Boolean,
        onClick: () -> Unit,
    ) -> T,
) {
    AppTab.entries.forEach { tab ->
        val iconRes = when (tab) {
            AppTab.Battery -> R.drawable.ic_battery
            AppTab.History -> R.drawable.ic_chart
            AppTab.About -> R.drawable.ic_info
        }
        item(
            tab,
            { Text(stringResource(tab.labelRes)) },
            {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = stringResource(tab.labelRes),
                )
            },
            selected == tab,
            { onSelect(tab) },
        )
    }
    item(
        AppTab.Battery,
        { Text(stringResource(R.string.action_settings)) },
        {
            Icon(
                painter = painterResource(R.drawable.ic_settings),
                contentDescription = stringResource(R.string.action_settings),
            )
        },
        false,
        onSettings,
    )
}

@Composable
private fun LanguageDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val controller = remember(context) { AppLocaleController(context) }
    val choices = remember(controller, configuration) { controller.choices() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dlg_lang_title)) },
        text = {
            Column(modifier = Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                choices.forEach { choice ->
                    val label = if (choice.followsSystem) {
                        stringResource(choice.labelRes, stringResource(baseLanguageLabel(choice.tag)))
                    } else {
                        stringResource(baseLanguageLabel(choice.tag))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(
                                selected = choice.selected,
                                role = Role.RadioButton,
                                onClick = {
                                    controller.apply(choice.tag)
                                    onDismiss()
                                },
                            )
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = choice.selected, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dlg_cancel)) }
        },
        confirmButton = {},
    )
}

private fun baseLanguageLabel(tag: String): Int = when (tag) {
    "en" -> R.string.lang_en
    "zh-CN" -> R.string.lang_zh
    "zh-TW" -> R.string.lang_zh_tw
    else -> R.string.lang_zh_hk
}
