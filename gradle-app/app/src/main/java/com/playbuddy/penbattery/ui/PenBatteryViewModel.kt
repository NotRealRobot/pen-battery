package com.playbuddy.penbattery.ui

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.bluetooth.PenGattClient
import com.playbuddy.penbattery.domain.HistoryAssembler
import com.playbuddy.penbattery.domain.HistorySnapshot
import com.playbuddy.penbattery.storage.HistoryStore
import com.playbuddy.penbattery.storage.PenTargetStore
import com.playbuddy.penbattery.storage.SampleStore
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PenBatteryViewModel @JvmOverloads constructor(
    application: Application,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AndroidViewModel(application) {
    private val historyStore = HistoryStore(application)
    private val sampleStore = SampleStore(application, historyStore)
    private val assembler = HistoryAssembler(historyStore, sampleStore)
    private val targetStore = PenTargetStore(application)
    private val recordMutex = Mutex()

    private val _ui = MutableStateFlow(PenBatteryUiState())
    val ui: StateFlow<PenBatteryUiState> = _ui.asStateFlow()

    private val _events = MutableSharedFlow<PenBatteryEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<PenBatteryEvent> = _events.asSharedFlow()

    private var gatt: PenGattClient? = null
    private var sessionAddress: String? = null
    private var foreground = false
    private var promptedForTarget = false
    private var promptJob: Job? = null
    private var refreshJob: Job? = null
    private var requestedLegacy = false
    private var activeHistory: String? = null
    private var browsingPen: String? = null
    private var queryRevision = 0L
    private var queryJob: Job? = null
    private var recordedInBackground = false

    init {
        syncMode()
    }

    fun onForegroundChanged(isForeground: Boolean) {
        foreground = isForeground
        if (isForeground) {
            promptedForTarget = false
            syncMode()
            if (recordedInBackground) {
                recordedInBackground = false
                refreshDerivedState()
            }
        } else {
            promptJob?.cancel()
            promptJob = null
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (!granted) emit(PenBatteryEvent.ShowMessage(R.string.msg_need_perm))
        syncMode()
    }

    fun onBluetoothStateChanged() {
        syncMode()
    }

    private fun emit(event: PenBatteryEvent) {
        _events.tryEmit(event)
    }

    private fun adapter(): BluetoothAdapter? =
        (getApplication<Application>().getSystemService(Application.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun hasBluetoothPermission(): Boolean =
        getApplication<Application>().checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    /** Re-evaluates permission, Bluetooth, paired target and the single GATT session. */
    fun syncMode() {
        val before = _ui.value.connection
        syncConnection()
        val current = _ui.value.connection
        val address = targetStore.historyAddress()
        if (_ui.value.historyRevision == 0L || address != activeHistory ||
            before.targetAddress != current.targetAddress || before.supported != current.supported
        ) {
            activeHistory = address
            browsingPen = null
            requestedLegacy = false
            reloadScope()
        }
    }

    private fun reloadScope() {
        _ui.update {
            it.copy(
                historyRevision = it.historyRevision + 1,
                history = null,
                openCycles = emptySet(),
                stats = AboutStats(),
                connection = it.connection.copy(todayReads = 0, recordedDays = 0),
            )
        }
        refreshDerivedState()
    }

    private fun syncConnection() {
        val app = getApplication<Application>()
        val bluetoothOn = adapter()?.isEnabled == true
        val permission = hasBluetoothPermission()
        if (!permission || !bluetoothOn) {
            cancelPrompt()
            stopSession()
            _ui.update { state ->
                state.copy(
                    connection = state.connection.copy(
                        bluetoothOn = bluetoothOn,
                        hasPermission = permission,
                        hasTarget = false,
                        supported = false,
                        targetAddress = null,
                        targetName = "",
                        statusRes = if (permission) R.string.status_bt_off else R.string.gatt_no_perm,
                        statusArgs = emptyList(),
                    ),
                )
            }
            return
        }

        val address = targetStore.resolve()
        if (address == null) {
            stopSession()
            _ui.update { state ->
                state.copy(
                    connection = state.connection.copy(
                        bluetoothOn = true,
                        hasPermission = true,
                        hasTarget = false,
                        supported = false,
                        targetAddress = null,
                        targetName = "",
                        statusRes = R.string.status_no_target,
                        statusArgs = emptyList(),
                    ),
                )
            }
            scheduleTargetPrompt()
            return
        }

        val supported = targetStore.isSupported()
        if (!supported) {
            cancelPrompt()
            stopSession()
            _ui.update { state ->
                state.copy(
                    connection = state.connection.copy(
                        bluetoothOn = true,
                        hasPermission = true,
                        hasTarget = true,
                        supported = false,
                        targetAddress = address,
                        targetName = targetStore.name(),
                        statusRes = R.string.status_unsupported,
                        statusArgs = emptyList(),
                    ),
                )
            }
            return
        }

        cancelPrompt()
        _ui.update { state ->
            state.copy(
                connection = state.connection.copy(
                    bluetoothOn = true,
                    hasPermission = true,
                    hasTarget = true,
                    supported = true,
                    targetAddress = address,
                    targetName = targetStore.name(),
                ),
            )
        }
        if (address == sessionAddress) {
            gatt?.start()
            return
        }

        stopSession()
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {
            setStatus(R.string.gatt_bad_addr)
            return
        }
        val device = adapter()?.getRemoteDevice(address) ?: run {
            setStatus(R.string.gatt_bad_addr)
            return
        }
        sessionAddress = address
        val session = PenGattClient(app, device, object : PenGattClient.Sink {
            override fun onPct(pct: Int, sourceRes: Int) {
                onSample(address, pct, sourceRes)
            }

            override fun onStatus(statusRes: Int, vararg args: Any) {
                setStatus(statusRes, *args)
            }

            override fun onConnected(connected: Boolean) {
                _ui.update { state ->
                    state.copy(connection = state.connection.copy(connected = connected))
                }
            }

            override fun onSubscription(subscribed: Boolean) {
                _ui.update { state ->
                    state.copy(connection = state.connection.copy(subscribed = subscribed))
                }
            }
        })
        gatt = session
        session.start()
    }

    private fun setStatus(statusRes: Int, vararg args: Any) {
        _ui.update { state ->
            state.copy(
                connection = state.connection.copy(
                    statusRes = statusRes,
                    statusArgs = args.mapNotNull { it as? Int },
                ),
            )
        }
    }

    private fun onSample(address: String, pct: Int, sourceRes: Int) {
        val receivedAt = System.currentTimeMillis()
        val receivedZone = ZoneId.systemDefault()
        refreshJob?.cancel()
        _ui.update { state ->
            state.copy(
                connection = state.connection.copy(
                    pct = pct,
                    sourceRes = sourceRes,
                    lastUpdate = Instant.ofEpochMilli(receivedAt).atZone(receivedZone).format(CLOCK_FORMAT),
                ),
                isRefreshing = false,
                sampleVersion = state.sampleVersion + 1,
            )
        }
        viewModelScope.launch {
            val reads = recordMutex.withLock {
                withContext(ioDispatcher) {
                    sampleStore.recordReading(address, pct, receivedAt, receivedZone)
                }
            }
            if (address != activeHistory) return@launch
            when {
                !foreground -> recordedInBackground = true
                // 同一天的后续读数只改变当天计数。首次读数或进入记录页时再加载汇总。
                _ui.value.tab == AppTab.Battery && reads > 1 && queryJob?.isActive != true ->
                    _ui.update { it.copy(connection = it.connection.copy(todayReads = reads)) }
                else -> refreshDerivedState()
            }
        }
    }

    private fun stopSession() {
        gatt?.stop()
        gatt = null
        sessionAddress = null
        refreshJob?.cancel()
        refreshJob = null
        _ui.update { state ->
            state.copy(
                connection = state.connection.copy(
                    connected = false,
                    subscribed = false,
                    pct = -1,
                    sourceRes = null,
                    lastUpdate = "",
                ),
                isRefreshing = false,
            )
        }
    }

    private fun scheduleTargetPrompt() {
        if (!foreground || promptedForTarget) return
        promptJob?.cancel()
        promptJob = viewModelScope.launch {
            delay(NO_TARGET_PROMPT_MS)
            val current = _ui.value.connection
            if (foreground && current.bluetoothOn && !current.hasTarget && !promptedForTarget) {
                promptedForTarget = true
                emit(PenBatteryEvent.PromptChooseDevice)
            }
        }
    }

    private fun cancelPrompt() {
        promptJob?.cancel()
        promptJob = null
        promptedForTarget = false
    }

    fun refreshNow() {
        syncMode()
        val connection = _ui.value.connection
        if (!connection.supported || gatt == null) return
        gatt?.readNow()
        _ui.update { it.copy(isRefreshing = true) }
        refreshJob?.cancel()
        val baseline = _ui.value.sampleVersion
        refreshJob = viewModelScope.launch {
            delay(REFRESH_TIMEOUT_MS)
            if (_ui.value.sampleVersion == baseline) _ui.update { it.copy(isRefreshing = false) }
        }
    }

    fun setTab(tab: AppTab) {
        _ui.update { state ->
            if (tab != AppTab.History && state.tab == AppTab.History) {
                state.copy(tab = tab, history = null, historyRevision = state.historyRevision + 1)
            } else {
                state.copy(tab = tab)
            }
        }
        refreshDerivedState()
    }

    fun browseHistory(address: String) {
        if (address !in _ui.value.savedPens) return
        browsingPen = address
        requestedLegacy = false
        reloadScope()
    }

    fun toggleLegacyHistory() {
        val snapshot = _ui.value.history ?: return
        if (!snapshot.canToggleLegacy) return
        requestedLegacy = !snapshot.showLegacy
        reloadScope()
    }

    fun toggleCycle(index: Int) {
        _ui.update { state ->
            val next = state.openCycles.toMutableSet()
            if (!next.remove(index)) next.add(index)
            state.copy(openCycles = next)
        }
        refreshDerivedState()
    }

    private data class DerivedState(
        val snapshot: HistorySnapshot?,
        val savedPens: List<String>,
        val stats: DerivedStats,
    )

    private fun refreshDerivedState() {
        // IO 可能乱序返回。只在主线程捕获范围、决定是否发布结果。
        val revision = ++queryRevision
        val activeAddress = activeHistory
        val selected = browsingPen ?: activeAddress
        val legacy = requestedLegacy
        val expanded = _ui.value.openCycles
        val showHistory = _ui.value.tab == AppTab.History
        queryJob?.cancel()
        queryJob = viewModelScope.launch {
            val derived = withContext(ioDispatcher) {
                val snapshot = if (showHistory) {
                    sampleStore.prepare(if (legacy) null else selected)
                    assembler.snapshot(selected, legacy, expanded)
                } else null
                val pens = if (showHistory) {
                    (sampleStore.savedAddresses() + listOfNotNull(activeAddress)).distinct()
                } else emptyList()
                DerivedState(snapshot, pens, readStats(activeAddress))
            }
            if (revision != queryRevision) return@launch
            val snapshot = derived.snapshot
            if (snapshot != null && !snapshot.showLegacy) requestedLegacy = false
            val stats = derived.stats
            _ui.update { state ->
                state.copy(
                    history = snapshot,
                    savedPens = derived.savedPens,
                    stats = AboutStats(stats.firstRecord, stats.recordedDays, stats.sampleCount),
                    openCycles = if (snapshot == null) expanded else expanded.filterTo(mutableSetOf()) { id ->
                        snapshot.sealed.any { it.index == id }
                    },
                    connection = state.connection.copy(
                        todayReads = stats.todayReads,
                        recordedDays = stats.recordedDays,
                    ),
                )
            }
        }
    }

    private data class DerivedStats(
        val firstRecord: String?,
        val recordedDays: Int,
        val sampleCount: Int,
        val todayReads: Int,
    )

    private fun readStats(activeAddress: String?): DerivedStats {
        val dates = historyStore.allDates(activeAddress)
        val today = historyStore.lastDays(1).first()
        return DerivedStats(
            firstRecord = dates.firstOrNull(),
            recordedDays = dates.size,
            sampleCount = sampleStore.count(activeAddress),
            todayReads = historyStore.get(activeAddress, today)?.count ?: 0,
        )
    }

    fun startCycle(target: HistoryTarget) = changeHistory(target) {
        sampleStore.startNow(requireNotNull(target.address), target.cycle)
    }

    fun endCycle(target: HistoryTarget) = changeHistory(target) {
        sampleStore.endNow(requireNotNull(target.address), target.cycle)
    }

    fun clearDisplayedHistory(target: HistoryTarget) = changeHistory(target, clear = true) {
        sampleStore.clear(target.address)
    }

    private fun changeHistory(target: HistoryTarget, clear: Boolean = false, write: () -> Unit) {
        viewModelScope.launch {
            recordMutex.withLock {
                val state = _ui.value
                val current = state.historyTarget ?: return@launch
                if (target.revision != current.revision || target.address != current.address) return@launch
                if (target.address == null && state.history?.showLegacy != true) return@launch
                if (!clear) {
                    if (target.address == null || target.cycle != current.cycle) return@launch
                    if (!state.connection.supported || state.connection.targetAddress != target.address) return@launch
                }
                withContext(ioDispatcher) { write() }
            }
            refreshDerivedState()
        }
    }

    fun exportHistory(uri: Uri, address: String?) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                val header = getApplication<Application>().getString(R.string.csv_header)
                try {
                    val stream = getApplication<Application>().contentResolver.openOutputStream(uri)
                    if (stream == null) {
                        R.string.export_fail_write to emptyList()
                    } else {
                        val exported = stream.use {
                            val data = assembler.export(address, header)
                            it.write(data.csv.toByteArray(Charsets.UTF_8))
                            data
                        }
                        R.string.export_ok to listOf(exported.rows.toString(), uri.lastPathSegment.orEmpty())
                    }
                } catch (error: Exception) {
                    R.string.export_fail_err to listOf(error.message.orEmpty())
                }
            }
            _events.emit(PenBatteryEvent.ShowMessage(result.first, result.second))
        }
    }

    fun openDevicePicker() {
        if (!hasBluetoothPermission()) {
            emit(PenBatteryEvent.ShowMessage(R.string.msg_need_perm))
            return
        }
        if (!targetStore.bluetoothEnabled()) {
            emit(PenBatteryEvent.RequestEnableBluetooth)
            return
        }
        val choices = targetStore.choices()
        if (choices.isEmpty()) {
            emit(PenBatteryEvent.ShowMessage(R.string.status_no_bonded))
            return
        }
        _ui.update { it.copy(deviceChoices = choices) }
    }

    fun dismissDevicePicker() {
        _ui.update { it.copy(deviceChoices = null) }
    }

    fun pickDevice(address: String) {
        val device = targetStore.candidates().firstOrNull { targetStore.addressOf(it) == address }
        if (device != null) targetStore.pick(device)
        _ui.update { it.copy(deviceChoices = null) }
        syncMode()
    }

    fun diagnosticsText(): String {
        val app = getApplication<Application>()
        val connection = _ui.value.connection
        val packageInfo = runCatching {
            app.packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0))
        }.getOrNull()
        val installed = packageInfo?.let {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(it.lastUpdateTime))
        } ?: "—"
        val version = packageInfo?.let { "${it.versionName} (${it.longVersionCode})" }
            ?: app.getString(R.string.version_unavailable)
        val stats = _ui.value.stats
        return buildString {
            appendLine(app.getString(R.string.diag_header))
            appendLine("version $version  installed $installed")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("device ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("pen ${connection.targetName.ifEmpty { app.getString(R.string.value_not_selected) }} / ${connection.targetAddress ?: app.getString(R.string.value_not_selected)}")
            appendLine("connected ${connection.connected}")
            appendLine("level ${if (connection.pct < 0) "--" else "${connection.pct}%"}")
            appendLine("subscribed ${connection.subscribed}")
            appendLine("lastUpdate ${connection.lastUpdate} ${connection.sourceRes?.let { app.getString(it) }.orEmpty()}")
            appendLine(
                "status " + connection.statusRes?.let {
                    app.getString(it, *connection.statusArgs.toTypedArray())
                }.orEmpty(),
            )
            appendLine("firstRecord ${stats.firstRecord ?: "none"}")
            append("recordedDays ${stats.recordedDays}")
        }
    }

    override fun onCleared() {
        gatt?.stop()
        gatt = null
    }

    companion object {
        const val NO_TARGET_PROMPT_MS = 8_000L
        const val REFRESH_TIMEOUT_MS = 12_000L
        private val CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
