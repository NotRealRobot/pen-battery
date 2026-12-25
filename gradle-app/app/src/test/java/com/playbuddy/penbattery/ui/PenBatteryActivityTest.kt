package com.playbuddy.penbattery.ui

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import com.playbuddy.penbattery.TestFixtures
import com.playbuddy.penbattery.bluetooth.PenGattClient
import com.playbuddy.penbattery.bluetooth.PenGattClientTest
import com.playbuddy.penbattery.storage.HistoryStore
import com.playbuddy.penbattery.storage.SampleStore
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothDevice
import org.robolectric.shadows.ShadowBluetoothGatt

// Robolectric creates a new Application per test, while AndroidX's default factory
// can retain the previous one. Populate this Activity's store before its first onResume.
internal fun PenBatteryActivity.testViewModel(): PenBatteryViewModel {
    val factory = ViewModelProvider.AndroidViewModelFactory(application)
    val model = ViewModelProvider(this, factory)[PenBatteryViewModel::class.java]
    assertSame(RuntimeEnvironment.getApplication(), model.getApplication<Application>())
    return model
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, shadows = [PenGattClientTest.ReadGattShadow::class])
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PenBatteryActivityTest {
    @Test
    fun samplingSurvivesStopAndStopsWhenActivityIsDestroyed() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val adapter = app.getSystemService(BluetoothManager::class.java).adapter
        shadowOf(adapter).setEnabled(true)
        val address = TestFixtures.address(0x60)
        val device = adapter.getRemoteDevice(address)
        val paired: ShadowBluetoothDevice = Shadow.extract(device)
        paired.setName("Dell PN7522W")
        shadowOf(adapter).setBondedDevices(setOf(device))

        val characteristic = BluetoothGattCharacteristic(
            PenGattClient.CHR_LEVEL,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        paired.setGattConnectionInterceptor { gatt ->
            val shadow: ShadowBluetoothGatt = Shadow.extract(gatt)
            val service = BluetoothGattService(
                PenGattClient.SVC_BATTERY,
                BluetoothGattService.SERVICE_TYPE_PRIMARY,
            )
            service.addCharacteristic(characteristic)
            shadow.addDiscoverableService(service)
            shadow.gattCallback.onConnectionStateChange(
                gatt,
                BluetoothGatt.GATT_SUCCESS,
                BluetoothProfile.STATE_CONNECTED,
            )
        }

        val main = shadowOf(Looper.getMainLooper())
        val history = HistoryStore(app)
        val samples = SampleStore(app, history)
        val today = history.lastDays(1).first()
        history.record(address, 55)

        val controller = Robolectric.buildActivity(PenBatteryActivity::class.java).create()
        try {
            val viewModel = controller.get().testViewModel()
            controller.start().resume().visible().windowFocusChanged(true)
            main.idle()
            val gatt = paired.bluetoothGatts[0]
            val shadow: ShadowBluetoothGatt = Shadow.extract(gatt)
            waitUntil(main) {
                viewModel.ui.value.connection.todayReads == 1 &&
                    viewModel.ui.value.stats.recordedDays == 1
            }

            shadow.gattCallback.onCharacteristicRead(
                gatt,
                characteristic,
                byteArrayOf(100),
                BluetoothGatt.GATT_SUCCESS,
            )
            waitUntil(main) {
                history.get(address, today)?.pct == 100 && samples.count(address) == 1
            }

            controller.pause().stop()
            shadow.gattCallback.onCharacteristicChanged(gatt, characteristic, byteArrayOf(10))
            waitUntil(main) {
                history.get(address, today)?.pct == 10 && samples.sealed(address).size == 1
            }
            assertTrue(!shadow.isClosed)
            assertEquals(1, paired.bluetoothGatts.size)
            assertEquals(10, viewModel.ui.value.connection.pct)

            controller.destroy()
            main.idle()
            assertTrue(shadow.isClosed)
        } finally {
            if (!controller.get().isDestroyed) controller.destroy()
            main.idleFor(Duration.ofSeconds(1))
        }
    }

    private fun waitUntil(main: org.robolectric.shadows.ShadowLooper, condition: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (System.nanoTime() < deadline) {
            main.idle()
            if (condition()) return
            Thread.sleep(20)
        }
        assertTrue("Condition was not met before timeout", condition())
    }
}
