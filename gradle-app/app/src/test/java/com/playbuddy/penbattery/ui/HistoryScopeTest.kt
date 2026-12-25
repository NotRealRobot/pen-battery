package com.playbuddy.penbattery.ui

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import com.playbuddy.penbattery.bluetooth.PenGattClient
import com.playbuddy.penbattery.bluetooth.PenGattClientTest
import android.os.Looper
import com.playbuddy.penbattery.TestFixtures
import com.playbuddy.penbattery.storage.HistoryStore
import com.playbuddy.penbattery.storage.PenTargetStore
import com.playbuddy.penbattery.storage.SampleStore
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothDevice

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, shadows = [PenGattClientTest.ReadGattShadow::class])
@LooperMode(LooperMode.Mode.PAUSED)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class HistoryScopeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val adapter get() = app.getSystemService(BluetoothManager::class.java).adapter
    private val main get() = shadowOf(Looper.getMainLooper())
    private val a = TestFixtures.address(0x21)
    private val b = TestFixtures.address(0x22)
    private val daily get() = HistoryStore(app)
    private val samples get() = SampleStore(app, daily)

    private fun named(address: String, name: String = "Dell PN7522W"): BluetoothDevice {
        val device = adapter.getRemoteDevice(address)
        Shadow.extract<ShadowBluetoothDevice>(device).setName(name)
        return device
    }

    @Before fun prepare() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setEnabled(true)
        shadowOf(adapter).setBondedDevices(setOf(named(a)))
        for ((address, percent) in listOf(a to 55, b to 80)) {
            daily.record(address, percent)
            samples.record(address, percent)
        }
    }

    @Test fun bondChangeRebindsHistoryBeforeNewReading() {
        val vm = PenBatteryViewModel(app, Dispatchers.Unconfined)
        vm.setTab(AppTab.History)
        main.idle()
        assertEquals(a, vm.ui.value.history?.displayAddress)
        shadowOf(adapter).setBondedDevices(setOf(named(b)))
        vm.onBluetoothStateChanged()
        main.idle()
        assertEquals(b, vm.ui.value.connection.targetAddress)
        assertEquals(b, vm.ui.value.history?.displayAddress)
    }

    @Test fun backgroundRefreshCannotOverwriteTheNewSelectionOrClearTheOldPen() {
        val io = ControlledIO()
        val vm = PenBatteryViewModel(app, io)
        io.onMain()
        main.idle()
        assertNull(vm.ui.value.history)
        vm.setTab(AppTab.History)
        io.onMain()
        assertEquals(a, vm.ui.value.history?.displayAddress)
        vm.setTab(AppTab.History)
        // A's result is ready on a worker but its main-thread continuation has not run.
        io.onWorker()
        shadowOf(adapter).setBondedDevices(setOf(named(a), named(b)))
        vm.pickDevice(b)
        io.onMain()
        assertEquals(b, vm.ui.value.history?.displayAddress)
        main.idle()
        val state = vm.ui.value
        assertEquals(b, state.connection.targetAddress)
        assertEquals(1, daily.countDays(a))
        assertEquals(1, samples.count(a))
        assertEquals(b, state.history?.displayAddress)
    }

    @Test fun aClearConfirmationCannotFollowASwitchToAnotherPen() {
        val vm = PenBatteryViewModel(app, Dispatchers.Unconfined)
        vm.setTab(AppTab.History)
        main.idle()
        val seenAtDialogOpen = vm.ui.value.history?.displayAddress
        assertEquals(a, seenAtDialogOpen)
        val original = requireNotNull(vm.ui.value.historyTarget)
        val next = named(b)
        val paired = Shadow.extract<ShadowBluetoothDevice>(next)
        val characteristic = BluetoothGattCharacteristic(
            PenGattClient.CHR_LEVEL,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        paired.setGattConnectionInterceptor { link ->
            val g = Shadow.extract<PenGattClientTest.ReadGattShadow>(link)
            val service = BluetoothGattService(PenGattClient.SVC_BATTERY, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            service.addCharacteristic(characteristic)
            g.addDiscoverableService(service)
            g.gattCallback.onConnectionStateChange(link, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        }
        shadowOf(adapter).setBondedDevices(setOf(next))
        vm.onBluetoothStateChanged()
        main.idle()
        val link = paired.bluetoothGatts.last()
        val g = Shadow.extract<PenGattClientTest.ReadGattShadow>(link)
        g.gattCallback.onCharacteristicRead(link, characteristic, byteArrayOf(79), BluetoothGatt.GATT_SUCCESS)
        main.idle()
        assertEquals(79, vm.ui.value.connection.pct)
        assertEquals(b, vm.ui.value.history?.displayAddress)
        vm.clearDisplayedHistory(original)
        main.idle()
        assertEquals(1, daily.countDays(b))
    }

    @Test fun returningToTheSamePenStillInvalidatesTheOldConfirmation() {
        val vm = PenBatteryViewModel(app, Dispatchers.Unconfined)
        vm.setTab(AppTab.History)
        val original = requireNotNull(vm.ui.value.historyTarget)
        shadowOf(adapter).setBondedDevices(setOf(named(a), named(b)))
        vm.pickDevice(b)
        vm.pickDevice(a)
        vm.clearDisplayedHistory(original)
        main.idle()
        assertEquals(1, samples.count(a))
        vm.clearDisplayedHistory(requireNotNull(vm.ui.value.historyTarget))
        main.idle()
        assertEquals(0, samples.count(a))
        assertEquals(1, samples.count(b))
    }

    @Test fun unsupportedSelectionDoesNotHideAllPreviouslyRecordedData() {
        val vm = PenBatteryViewModel(app, Dispatchers.Unconfined)
        vm.setTab(AppTab.History)
        main.idle()
        assertEquals(55, vm.ui.value.history?.points?.single()?.pct)
        val other = named(TestFixtures.address(0x23), "My headphones")
        shadowOf(adapter).setBondedDevices(setOf(named(a), other))
        vm.pickDevice(other.address)
        main.idle()
        assertTrue(vm.ui.value.connection.shouldMask)
        assertEquals(1, daily.countDays(a))
        assertEquals(a, vm.ui.value.history?.displayAddress)
    }

    @Test fun sameAddressCanRecoverWhenSupportedModelNameBecomesAvailable() {
        val device = named(a, "Dell Pen")
        shadowOf(adapter).setBondedDevices(setOf(device))
        val store = PenTargetStore(app)
        assertEquals(a, store.resolve())
        assertFalse(store.isSupported())
        Shadow.extract<ShadowBluetoothDevice>(device).setName("Dell PN7522W")
        assertEquals("Dell PN7522W", device.name)
        assertEquals(a, store.resolve())
        assertTrue(store.isSupported())
    }

    @Test fun archivedPensCanBeViewedWithoutChangingTheLiveConnection() {
        val vm = PenBatteryViewModel(app, Dispatchers.Unconfined)
        vm.setTab(AppTab.History)
        main.idle()
        assertTrue(b in vm.ui.value.savedPens)
        vm.browseHistory(b)
        main.idle()
        assertEquals(a, vm.ui.value.connection.targetAddress)
        assertEquals(b, vm.ui.value.history?.displayAddress)
        val saved = requireNotNull(vm.ui.value.historyTarget)
        vm.startCycle(saved)
        main.idle()
        assertEquals(-1L, samples.cycle(b).startTs)
        vm.browseHistory(a)
        vm.clearDisplayedHistory(saved)
        main.idle()
        assertEquals(1, samples.count(b))
    }

    @Test fun batteryAndAboutDoNotLoadOrKeepHistoryGroups() {
        val vm = PenBatteryViewModel(app, Dispatchers.Unconfined)
        main.idle()
        assertNull(vm.ui.value.history)
        vm.setTab(AppTab.History)
        assertNotNull(vm.ui.value.history)
        val old = requireNotNull(vm.ui.value.historyTarget)
        vm.setTab(AppTab.About)
        assertNull(vm.ui.value.history)
        vm.setTab(AppTab.History)
        vm.clearDisplayedHistory(old)
        assertEquals(1, samples.count(a))
    }

    @Test fun legacyToggleInvalidatesThePreviousPenAndLegacyConfirmations() {
        daily.record(null, 66)
        samples.record(null, 66)
        val vm = PenBatteryViewModel(app, Dispatchers.Unconfined)
        vm.setTab(AppTab.History)
        val pen = requireNotNull(vm.ui.value.historyTarget)
        vm.toggleLegacyHistory()
        val legacy = requireNotNull(vm.ui.value.historyTarget)
        assertNull(legacy.address)
        assertTrue(vm.ui.value.history!!.showLegacy)
        vm.clearDisplayedHistory(pen)
        vm.toggleLegacyHistory()
        vm.clearDisplayedHistory(legacy)
        assertEquals(1, samples.count(null))
        assertEquals(1, samples.count(a))
        vm.toggleLegacyHistory()
        vm.clearDisplayedHistory(requireNotNull(vm.ui.value.historyTarget))
        assertEquals(0, samples.count(null))
        assertEquals(1, samples.count(a))
    }

    @Test fun manualSelectionPersistsWhenAnotherSupportedPenAppears() {
        val store = PenTargetStore(app)
        assertTrue(store.pick(named(a)))
        shadowOf(adapter).setBondedDevices(setOf(named(a), named(b)))
        assertEquals(a, store.resolve())
        assertEquals(a, store.historyAddress())
    }

    private class ControlledIO : CoroutineDispatcher() {
        private val tasks = java.util.concurrent.LinkedBlockingQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { tasks.add(block) }
        fun onMain() = tasks.remove().run()
        fun onWorker() {
            val action = tasks.remove()
            val thread = Thread(action)
            thread.start()
            thread.join(12_000L)
            check(!thread.isAlive)
        }
    }
}
