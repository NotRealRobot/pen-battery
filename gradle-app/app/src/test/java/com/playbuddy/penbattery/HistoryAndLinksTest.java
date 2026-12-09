package com.playbuddy.penbattery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Looper;
import android.text.Layout;
import android.text.Spannable;
import android.text.style.ClickableSpan;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.github.mikephil.charting.charts.LineChart;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowBluetoothDevice;
import org.robolectric.shadows.ShadowBluetoothGatt;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, shadows = PenGattTest.ReadGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HistoryAndLinksTest {
    @Test public void linkSupportsAccessibilityAndKeyboardAndOnlyRespondsToTouchOnItsText() {
        Context theme = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_PenBattery);
        TextView view = new TextView(theme);
        FrameLayout root = new FrameLayout(theme);
        root.addView(view, new FrameLayout.LayoutParams(600, 150));
        AtomicInteger calls = new AtomicInteger();
        Links.bind(view, "Status", "Open", Links.INLINE, calls::incrementAndGet);
        assertTrue(view.isFocusable());
        root.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(150, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 600, 150);

        Spannable text = (Spannable) view.getText();
        ClickableSpan span = text.getSpans(0, text.length(), ClickableSpan.class)[0];
        span.onClick(view);
        assertTrue(view.getMovementMethod().onKeyDown(view, text, KeyEvent.KEYCODE_ENTER,
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)));
        assertEquals(2, calls.get());

        Layout layout = view.getLayout();
        float y = (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f;
        float linkX = layout.getPrimaryHorizontal(text.getSpanStart(span) + 1);
        float statusX = layout.getPrimaryHorizontal(1);
        tap(view, text, statusX, statusX, y);
        tap(view, text, statusX, linkX, y);
        assertEquals(2, calls.get());
        tap(view, text, linkX, linkX, y);
        assertEquals(3, calls.get());

        Links.plain(view, "Inactive");
        assertFalse(view.isFocusable());
    }

    @Test public void historyRefreshesAfterASampleAndSamplingContinuesWhenActivityStops() {
        Application app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT);
        BluetoothAdapter adapter = app.getSystemService(BluetoothManager.class).getAdapter();
        shadowOf(adapter).setEnabled(true);
        String address = Fixtures.address(0x60);
        BluetoothDevice device = adapter.getRemoteDevice(address);
        ShadowBluetoothDevice paired = Shadow.extract(device);
        paired.setName("Dell PN7522W");
        shadowOf(adapter).setBondedDevices(Set.of(device));
        BluetoothGattCharacteristic characteristic = new BluetoothGattCharacteristic(PenGatt.CHR_LEVEL,
                BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ);
        paired.setGattConnectionInterceptor(gatt -> {
            ShadowBluetoothGatt shadow = Shadow.extract(gatt);
            BluetoothGattService service = new BluetoothGattService(PenGatt.SVC_BATTERY,
                    BluetoothGattService.SERVICE_TYPE_PRIMARY);
            service.addCharacteristic(characteristic);
            shadow.addDiscoverableService(service);
            shadow.getGattCallback().onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS,
                    BluetoothProfile.STATE_CONNECTED);
        });

        ShadowLooper main = shadowOf(Looper.getMainLooper());
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            BottomNavigationView nav = activity.findViewById(R.id.nav);
            nav.setSelectedItemId(R.id.nav_history);
            main.idle();
            LineChart chart = activity.findViewById(R.id.trend);
            assertTrue(chart.isEmpty());

            BluetoothGatt gatt = paired.getBluetoothGatts().get(0);
            ShadowBluetoothGatt shadow = Shadow.extract(gatt);
            shadow.getGattCallback().onCharacteristicRead(gatt, characteristic, new byte[]{100},
                    BluetoothGatt.GATT_SUCCESS);
            main.idleFor(Duration.ofMillis(300));
            assertEquals(1, chart.getData().getEntryCount());
            assertEquals(100f, chart.getData().getDataSetByIndex(0).getEntryForIndex(0).getY(), 0f);

            controller.pause().stop();
            shadow.getGattCallback().onCharacteristicChanged(gatt, characteristic, new byte[]{10});
            main.idleFor(Duration.ofMillis(300));
            // 退到后台/锁屏不断开会话：通知仍要落库，历史页回来时能看到
            assertFalse(shadow.isClosed());
            assertEquals(1, paired.getBluetoothGatts().size());
            assertEquals(10, History.get(app, address, History.lastDays(1)[0]).pct);
            assertEquals(1, Samples.sealed(app, address).size());

            controller.destroy();
            main.idle();
            assertTrue(shadow.isClosed());
        }
    }

    private static void tap(TextView view, Spannable text, float startX, float endX, float y) {
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, startX, y, 0);
        MotionEvent up = MotionEvent.obtain(0, 20, MotionEvent.ACTION_UP, endX, y, 0);
        try {
            view.getMovementMethod().onTouchEvent(view, text, down);
            view.getMovementMethod().onTouchEvent(view, text, up);
        } finally {
            down.recycle();
            up.recycle();
        }
    }
}
