package com.playbuddy.penbattery;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 电量目标的来源：系统已配对列表，运行时解析，本地记住用户的选择。
 *
 * ★ 为什么不再用编译期常量：APK 里的字符串常量藏不住（实测 `classes.dex` 明文可见），
 *   而且写死地址意味着别人装了也用不了。
 * ★ 实测依据（真机：MIUI 14 / Android 13）：MIUI 14 / Android 13 上 `getBondedDevices()` 能看到这支笔，
 *   名字就是 `Dell PN7522W`、type=LE、已配对，所需权限只有 `BLUETOOTH_CONNECT`（本 App 已声明并已授予）。
 */
public final class PenTarget {

    private static final String PREFS = "pen_target";
    private static final String K_MAC = "mac";
    private static final String K_NAME = "name";
    private static final String K_MANUAL = "manual";

    /** 名字关键字（小写包含匹配）。列表里只有耳机和笔时，这一步就能定下来。 */
    private static final String[] KEYS = {"pn7522", "pen", "stylus", "wacom", "dell"};
    /** 唯一经过实测验证的型号。所有结论都来自这支笔 ⇒ 决定各页要不要遮罩 */
    private static final String MODEL = "PN7522";


    private PenTarget() { }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 当前目标是不是本应用适配的型号 */
    public static boolean isSupported(Context c) {
        return isSupportedName(name(c));
    }

    private static boolean isSupportedName(String name) {
        return name.toUpperCase(Locale.ROOT).contains(MODEL);
    }

    /** null 是升级前未按设备区分的历史。 */
    static String historyAddress(Context c) {
        return isSupported(c) ? address(c) : null;
    }

    static String storageSuffix(String address) {
        return address == null ? "" : "_" + address.toUpperCase(Locale.ROOT).replace(':', '_');
    }

    public static String address(Context c) {
        String m = sp(c).getString(K_MAC, null);
        return (m == null || m.isEmpty()) ? null : m;
    }

    public static String name(Context c) {
        return sp(c).getString(K_NAME, "");
    }

    private static void save(Context c, String mac, String name, boolean manual) {
        sp(c).edit().putString(K_MAC, mac).putString(K_NAME, name).putBoolean(K_MANUAL, manual).apply();
    }

    /** 忘了写错、想换一支笔 */
    public static void clear(Context c) {
        sp(c).edit().clear().apply();
    }

    /** 系统里已配对的候选设备；权限被收回或蓝牙未开时返回空表 */
    public static List<BluetoothDevice> candidates(Context c) {
        List<BluetoothDevice> out = new ArrayList<>();
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null || !a.isEnabled()) return out;
        try {
            java.util.Set<BluetoothDevice> bonded = a.getBondedDevices();
            if (bonded != null) out.addAll(bonded);
        } catch (SecurityException e) {
            // BLUETOOTH_CONNECT 被用户收回 ⇒ 没有候选，由调用方给提示
        }
        return out;
    }

    /**
     * 只认名字关键字。**故意不做**"列表里只有一台就用它"那种兜底 ——
     * 猜错的代价是连着别人的设备读不到东西、界面却显示"已选中"，比让用户点一次选择框难查得多。
     */
    private static BluetoothDevice autoSelect(List<BluetoothDevice> devices) {
        List<String> names = new ArrayList<>(devices.size());
        for (BluetoothDevice device : devices) names.add(safeName(device));
        int index = autoSelectIndex(names);
        return index < 0 ? null : devices.get(index);
    }

    static int autoSelectIndex(List<String> names) {
        int supported = -1;
        int match = -1;
        int matches = 0;
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            if (isSupportedName(name)) {
                if (supported >= 0) return -1;
                supported = i;
            }
            String lower = name.toLowerCase(Locale.ROOT);
            for (String key : KEYS) {
                if (lower.contains(key)) {
                    match = i;
                    matches++;
                    break;
                }
            }
        }
        return supported >= 0 ? supported : (matches == 1 ? match : -1);
    }

    /** 设备地址（权限被收回时返回空串）——界面比对"当前选中"用 */
    public static String addressOf(BluetoothDevice d) { return safeAddr(d); }

    /**
     * 保留仍配对的手选设备或受支持设备。升级前可能自动记住了其他设备，需要重新匹配。
     */
    public static String resolve(Context c) {
        String saved = address(c);
        List<BluetoothDevice> devices = candidates(c);
        if (saved != null) {
            for (BluetoothDevice device : devices) {
                if (saved.equals(safeAddr(device)) && (isSupported(c) || sp(c).getBoolean(K_MANUAL, false))) {
                    return saved;
                }
            }
        }
        BluetoothDevice selected = autoSelect(devices);
        String addr = selected == null ? "" : safeAddr(selected);
        if (addr.isEmpty()) {
            if (saved != null) clear(c);
            return null;
        }
        if (!addr.equals(saved)) save(c, addr, safeName(selected), false);
        return addr;
    }

    /** 用户在列表里点定某台设备 ⇒ 记住它 */
    public static boolean pick(Context c, BluetoothDevice d) {
        String addr = safeAddr(d);
        if (addr.isEmpty()) return false;
        save(c, addr, safeName(d), true);
        return true;
    }

    /** 列表项文案：名字 + 完整地址（10-16 用户指示不打码；名字或地址取不到时不留空档） */
    public static String label(BluetoothDevice d) {
        String n = safeName(d), a = safeAddr(d);
        if (n.isEmpty()) return a.isEmpty() ? "—" : a;        // 语言中性
        return a.isEmpty() ? n : n + "  " + a;
    }

    private static String safeName(BluetoothDevice d) {
        try { String s = d.getName(); return s == null ? "" : s; }
        catch (SecurityException e) { return ""; }
    }

    private static String safeAddr(BluetoothDevice d) {
        try { String s = d.getAddress(); return s == null ? "" : s; }
        catch (SecurityException e) { return ""; }
    }
}
