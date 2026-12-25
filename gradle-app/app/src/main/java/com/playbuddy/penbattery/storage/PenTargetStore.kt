package com.playbuddy.penbattery.storage

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import androidx.core.content.edit
import java.util.Locale

/**
 * Resolves the battery source from paired devices. No device address is embedded in the APK.
 * The prefs file and keys intentionally match the 2.x compatibility contract.
 */
class PenTargetStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun address(): String? = prefs.getString(KEY_MAC, null)?.takeIf { it.isNotBlank() }

    fun name(): String = prefs.getString(KEY_NAME, "").orEmpty()

    fun isSupported(): Boolean = isSupportedName(name())

    fun historyAddress(): String? =
        if (isSupported()) address() else prefs.getString(KEY_HISTORY, null)

    fun clear() {
        val previous = historyAddress()
        prefs.edit {
            remove(KEY_MAC)
            remove(KEY_NAME)
            remove(KEY_MANUAL)
            putString(KEY_HISTORY, previous)
        }
    }

    fun bluetoothEnabled(): Boolean = adapter()?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun candidates(): List<BluetoothDevice> {
        val adapter = adapter() ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return try {
            adapter.bondedDevices.orEmpty().toList()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun resolve(): String? {
        val devices = candidates()
        val saved = address()
        if (saved != null) {
            val savedDevice = devices.firstOrNull { safeAddress(it) == saved }
            if (savedDevice != null) {
                val manual = prefs.getBoolean(KEY_MANUAL, false)
                // 部分系统先返回缓存的通用名称，随后才补齐型号。暂时的空值不能覆盖已知名称。
                val currentName = safeName(savedDevice)
                if (currentName.isNotBlank() && currentName != name()) save(saved, currentName, manual)
                if (isSupported() || manual) return saved
            }
        }

        val selected = selectDevice(devices) ?: run {
            if (saved != null) clear()
            return null
        }
        val address = safeAddress(selected)
        if (address.isBlank()) return null
        if (address != saved) {
            save(address, safeName(selected), manual = false)
        }
        return address
    }

    fun choices(): List<DeviceChoice> {
        val saved = address()
        return candidates().map { device ->
            val deviceAddress = addressOf(device)
            val deviceName = nameOf(device)
            DeviceChoice(
                address = deviceAddress,
                name = deviceName,
                label = label(device),
                current = saved != null && saved == deviceAddress,
            )
        }.filter { it.address.isNotBlank() }
    }

    @SuppressLint("MissingPermission")
    fun pick(device: BluetoothDevice): Boolean {
        val address = addressOf(device)
        if (address.isBlank()) return false
        save(address, nameOf(device), manual = true)
        return true
    }

    fun label(device: BluetoothDevice): String {
        val deviceName = nameOf(device)
        val deviceAddress = addressOf(device)
        return when {
            deviceName.isBlank() && deviceAddress.isBlank() -> "—"
            deviceName.isBlank() -> deviceAddress
            deviceAddress.isBlank() -> deviceName
            else -> "$deviceName  $deviceAddress"
        }
    }

    fun addressOf(device: BluetoothDevice): String = safeAddress(device)

    private fun save(address: String, name: String, manual: Boolean) {
        val history = if (isSupportedName(name)) address else historyAddress()
        prefs.edit {
            putString(KEY_HISTORY, history)
            putString(KEY_MAC, address)
            putString(KEY_NAME, name)
            putBoolean(KEY_MANUAL, manual)
        }
    }

    private fun adapter(): BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun selectDevice(devices: List<BluetoothDevice>): BluetoothDevice? {
        val index = autoSelectIndex(devices.map(::nameOf))
        return if (index >= 0) devices[index] else null
    }

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String =
        try {
            device.name.orEmpty()
        } catch (_: SecurityException) {
            ""
        }

    private fun nameOf(device: BluetoothDevice): String = safeName(device)

    @SuppressLint("MissingPermission")
    private fun safeAddress(device: BluetoothDevice): String =
        try {
            device.address.orEmpty()
        } catch (_: SecurityException) {
            ""
        }

    companion object {
        const val PREFS = "pen_target"
        const val KEY_MAC = "mac"
        const val KEY_NAME = "name"
        const val KEY_MANUAL = "manual"
        private const val KEY_HISTORY = "history_mac"

        private const val SUPPORTED_MODEL = "PN7522"
        private val NAME_KEYS = listOf("pn7522", "pen", "stylus", "wacom", "dell")

        fun isSupportedName(deviceName: String): Boolean =
            deviceName.uppercase(Locale.ROOT).contains(SUPPORTED_MODEL)

        /**
         * A single supported model wins. Otherwise use a unique name-key match.
         * Never guess when several candidates match: wrong hardware must be explicit.
         */
        fun autoSelectIndex(names: List<String>): Int {
            var supported = -1
            var keywordMatch = -1
            var keywordCount = 0
            names.forEachIndexed { index, name ->
                if (isSupportedName(name)) {
                    if (supported >= 0) return -1
                    supported = index
                }
                val lower = name.lowercase(Locale.ROOT)
                if (NAME_KEYS.any(lower::contains)) {
                    keywordMatch = index
                    keywordCount++
                }
            }
            return if (supported >= 0) supported else if (keywordCount == 1) keywordMatch else -1
        }
    }
}
