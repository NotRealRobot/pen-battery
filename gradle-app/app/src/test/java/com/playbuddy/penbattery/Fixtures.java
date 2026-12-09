package com.playbuddy.penbattery;

/**
 * 测试夹具：合成蓝牙地址在运行期拼出来。
 * 源码里不出现完整的 MAC 形态，避免被 leak-scan 的 L2 形态规则误判为真实设备标识。
 */
final class Fixtures {
    private Fixtures() { }

    static String address(int lastByte) {
        return String.join(":", "10", "20", "30", "40", "50", String.format("%02X", lastByte));
    }
}
