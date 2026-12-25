package com.playbuddy.penbattery.bluetooth

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.os.Looper
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.TestFixtures
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.LooperMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothDevice
import org.robolectric.shadows.ShadowBluetoothGatt
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, shadows = [PenGattClientTest.ReadGattShadow::class])
@LooperMode(LooperMode.Mode.PAUSED)
class PenGattClientTest {
    private val levels = mutableListOf<Int>()
    private val statuses = mutableListOf<Int>()
    private lateinit var deviceShadow: ShadowBluetoothDevice
    private lateinit var level: BluetoothGattCharacteristic
    private lateinit var main: ShadowLooper
    private lateinit var session: PenGattClient

    @Before
    fun setUp() {
        val device = ShadowBluetoothDevice.newInstance(TestFixtures.address(0x60))
        deviceShadow = Shadow.extract(device)
        main = shadowOf(Looper.getMainLooper())
        level = BluetoothGattCharacteristic(
            PenGattClient.CHR_LEVEL,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        deviceShadow.setGattConnectionInterceptor { gatt ->
            val shadow: ShadowBluetoothGatt = Shadow.extract(gatt)
            val service = BluetoothGattService(
                PenGattClient.SVC_BATTERY,
                BluetoothGattService.SERVICE_TYPE_PRIMARY,
            )
            service.addCharacteristic(level)
            shadow.addDiscoverableService(service)
            shadow.gattCallback.onConnectionStateChange(
                gatt,
                BluetoothGatt.GATT_SUCCESS,
                BluetoothProfile.STATE_CONNECTED,
            )
        }
        session = PenGattClient(RuntimeEnvironment.getApplication(), device, listener())
    }

    private fun listener() = object : PenGattClient.Sink {
        override fun onPct(pct: Int, sourceRes: Int) {
            levels += pct
        }

        override fun onStatus(statusRes: Int, vararg args: Any) {
            statuses += statusRes
        }

        override fun onConnected(connected: Boolean) = Unit
        override fun onSubscription(subscribed: Boolean) = Unit
    }

    @Test
    fun stoppedConnectionCannotDeliverQueuedValuesOrRetryAfterRestart() {
        session.start()
        main.idle()
        val first = gatt(0)
        val old: ReadGattShadow = Shadow.extract(first)
        old.gattCallback.onConnectionStateChange(
            first,
            BluetoothGatt.GATT_FAILURE,
            BluetoothProfile.STATE_DISCONNECTED,
        )
        main.idle()
        old.gattCallback.onCharacteristicChanged(first, level, byteArrayOf(47))
        session.stop()
        session.start()
        main.idle()

        val second = gatt(1)
        finishRead(second, 63)
        main.idleFor(Duration.ofSeconds(30))

        assertEquals(listOf(63), levels)
        assertEquals(2, deviceShadow.bluetoothGatts.size)
        assertTrue(old.isClosed)
    }

    @Test
    fun readTimeoutReleasesConnectionAndPollingResumesAfterRetry() {
        session.start()
        main.idle()
        val first = gatt(0)
        val old: ReadGattShadow = Shadow.extract(first)
        assertEquals(1, old.reads)
        session.start()
        session.readNow()
        assertEquals(1, old.reads)
        assertEquals(1, deviceShadow.bluetoothGatts.size)

        main.idleFor(Duration.ofMillis(PenGattClient.OP_TIMEOUT_MS))
        assertTrue(old.isClosed)
        assertEquals(R.string.gatt_disconnected, statuses.last())

        main.idleFor(Duration.ofSeconds(30))
        val second = gatt(1)
        val fresh: ReadGattShadow = Shadow.extract(second)
        assertEquals(1, fresh.reads)
        finishRead(second, 62)
        main.idleFor(Duration.ofMillis(PenGattClient.POLL_MS))
        assertEquals(2, fresh.reads)
        assertEquals(listOf(62), levels)
    }

    @Test
    fun invalidReadingsAreNotDelivered() {
        session.start()
        main.idle()
        val active = gatt(0)
        finishRead(active, 255)
        val shadow: ReadGattShadow = Shadow.extract(active)
        shadow.gattCallback.onCharacteristicChanged(active, level, byteArrayOf(20, 30))
        shadow.gattCallback.onCharacteristicChanged(active, level, byteArrayOf(0))
        main.idle()
        assertEquals(listOf(0), levels)
    }

    @Test
    fun subscribeDegradesToPollingOnlyAfterConsecutiveFailures() {
        checkSubscriptionFallback(disconnect = false)
    }

    @Test
    fun disconnectDuringDescriptorWriteAlsoDegradesToPolling() {
        checkSubscriptionFallback(disconnect = true)
    }

    private fun checkSubscriptionFallback(disconnect: Boolean) {
        val device = ShadowBluetoothDevice.newInstance(TestFixtures.address(0x61))
        val shadowDevice: ShadowBluetoothDevice = Shadow.extract(device)
        val notifiable = BluetoothGattCharacteristic(
            PenGattClient.CHR_LEVEL,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        notifiable.addDescriptor(
            BluetoothGattDescriptor(
                PenGattClient.CCCD,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            ),
        )
        shadowDevice.setGattConnectionInterceptor { gatt ->
            val shadow: ShadowBluetoothGatt = Shadow.extract(gatt)
            shadow.allowCharacteristicNotification(notifiable)
            val service = BluetoothGattService(
                PenGattClient.SVC_BATTERY,
                BluetoothGattService.SERVICE_TYPE_PRIMARY,
            )
            service.addCharacteristic(notifiable)
            shadow.addDiscoverableService(service)
            shadow.gattCallback.onConnectionStateChange(
                gatt,
                BluetoothGatt.GATT_SUCCESS,
                BluetoothProfile.STATE_CONNECTED,
            )
        }
        val degrading = PenGattClient(RuntimeEnvironment.getApplication(), device, listener())
        degrading.start()
        main.idle()

        for (attempt in 1..PenGattClient.MAX_SUBSCRIBE_FAILURES) {
            assertEquals(attempt, statuses.count { it == R.string.gatt_subscribing })
            if (disconnect) {
                val connection = shadowDevice.bluetoothGatts.last()
                val transport = Shadow.extract<ReadGattShadow>(connection)
                transport.gattCallback.onConnectionStateChange(
                    connection, BluetoothGatt.GATT_FAILURE, BluetoothProfile.STATE_DISCONNECTED,
                )
                main.idleFor(Duration.ofSeconds(30))
            } else {
                main.idleFor(Duration.ofSeconds(40))
            }
        }

        assertEquals(
            PenGattClient.MAX_SUBSCRIBE_FAILURES,
            statuses.count { it == R.string.gatt_subscribing },
        )
        assertEquals(
            PenGattClient.MAX_SUBSCRIBE_FAILURES + 1,
            shadowDevice.bluetoothGatts.size,
        )
        val last: ReadGattShadow = Shadow.extract(shadowDevice.bluetoothGatts[PenGattClient.MAX_SUBSCRIBE_FAILURES])
        assertEquals(1, last.reads)
        degrading.stop()
    }

    @Test
    fun rejectedReadsAndInvalidRepliesClearReadyUntilAValidNotification() {
        session.start()
        main.idle()
        val first = gatt(0)
        val transport = Shadow.extract<ReadGattShadow>(first)
        finishRead(first, 88)
        assertEquals(R.string.gatt_ready, statuses.last())
        transport.acceptRead = false
        session.readNow()
        assertEquals(R.string.gatt_retry_read, statuses.last())
        transport.acceptRead = true
        session.readNow()
        finishRead(first, 255)
        assertEquals(R.string.gatt_retry_read, statuses.last())
        transport.gattCallback.onCharacteristicChanged(first, level, byteArrayOf(87))
        main.idle()
        assertEquals(R.string.gatt_ready, statuses.last())
        assertEquals(listOf(88, 87), levels)
        repeat(PenGattClient.MAX_READ_FAILURES) {
            main.idleFor(Duration.ofMillis(PenGattClient.POLL_MS))
            transport.gattCallback.onCharacteristicRead(first, level, byteArrayOf(90), BluetoothGatt.GATT_FAILURE)
            main.idle()
            if (it == 0) assertEquals(R.string.gatt_retry_read, statuses.last())
        }
        assertTrue(transport.isClosed)
        assertEquals(R.string.gatt_disconnected, statuses.last())
        // 持续一分钟以上的连接走较短的退避，必须在新读请求超时前送回读数。
        main.idleFor(Duration.ofSeconds(8))
        finishRead(gatt(1), 83)
        assertEquals(R.string.gatt_ready, statuses.last())
        assertEquals(listOf(88, 87, 83), levels)
        session.stop()
    }

    private fun gatt(index: Int): BluetoothGatt = deviceShadow.bluetoothGatts[index]

    private fun finishRead(gatt: BluetoothGatt, pct: Int) {
        val shadow: ReadGattShadow = Shadow.extract(gatt)
        shadow.gattCallback.onCharacteristicRead(
            gatt,
            level,
            byteArrayOf(pct.toByte()),
            BluetoothGatt.GATT_SUCCESS,
        )
        main.idle()
    }

    @Implements(BluetoothGatt::class)
    class ReadGattShadow : ShadowBluetoothGatt() {
        var reads: Int = 0
        var acceptRead = true

        @Implementation
        protected fun readCharacteristic(characteristic: BluetoothGattCharacteristic): Boolean {
            reads++
            return acceptRead
        }

        @Implementation
        override fun writeDescriptor(descriptor: BluetoothGattDescriptor, value: ByteArray): Int = 0
    }
}
