package com.playbuddy.penbattery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowBluetoothDevice;
import org.robolectric.shadows.ShadowBluetoothGatt;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, shadows = PenGattTest.ReadGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class PenGattTest {
    private final List<Integer> levels = new ArrayList<>();
    private final List<Integer> statuses = new ArrayList<>();
    private ShadowBluetoothDevice deviceShadow;
    private BluetoothGattCharacteristic level;
    private ShadowLooper main;
    private PenGatt session;

    @Before public void setUp() {
        BluetoothDevice device = ShadowBluetoothDevice.newInstance(Fixtures.address(0x60));
        deviceShadow = Shadow.extract(device);
        main = shadowOf(Looper.getMainLooper());
        level = new BluetoothGattCharacteristic(PenGatt.CHR_LEVEL, BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ);
        deviceShadow.setGattConnectionInterceptor(gatt -> {
            ShadowBluetoothGatt shadow = Shadow.extract(gatt);
            BluetoothGattService service = new BluetoothGattService(PenGatt.SVC_BATTERY,
                    BluetoothGattService.SERVICE_TYPE_PRIMARY);
            service.addCharacteristic(level);
            shadow.addDiscoverableService(service);
            shadow.getGattCallback().onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS,
                    BluetoothProfile.STATE_CONNECTED);
        });
        session = new PenGatt(RuntimeEnvironment.getApplication(), device, new PenGatt.Sink() {
            @Override public void onPct(int pct, int sourceRes) { levels.add(pct); }
            @Override public void onStatus(int statusRes, Object... args) { statuses.add(statusRes); }
            @Override public void onConnected(boolean connected) { }
            @Override public void onSubscription(boolean subscribed) { }
        });
    }

    @Test public void stoppedConnectionCannotDeliverQueuedValuesOrRetryAfterRestart() {
        session.start();
        main.idle();
        BluetoothGatt first = gatt(0);
        ReadGattShadow old = Shadow.extract(first);
        old.getGattCallback().onConnectionStateChange(first, BluetoothGatt.GATT_FAILURE,
                BluetoothProfile.STATE_DISCONNECTED);
        main.idle();
        old.getGattCallback().onCharacteristicChanged(first, level, new byte[]{47});
        session.stop();
        session.start();
        main.idle();

        BluetoothGatt second = gatt(1);
        finishRead(second, 63);
        main.idleFor(Duration.ofSeconds(30));

        assertEquals(List.of(63), levels);
        assertEquals(2, deviceShadow.getBluetoothGatts().size());
        assertTrue(old.isClosed());
    }

    @Test public void readTimeoutReleasesTheConnectionAndPollingResumesAfterRetry() {
        session.start();
        main.idle();
        BluetoothGatt first = gatt(0);
        ReadGattShadow old = Shadow.extract(first);
        assertEquals(1, old.reads);
        session.start();
        session.readNow();
        assertEquals(1, old.reads);
        assertEquals(1, deviceShadow.getBluetoothGatts().size());

        main.idleFor(Duration.ofMillis(PenGatt.OP_TIMEOUT_MS));
        assertTrue(old.isClosed());
        assertEquals(Integer.valueOf(R.string.gatt_disconnected), statuses.get(statuses.size() - 1));

        main.idleFor(Duration.ofSeconds(30));
        BluetoothGatt second = gatt(1);
        ReadGattShadow fresh = Shadow.extract(second);
        assertEquals(1, fresh.reads);
        finishRead(second, 62);
        main.idleFor(Duration.ofMillis(PenGatt.POLL_MS));
        assertEquals(2, fresh.reads);
        assertEquals(List.of(62), levels);
    }

    @Test public void invalidReadingsAreNotDelivered() {
        session.start();
        main.idle();
        BluetoothGatt active = gatt(0);
        finishRead(active, 255);
        ReadGattShadow shadow = Shadow.extract(active);
        shadow.getGattCallback().onCharacteristicChanged(active, level, new byte[]{20, 30});
        shadow.getGattCallback().onCharacteristicChanged(active, level, new byte[]{0});
        main.idle();
        assertEquals(List.of(0), levels);
    }

    @Test public void subscribeDegradesToPollingOnlyAfterConsecutiveFailures() {
        BluetoothDevice device = ShadowBluetoothDevice.newInstance(Fixtures.address(0x61));
        ShadowBluetoothDevice shadowDevice = Shadow.extract(device);
        BluetoothGattCharacteristic notifiable = new BluetoothGattCharacteristic(PenGatt.CHR_LEVEL,
                BluetoothGattCharacteristic.PROPERTY_READ | BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ);
        notifiable.addDescriptor(new BluetoothGattDescriptor(PenGatt.CCCD,
                BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
        shadowDevice.setGattConnectionInterceptor(gatt -> {
            ShadowBluetoothGatt shadow = Shadow.extract(gatt);
            shadow.allowCharacteristicNotification(notifiable);
            BluetoothGattService service = new BluetoothGattService(PenGatt.SVC_BATTERY,
                    BluetoothGattService.SERVICE_TYPE_PRIMARY);
            service.addCharacteristic(notifiable);
            shadow.addDiscoverableService(service);
            shadow.getGattCallback().onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS,
                    BluetoothProfile.STATE_CONNECTED);
        });
        PenGatt degrading = new PenGatt(RuntimeEnvironment.getApplication(), device, new PenGatt.Sink() {
            @Override public void onPct(int pct, int sourceRes) { }
            @Override public void onStatus(int statusRes, Object... args) { statuses.add(statusRes); }
            @Override public void onConnected(boolean connected) { }
            @Override public void onSubscription(boolean subscribed) { }
        });
        degrading.start();
        main.idle();

        for (int attempt = 1; attempt <= PenGatt.MAX_SUBSCRIBE_FAILURES; attempt++) {
            assertEquals(attempt, count(statuses, R.string.gatt_subscribing));
            // 一次 3s 订阅超时 + 30s 退避重连 + 余量；idle 之后下一轮订阅应已发出
            main.idleFor(Duration.ofSeconds(40));
        }

        // 已降级：第 N+1 次连接直接读取，不再订阅；但连接本身仍然成功建立
        assertEquals(PenGatt.MAX_SUBSCRIBE_FAILURES, count(statuses, R.string.gatt_subscribing));
        assertEquals(PenGatt.MAX_SUBSCRIBE_FAILURES + 1, shadowDevice.getBluetoothGatts().size());
        BluetoothGatt last = shadowDevice.getBluetoothGatts().get(PenGatt.MAX_SUBSCRIBE_FAILURES);
        ReadGattShadow lastShadow = Shadow.extract(last);
        assertEquals(1, lastShadow.reads);
    }

    private static int count(List<Integer> values, int value) {
        int n = 0;
        for (int v : values) if (v == value) n++;
        return n;
    }

    private BluetoothGatt gatt(int index) {
        return deviceShadow.getBluetoothGatts().get(index);
    }

    private void finishRead(BluetoothGatt gatt, int pct) {
        ReadGattShadow shadow = Shadow.extract(gatt);
        shadow.getGattCallback().onCharacteristicRead(gatt, level, new byte[]{(byte) pct},
                BluetoothGatt.GATT_SUCCESS);
        main.idle();
    }

    @Implements(BluetoothGatt.class)
    public static class ReadGattShadow extends ShadowBluetoothGatt {
        int reads;

        @Implementation protected boolean readCharacteristic(BluetoothGattCharacteristic characteristic) {
            reads++;
            return true;
        }

        /** 不回 onDescriptorWrite：模拟 CCCD 写下去后石沉大海（真机上就是 3s 超时路径） */
        @Implementation protected int writeDescriptor(BluetoothGattDescriptor descriptor, byte[] value) {
            return 0;
        }
    }
}
