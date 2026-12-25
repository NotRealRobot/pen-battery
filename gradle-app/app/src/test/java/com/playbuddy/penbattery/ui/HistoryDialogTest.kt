package com.playbuddy.penbattery.ui

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.TestFixtures
import com.playbuddy.penbattery.bluetooth.PenGattClient
import com.playbuddy.penbattery.bluetooth.PenGattClientTest
import com.playbuddy.penbattery.storage.HistoryStore
import com.playbuddy.penbattery.storage.SampleStore
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothDevice
import org.robolectric.shadows.ShadowDialog

/** Uses the real Activity, Compose dialog and confirmation button with artificial BLE devices. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w800dp-h1600dp-mdpi",
    shadows = [PenGattClientTest.ReadGattShadow::class])
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class HistoryDialogTest {
    private val main get() = shadowOf(Looper.getMainLooper())

    private fun nodes(view: View): List<SemanticsNode> = buildList {
        fun collect(node: SemanticsNode) {
            add(node)
            node.children.forEach(::collect)
        }
        fun visit(v: View) {
            if (v is RootForTest) collect(v.semanticsOwner.rootSemanticsNode)
            else if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i))
        }
        visit(view)
    }

    private fun click(view: View, label: String) {
        main.idleFor(Duration.ofMillis(40))
        val all = nodes(view)
        val node = all.firstOrNull { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true &&
                n.config.getOrNull(SemanticsActions.OnClick)?.action != null
        } ?: error("No button for $label. Texts: " + all.mapNotNull { it.config.getOrNull(SemanticsProperties.Text) })
        check(node.config.getOrNull(SemanticsProperties.Disabled) == null)
        check(node.config[SemanticsActions.OnClick].action!!.invoke())
        main.idleFor(Duration.ofMillis(140))
    }

    private fun until(label: String, check: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos()
        while (System.nanoTime() < deadline) {
            main.idle()
            if (check()) return
            Thread.sleep(20)
        }
        error("Timeout waiting for $label")
    }

    @Test fun longPairedDeviceListScrollsToTheLastChoice() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val adapter = app.getSystemService(BluetoothManager::class.java).adapter
        shadowOf(adapter).setEnabled(true)
        val devices = (1..40).map { n ->
            adapter.getRemoteDevice(TestFixtures.address(n)).also {
                Shadow.extract<ShadowBluetoothDevice>(it).setName("Device $n")
            }
        }.toSet()
        shadowOf(adapter).setBondedDevices(devices)
        val controller = Robolectric.buildActivity(PenBatteryActivity::class.java).create()
        try {
            val vm = controller.get().testViewModel()
            controller.start().resume().visible().windowFocusChanged(true)
            vm.openDevicePicker()
            main.idleFor(Duration.ofMillis(300))
            val root = checkNotNull(ShadowDialog.getLatestDialog()?.window).decorView
            val list = nodes(root).first { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
            val axis = list.config[SemanticsProperties.VerticalScrollAxisRange]
            assertTrue(axis.maxValue() > 0f)
            assertTrue(list.config[SemanticsActions.ScrollBy].action!!.invoke(0f, axis.maxValue()))
            main.idleFor(Duration.ofSeconds(1))
            assertTrue(axis.value() > 0f)
            val last = vm.ui.value.deviceChoices!!.last()
            click(root, last.label)
            assertEquals(last.address, vm.ui.value.connection.targetAddress)
        } finally {
            controller.pause().stop().destroy()
            main.idle()
        }
    }

    @Test fun openDialogCannotDeleteNewlySelectedPensHistory() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val adapter = app.getSystemService(BluetoothManager::class.java).adapter
        shadowOf(adapter).setEnabled(true)
        val a = TestFixtures.address(0x41)
        val b = TestFixtures.address(0x42)
        val first = adapter.getRemoteDevice(a)
        val second = adapter.getRemoteDevice(b)
        Shadow.extract<ShadowBluetoothDevice>(first).setName("Dell PN7522W A")
        val paired = Shadow.extract<ShadowBluetoothDevice>(second)
        paired.setName("Dell PN7522W B")
        shadowOf(adapter).setBondedDevices(setOf(first))
        val ch = BluetoothGattCharacteristic(PenGattClient.CHR_LEVEL,
            BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ)
        paired.setGattConnectionInterceptor { link ->
            val g = Shadow.extract<PenGattClientTest.ReadGattShadow>(link)
            val service = BluetoothGattService(PenGattClient.SVC_BATTERY, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            service.addCharacteristic(ch)
            g.addDiscoverableService(service)
            g.gattCallback.onConnectionStateChange(link, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        }
        val daily = HistoryStore(app)
        val samples = SampleStore(app, daily)
        for ((address, percent) in listOf(a to 100, a to 9, b to 80)) {
            daily.record(address, percent)
            samples.record(address, percent)
        }
        val controller = Robolectric.buildActivity(PenBatteryActivity::class.java).create()
        try {
            val activity = controller.get()
            val vm = activity.testViewModel()
            vm.setTab(AppTab.History)
            until("original history") { vm.ui.value.history?.displayAddress == a }
            // Select the page before first layout to avoid driving a navigation animation.
            controller.start().resume().visible().windowFocusChanged(true)
            main.idleFor(Duration.ofMillis(150))
            val view = activity.window.decorView
            val width = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
            val height = View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY)
            view.measure(width, height)
            view.layout(0, 0, 800, 1600)
            main.idleFor(Duration.ofMillis(100))
            click(activity.window.decorView, activity.getString(R.string.btn_clear))
            val dialog = checkNotNull(ShadowDialog.getLatestDialog())
            check(dialog.isShowing && vm.ui.value.history?.displayAddress == a)
            val root = checkNotNull(dialog.window).decorView
            val title = activity.getString(R.string.dlg_clear_title)
            check(nodes(root).any { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == title } == true })
            shadowOf(adapter).setBondedDevices(setOf(second))
            app.sendBroadcast(Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
            main.idle()
            check(vm.ui.value.connection.targetAddress == b)
            val link = paired.bluetoothGatts.last()
            val g = Shadow.extract<PenGattClientTest.ReadGattShadow>(link)
            g.gattCallback.onCharacteristicRead(link, ch, byteArrayOf(79), BluetoothGatt.GATT_SUCCESS)
            until("new history and persisted reading") {
                vm.ui.value.history?.displayAddress == b && vm.ui.value.connection.pct == 79 &&
                    daily.get(b, daily.lastDays(1).first())?.pct == 79 && samples.count(b) == 2
            }
            main.idleFor(Duration.ofMillis(200))
            assertFalse("The confirmation still targets the old scope", dialog.isShowing)
            assertEquals(2, samples.count(a))
            assertEquals(1, daily.countDays(a))
            assertEquals("Confirming an action opened on A deleted B", 2, samples.count(b))
            assertEquals(1, daily.countDays(b))
        } finally {
            controller.pause().stop().destroy()
            main.idle()
        }
    }
}
