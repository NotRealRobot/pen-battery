package com.playbuddy.penbattery;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.UUID;

/** 一个固定设备的 GATT 会话。操作、回调、重试和超时都在主线程处理。 */
@SuppressLint("MissingPermission") // MainActivity 取得 BLUETOOTH_CONNECT 后才创建会话
public final class PenGatt {

    public interface Sink {
        void onPct(int pct, int sourceRes);
        void onStatus(int statusRes, Object... args);
        void onConnected(boolean connected);
        void onSubscription(boolean subscribed);
    }

    static final UUID SVC_BATTERY = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    static final UUID CHR_LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    static final long POLL_MS = 60_000L;
    static final long CONNECT_TIMEOUT_MS = 15_000L;
    static final long OP_TIMEOUT_MS = 5_000L;
    static final long CCCD_TIMEOUT_MS = 3_000L;
    /** 连续订阅失败到这个次数才降级为轮询；中间成功一次就重新计数。 */
    static final int MAX_SUBSCRIBE_FAILURES = 3;

    private enum Step { IDLE, CONNECT, DISCOVER, SUBSCRIBE, READ }

    private final Context context;
    private final BluetoothDevice device;
    private final Sink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::readNow;
    private final Runnable reconnect = this::connect;
    private final Runnable timeout = this::onTimeout;

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic level;
    private Step step = Step.IDLE;
    private boolean active;
    private boolean readOnly;
    private int subscribeFailures;
    private long connectedAt = -1;

    public PenGatt(Context context, BluetoothDevice device, Sink sink) {
        this.context = context.getApplicationContext();
        this.device = device;
        this.sink = sink;
    }

    void start() {
        if (active) return;
        active = true;
        connect();
    }

    void stop() {
        active = false;
        close();
    }

    private void connect() {
        if (!active || gatt != null) return;
        sink.onStatus(R.string.gatt_connecting);
        try {
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE);
            if (gatt == null) retry(BluetoothGatt.GATT_FAILURE);
            else await(Step.CONNECT, CONNECT_TIMEOUT_MS);
        } catch (SecurityException e) {
            permissionLost();
        }
    }

    private void close() {
        main.removeCallbacks(reconnect);
        main.removeCallbacks(poll);
        main.removeCallbacks(timeout);
        BluetoothGatt previous = gatt;
        gatt = null;
        level = null;
        step = Step.IDLE;
        connectedAt = -1;
        if (previous == null) return;
        try {
            previous.disconnect();
        } catch (SecurityException ignored) {
        } finally {
            try {
                previous.close();
            } catch (SecurityException ignored) {
            }
        }
    }

    private void retry(int status) {
        long delay = connectedAt >= 0 && SystemClock.elapsedRealtime() - connectedAt >= 60_000L
                ? 8_000L : 30_000L;
        disconnectWithStatus(R.string.gatt_disconnected, status);
        if (active) main.postDelayed(reconnect, delay);
    }

    private void disconnectWithStatus(int status, Object... args) {
        close();
        sink.onConnected(false);
        sink.onSubscription(false);
        sink.onStatus(status, args);
    }

    private void permissionLost() {
        active = false;
        disconnectWithStatus(R.string.gatt_no_perm);
    }

    private void await(Step operation, long delay) {
        step = operation;
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, delay);
    }

    private void onTimeout() {
        Log.i("PenBattery", "GATT 操作超时：" + step);
        // CCCD 可能仍占着 Android 的操作队列；只记一次失败，连续失败够多才降级为轮询。
        if (step == Step.SUBSCRIBE) subscribeFailed();
        retry(BluetoothGatt.GATT_FAILURE);
    }

    private void subscribeFailed() {
        subscribeFailures++;
        if (subscribeFailures >= MAX_SUBSCRIBE_FAILURES && !readOnly) {
            readOnly = true;
            Log.i("PenBattery", "订阅连续失败 " + subscribeFailures + " 次，本次进程降级为轮询");
        }
    }

    void readNow() {
        if (!active) return;
        if (gatt == null) {
            if (!main.hasCallbacks(reconnect)) connect();
            return;
        }
        if (step != Step.IDLE || level == null) return;
        main.removeCallbacks(poll);
        try {
            if (gatt.readCharacteristic(level)) await(Step.READ, OP_TIMEOUT_MS);
            else main.postDelayed(poll, POLL_MS);
        } catch (SecurityException e) {
            permissionLost();
        }
    }

    private void beginReading() {
        main.removeCallbacks(timeout);
        step = Step.IDLE;
        readNow();
    }

    private void dispatch(BluetoothGatt source, Runnable action) {
        // 检查必须在主线程实际处理回调时执行，队列里的回调可能跨过 stop/start。
        main.post(() -> {
            if (!active || source != gatt) return;
            try {
                action.run();
            } catch (SecurityException e) {
                permissionLost();
            }
        });
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt source, int status, int state) {
            dispatch(source, () -> {
                if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                    retry(status);
                } else if (state == BluetoothProfile.STATE_CONNECTED && step == Step.CONNECT) {
                    connectedAt = SystemClock.elapsedRealtime();
                    sink.onConnected(true);
                    sink.onStatus(R.string.gatt_discovering);
                    if (source.discoverServices()) await(Step.DISCOVER, OP_TIMEOUT_MS);
                    else retry(BluetoothGatt.GATT_FAILURE);
                }
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt source, int status) {
            dispatch(source, () -> {
                if (step != Step.DISCOVER) return;
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    retry(status);
                    return;
                }
                BluetoothGattService battery = source.getService(SVC_BATTERY);
                if (battery == null) {
                    disconnectWithStatus(R.string.gatt_no_service);
                    return;
                }
                level = battery.getCharacteristic(CHR_LEVEL);
                if (level == null) {
                    disconnectWithStatus(R.string.gatt_no_char);
                    return;
                }
                if (readOnly) {
                    beginReading();
                    return;
                }
                BluetoothGattDescriptor descriptor = level.getDescriptor(CCCD);
                if (descriptor == null) {
                    // 没有 CCCD ⇒ 这张特征永远订阅不上，不必再重试
                    readOnly = true;
                    beginReading();
                    return;
                }
                if (source.setCharacteristicNotification(level, true)) {
                    int result = source.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    if (result == BluetoothStatusCodes.SUCCESS) {
                        sink.onStatus(R.string.gatt_subscribing);
                        await(Step.SUBSCRIBE, CCCD_TIMEOUT_MS);
                        return;
                    }
                }
                subscribeFailed();
                beginReading();
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt source, BluetoothGattDescriptor descriptor, int status) {
            dispatch(source, () -> {
                if (step != Step.SUBSCRIBE || descriptor != level.getDescriptor(CCCD)) return;
                boolean success = status == BluetoothGatt.GATT_SUCCESS;
                sink.onSubscription(success);
                if (success) subscribeFailures = 0;
                else subscribeFailed();
                beginReading();
            });
        }

        @Override public void onCharacteristicRead(BluetoothGatt source, BluetoothGattCharacteristic characteristic,
                                                   byte[] value, int status) {
            dispatch(source, () -> {
                if (step != Step.READ || characteristic != level) return;
                main.removeCallbacks(timeout);
                step = Step.IDLE;
                if (status == BluetoothGatt.GATT_SUCCESS && deliver(value, R.string.src_read)) {
                    sink.onStatus(R.string.gatt_ready);
                }
                main.postDelayed(poll, POLL_MS);
            });
        }

        @Override public void onCharacteristicChanged(BluetoothGatt source, BluetoothGattCharacteristic characteristic,
                                                      byte[] value) {
            dispatch(source, () -> {
                if (characteristic == level && deliver(value, R.string.src_notify)) {
                    sink.onStatus(R.string.gatt_ready);
                }
            });
        }
    };

    private boolean deliver(byte[] value, int sourceRes) {
        if (value == null || value.length != 1) return false;
        int pct = Byte.toUnsignedInt(value[0]);
        if (pct > 100) return false;
        sink.onPct(pct, sourceRes);
        return true;
    }
}
