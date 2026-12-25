package com.playbuddy.penbattery.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.StringRes
import com.playbuddy.penbattery.R
import java.util.UUID

/**
 * One GATT session for one BluetoothDevice. All mutable state is confined to the main looper:
 * Binder callbacks are posted there before checking that they belong to the current generation.
 */
@SuppressLint("MissingPermission") // Callers verify BLUETOOTH_CONNECT before creating a session.
class PenGattClient(
    context: Context,
    private val device: BluetoothDevice,
    private val sink: Sink,
) {
    interface Sink {
        fun onPct(pct: Int, @StringRes sourceRes: Int)
        fun onStatus(@StringRes statusRes: Int, vararg args: Any)
        fun onConnected(connected: Boolean)
        fun onSubscription(subscribed: Boolean)
    }

    private enum class Step { IDLE, CONNECT, DISCOVER, SUBSCRIBE, READ }

    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val poll = Runnable { readNow() }
    private val reconnect = Runnable { connect() }
    private val timeout = Runnable { onTimeout() }

    private var gatt: BluetoothGatt? = null
    private var level: BluetoothGattCharacteristic? = null
    private var step = Step.IDLE
    private var active = false
    private var readOnly = false
    private var subscribeFailures = 0
    private var readFailures = 0
    private var connectedAt = -1L

    fun start() {
        if (active) return
        active = true
        connect()
    }

    fun stop() {
        active = false
        close()
    }

    @Suppress("DEPRECATION") // API 37 adds connection settings; minSdk 33 still needs this overload.
    private fun connect() {
        if (!active || gatt != null) return
        sink.onStatus(R.string.gatt_connecting)
        try {
            val created = device.connectGatt(
                context,
                false,
                callback,
                BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M,
            )
            if (created == null) {
                retry(BluetoothGatt.GATT_FAILURE)
                return
            }
            gatt = created
            await(Step.CONNECT, CONNECT_TIMEOUT_MS)
        } catch (_: SecurityException) {
            permissionLost()
        }
    }

    private fun close() {
        main.removeCallbacks(reconnect)
        main.removeCallbacks(poll)
        main.removeCallbacks(timeout)
        val previous = gatt
        gatt = null
        level = null
        step = Step.IDLE
        connectedAt = -1L
        readFailures = 0
        if (previous == null) return
        try {
            previous.disconnect()
        } catch (_: SecurityException) {
            // Permission was revoked; close() below is still safe to attempt.
        } finally {
            try {
                previous.close()
            } catch (_: SecurityException) {
                // Nothing else can be released without BLUETOOTH_CONNECT.
            }
        }
    }

    private fun retry(status: Int) {
        // 等待 CCCD 时断连也属于订阅失败。超时与断连汇合后只计一次。
        if (step == Step.SUBSCRIBE) subscribeFailed()
        val delay = if (connectedAt >= 0 && SystemClock.elapsedRealtime() - connectedAt >= 60_000L) {
            8_000L
        } else {
            30_000L
        }
        disconnectWithStatus(R.string.gatt_disconnected, status)
        if (active) main.postDelayed(reconnect, delay)
    }

    private fun disconnectWithStatus(@StringRes status: Int, vararg args: Any) {
        close()
        sink.onConnected(false)
        sink.onSubscription(false)
        sink.onStatus(status, *args)
    }

    private fun permissionLost() {
        active = false
        disconnectWithStatus(R.string.gatt_no_perm)
    }

    private fun await(operation: Step, timeoutMs: Long) {
        step = operation
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, timeoutMs)
    }

    private fun onTimeout() {
        Log.i(TAG, "GATT operation timed out: $step")
        retry(BluetoothGatt.GATT_FAILURE)
    }

    private fun subscribeFailed() {
        subscribeFailures++
        if (subscribeFailures >= MAX_SUBSCRIBE_FAILURES && !readOnly) {
            readOnly = true
            Log.i(TAG, "Subscription failed $subscribeFailures times; polling for this process")
        }
    }

    fun readNow() {
        if (!active) return
        val current = gatt
        if (current == null) {
            if (!main.hasCallbacks(reconnect)) connect()
            return
        }
        val characteristic = level
        if (step != Step.IDLE || characteristic == null) return
        main.removeCallbacks(poll)
        try {
            if (current.readCharacteristic(characteristic)) {
                await(Step.READ, OP_TIMEOUT_MS)
            } else {
                readFailed()
            }
        } catch (_: SecurityException) {
            permissionLost()
        }
    }

    private fun readFailed() {
        if (++readFailures >= MAX_READ_FAILURES) {
            retry(BluetoothGatt.GATT_FAILURE)
        } else {
            sink.onStatus(R.string.gatt_retry_read)
            main.postDelayed(poll, POLL_MS)
        }
    }

    private fun beginReading() {
        main.removeCallbacks(timeout)
        step = Step.IDLE
        readNow()
    }

    private fun dispatch(source: BluetoothGatt, action: () -> Unit) {
        main.post {
            if (!active || source !== gatt) return@post
            try {
                action()
            } catch (_: SecurityException) {
                permissionLost()
            }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(source: BluetoothGatt, status: Int, newState: Int) {
            dispatch(source) {
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    retry(status)
                } else if (newState == BluetoothProfile.STATE_CONNECTED && step == Step.CONNECT) {
                    connectedAt = SystemClock.elapsedRealtime()
                    sink.onConnected(true)
                    sink.onStatus(R.string.gatt_discovering)
                    if (source.discoverServices()) {
                        await(Step.DISCOVER, OP_TIMEOUT_MS)
                    } else {
                        retry(BluetoothGatt.GATT_FAILURE)
                    }
                }
            }
        }

        override fun onServicesDiscovered(source: BluetoothGatt, status: Int) {
            dispatch(source) {
                if (step != Step.DISCOVER) return@dispatch
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    retry(status)
                    return@dispatch
                }
                val service: BluetoothGattService? = source.getService(SVC_BATTERY)
                if (service == null) {
                    disconnectWithStatus(R.string.gatt_no_service)
                    return@dispatch
                }
                val characteristic = service.getCharacteristic(CHR_LEVEL)
                level = characteristic
                if (characteristic == null) {
                    disconnectWithStatus(R.string.gatt_no_char)
                    return@dispatch
                }
                if (readOnly) {
                    beginReading()
                    return@dispatch
                }
                val descriptor = characteristic.getDescriptor(CCCD)
                if (descriptor == null) {
                    readOnly = true
                    beginReading()
                    return@dispatch
                }
                if (source.setCharacteristicNotification(characteristic, true)) {
                    val result = source.writeDescriptor(
                        descriptor,
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE,
                    )
                    if (result == BluetoothStatusCodes.SUCCESS) {
                        sink.onStatus(R.string.gatt_subscribing)
                        await(Step.SUBSCRIBE, CCCD_TIMEOUT_MS)
                        return@dispatch
                    }
                }
                subscribeFailed()
                beginReading()
            }
        }

        override fun onDescriptorWrite(
            source: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            dispatch(source) {
                if (step != Step.SUBSCRIBE || descriptor !== level?.getDescriptor(CCCD)) return@dispatch
                val success = status == BluetoothGatt.GATT_SUCCESS
                sink.onSubscription(success)
                if (success) subscribeFailures = 0 else subscribeFailed()
                beginReading()
            }
        }

        override fun onCharacteristicRead(
            source: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            dispatch(source) {
                if (step != Step.READ || characteristic !== level) return@dispatch
                main.removeCallbacks(timeout)
                step = Step.IDLE
                if (status == BluetoothGatt.GATT_SUCCESS && deliver(value, R.string.src_read)) {
                    sink.onStatus(R.string.gatt_ready)
                    main.postDelayed(poll, POLL_MS)
                } else {
                    readFailed()
                }
            }
        }

        override fun onCharacteristicChanged(
            source: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            dispatch(source) {
                if (characteristic === level && deliver(value, R.string.src_notify)) {
                    sink.onStatus(R.string.gatt_ready)
                }
            }
        }
    }

    private fun deliver(value: ByteArray?, @StringRes sourceRes: Int): Boolean {
        if (value == null || value.size != 1) return false
        val pct = value[0].toInt() and 0xFF
        if (pct !in 0..100) return false
        readFailures = 0
        sink.onPct(pct, sourceRes)
        return true
    }

    companion object {
        val SVC_BATTERY: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val CHR_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val POLL_MS = 60_000L
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val OP_TIMEOUT_MS = 5_000L
        const val CCCD_TIMEOUT_MS = 3_000L
        const val MAX_SUBSCRIBE_FAILURES = 3
        const val MAX_READ_FAILURES = 3
        private const val TAG = "PenBattery"
    }
}
