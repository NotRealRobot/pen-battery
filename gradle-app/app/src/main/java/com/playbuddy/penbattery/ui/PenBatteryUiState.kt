package com.playbuddy.penbattery.ui

import androidx.annotation.StringRes
import com.playbuddy.penbattery.domain.HistorySnapshot
import com.playbuddy.penbattery.storage.DeviceChoice

enum class AppTab(val labelRes: Int) {
    Battery(com.playbuddy.penbattery.R.string.nav_battery),
    History(com.playbuddy.penbattery.R.string.nav_history),
    About(com.playbuddy.penbattery.R.string.nav_about),
}

data class ConnectionUiState(
    val bluetoothOn: Boolean = true,
    val hasPermission: Boolean = false,
    val hasTarget: Boolean = false,
    val supported: Boolean = true,
    val targetAddress: String? = null,
    val targetName: String = "",
    val pct: Int = -1,
    val connected: Boolean = false,
    val subscribed: Boolean = false,
    @StringRes val statusRes: Int? = null,
    val statusArgs: List<Int> = emptyList(),
    @StringRes val sourceRes: Int? = null,
    val lastUpdate: String = "",
    val todayReads: Int = 0,
    val recordedDays: Int = 0,
) {
    val shouldMask: Boolean get() = bluetoothOn && hasTarget && !supported
}

data class AboutStats(
    val firstRecord: String? = null,
    val recordedDays: Int = 0,
    val sampleCount: Int = 0,
) {
    val hasData: Boolean get() = recordedDays > 0 || sampleCount > 0
}

data class PenBatteryUiState(
    val tab: AppTab = AppTab.Battery,
    val connection: ConnectionUiState = ConnectionUiState(),
    val history: HistorySnapshot? = null,
    val openCycles: Set<Int> = emptySet(),
    val stats: AboutStats = AboutStats(),
    val deviceChoices: List<DeviceChoice>? = null,
    val isRefreshing: Boolean = false,
    val sampleVersion: Long = 0L,
)

sealed interface PenBatteryEvent {
    data class ShowMessage(@StringRes val messageRes: Int, val args: List<String> = emptyList()) : PenBatteryEvent
    data class ShowText(val message: String) : PenBatteryEvent
    data object RequestEnableBluetooth : PenBatteryEvent
    data object PromptChooseDevice : PenBatteryEvent
}
