<div align="center">

<h1 align="center"><img src="docs/images/AppIcon.svg" width="56" height="56" alt="Pen Battery 图标" align="absmiddle"> Pen Battery</h1>

**通过蓝牙低功耗在 Android 上读取触控笔电量** —— 包括系统界面本不显示该数值的情况。

[English](README.md) · **简体中文**

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![版本：2.10.1](https://img.shields.io/badge/release-2.10.1-3F6500)](https://github.com/NotRealRobot/pen-battery/releases/tag/v2.10.1)
![Android 13+](https://img.shields.io/badge/Android-13%2B-2d2d2d?logo=android&logoColor=8bc34a)
![语言：Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%C2%B7%20Material%203%20Expressive-7f52ff?logo=kotlin&logoColor=white)
![网络：无](https://img.shields.io/badge/INTERNET-从未申请-4c1?logo=networkx&logoColor=white)
![追踪：无](https://img.shields.io/badge/统计%20%C2%B7%20遥测%20%C2%B7%20崩溃上报-0-4c1)
[![Android checks](https://github.com/NotRealRobot/pen-battery/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/NotRealRobot/pen-battery/actions/workflows/android.yml)

</div>

> 本项目全程由 AI 辅助生成 —— 代码、文档与工具链皆然 —— 由人主导方向，功能行为在真机上验证。

| | | | |
|:---:|:---:|:---:|:---:|
| 🔌 **标准 GATT**<br>`0x180F` → `0x2A19` | 📴 **天生离线**<br>不申请 `INTERNET` | 🗣️ **四种语言**<br>跟随系统 | 🧭 **运行时定目标**<br>不写死地址 |

<details open>
<summary>📖 目录</summary>

- [📥 安装](#-安装)
- [🆕 当前版本](#-当前版本)
- [📸 界面截图](#-界面截图)
- [✨ 功能](#-功能)
- [🔒 权限与隐私](#-权限与隐私)
- [📱 支持设备](#-支持设备)
- [⚠️ 限制](#-限制)
- [🧱 实现要点](#-实现要点)
- [🤝 参与开发](#-参与开发)
- [📚 第三方库声明](#-第三方库声明)
- [📜 许可证](#-许可证)

</details>

触控笔通过标准蓝牙电池服务（`0x180F`）上报电量，但平板的蓝牙栈未必订阅该服务的 Battery Level 特征
（`0x2A19`），于是系统设置里看不到这个数值。本应用直接经 GATT 订阅，并把读数保存在本地。

- 不联网：Manifest 未声明 `INTERNET` 权限。
- 目标设备在运行时选定，不在构建时固定；目前仅对 Dell PN7522W 完成验证。
- 英文、简体中文与繁体中文（台湾／香港），默认跟随系统语言。

## 🆕 当前版本

**2.10.1 (85)** 是 2.10.0 之后的历史与蓝牙可靠性更新。它把危险的确认操作绑定到具体触控笔与周期，
串行化历史写入，使周期不受 30 天图表窗口限制，并统一明细、CSV 与时钟回拨边界；同时保留
GATT 轮询兜底、已解绑设备浏览与四语言支持。

- [下载 `app-release.apk`](https://github.com/NotRealRobot/pen-battery/releases/download/v2.10.1/app-release.apk)
- [发布说明](https://github.com/NotRealRobot/pen-battery/releases/tag/v2.10.1) ·
  [与 2.10.0 的差异](https://github.com/NotRealRobot/pen-battery/compare/v2.10.0...v2.10.1)
- Android 13 及以上 · 与 2.10.0 同签名密钥 · 覆盖安装保留历史记录
- SHA-256：`d0f4b92d39cac2f21391caa9a9f23c48d1981832db24ace1ab1bab08896ba1de`

## 📥 安装

请从 [v2.10.1](https://github.com/NotRealRobot/pen-battery/releases/tag/v2.10.1) 或本仓库的[最新发布页](https://github.com/NotRealRobot/pen-battery/releases/latest)下载 `app-release.apk`。它由项目发布密钥签名，签名证书 SHA-1 为
`4374fe36ebc1326bc9be2e338ecfaae675e6de3a` —— 后续版本沿用同一把密钥，因此覆盖安装会保留已记录的历史。

从源码构建：

```bash
git clone https://github.com/NotRealRobot/pen-battery.git && cd pen-battery/gradle-app
./gradlew :app:assembleDebug          # Windows 使用 gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

平板需 Android 13（API 33）及以上；构建需 JDK 17+ 与 Android SDK，Gradle 由 wrapper 提供。
release 签名与构建环境细节见 [CONTRIBUTING.zh-CN.md](CONTRIBUTING.zh-CN.md)。

## 📸 界面截图

界面采用 **Material 3 Expressive**：暖中性矿物底色承载克制的青柠能量色与青色测量色，
百分比使用官方 Circular Wavy Progress Indicator，导航在平板宽度下切换为 Navigation Rail。
自适应启动图标、单色主题图标与应用内徽标使用同一套 Mineral Paper 标识。

| ☀️ 电量页 | ☀️ 记录页 |
|:---:|:---:|
| <img src="docs/images/Battery_Light.png" width="470"> | <img src="docs/images/History_Light.png" width="470"> |
| 🌙 电量页 | 🌙 记录页 |
| <img src="docs/images/Battery_Dark.png" width="470"> | <img src="docs/images/History_Dark.png" width="470"> |

## ✨ 功能

| | |
|---|---|
| 🔋 实时电量 | 订阅 Battery Level（`0x2A19`），收到通知即更新；不通知时以 60 秒一次的读取兜底。 |
| ⏱️ 本轮续航 | 自最近一次 100% 读数起（或从手动开始新一轮的那一刻起），至其后第一次 ≤10% 读数为止的时长；也可手动提前结束。 |
| 📈 历史记录 | 每支笔各自保存按天曲线和明细。缺少读数的日期留空，已完成的周期可展开查看。升级前的记录可通过「查看旧版历史」访问。 |
| 📤 导出 | 经系统文件选择器导出所选历史的全部日汇总。若只剩去重样本，读取次数留空。CSV 无法还原逐条样本和周期。 |
| 🧹 清空 | 删除确认框标明的历史记录。切换设备会取消尚未确认的清空操作。 |
| 🗣️ 语言 | 英文、简体中文与繁体中文（台湾／香港）；默认跟随系统，可在应用内更改，由系统持久化。 |
| 🎨 界面 | Material 3 Expressive 组件、深浅色主题、官方波浪环形电量指示器，以及手机底栏/平板侧栏自适应导航。 |

## 🔒 权限与隐私

| | |
|---|---|
| 申请的权限 | `BLUETOOTH_CONNECT` —— 唯一的运行时权限。合并后的 Manifest 另有一条 AndroidX 为自己注册接收器而声明的应用内部权限，不授予任何本应用之外的访问。 |
| 未申请 | 定位、相机、麦克风、存储、`BLUETOOTH_SCAN`、`BLUETOOTH_ADMIN`。不进行设备扫描：仅可选择已配对的设备。 |
| 网络 | 未声明 `INTERNET` 权限，因此无法建立 socket 连接；无统计、无遥测、无崩溃上报。 |
| 存储 | 记录仅保存在应用私有目录。`android:allowBackup="false"`。 |
| 关于页 | 显示所选设备的名称与完整蓝牙地址。 |

完整声明见 [AndroidManifest.xml](gradle-app/app/src/main/AndroidManifest.xml)：一条 `uses-permission`
声明与一个 activity。

## 📱 支持设备

应用连接已验证的 Dell PN7522W 触控笔，通过标准电池服务（`0x180F`）和 Battery Level 特征（`0x2A19`）获取读数。
实测设备为小米平板 5（Android 13 / API 33）。

应用会记住仍在配对列表中的手选设备。自动选择时，唯一受支持的触控笔优先于只命中名称关键字的设备。
配对了多支受支持的触控笔时，可手动选择要记录的那支。选中不受支持的设备后，页面会显示提示并暂停采样，
已有历史仍可查看。用「查看其他笔的记录」可查看和导出已解除配对的笔的记录，不会切换采样设备。
续航周期可以超过趋势图的 30 天范围。明细中若无法还原当天或某段时间的读取次数，会标明实际保留的样本数。

## ⚠️ 限制

- 只要应用还持有会话就继续采样（包括锁屏、切到后台）；关闭应用或进程被系统回收后停止。
  没有前台服务、开机自启与常驻通知；曲线上的断口即数据缺失时段。
- 每天记录一个点。
- 本轮续航需在观察到两个端点（100% 与 ≤10%）之后才判定完成，也可以手动提前结束；
  下一次读到 100% 时开始新的一轮。上一轮结束后若只充了一部分就想接着用，也可以在记录页手动开始新一轮。
- 电量由设备固件上报（0–100），本应用不做换算。
- 部分厂商固件上报的蓝牙适配器状态不可靠。

## 🧱 实现要点

订阅 `0x180F` → `0x2A19`、启用 CCCD 描述符、在每次回调与每 60 秒记录一次数值、按天持久化、断线后退避重连。
Kotlin + Jetpack Compose + ViewModel/StateFlow；按 `ui / domain / storage / bluetooth` 分层，
曲线与电量仪表由官方 Compose API 绘制，不再依赖图表或模糊第三方库。逐文件职责见
[CONTRIBUTING.zh-CN.md](CONTRIBUTING.zh-CN.md#源码地图)。

配色角色、字体、形状、motion 与视觉审查门槛见 [DESIGN.md](DESIGN.md)。

## 🤝 参与开发

欢迎提交 issue 与 pull request。[CONTRIBUTING.zh-CN.md](CONTRIBUTING.zh-CN.md)（另有一份
[英文版](CONTRIBUTING.md)）说明了构建环境、翻译约束
（所有 `strings.xml` 的键集必须完全一致），以及新增权限须有具体理由的原则。

## 📚 第三方库声明

release 运行时 classpath 上的直接与传递依赖均为 Apache-2.0 许可，不含 GPL 或 LGPL 组件。

| 库 | 版本 | 许可证 |
|---|---|---|
| Jetpack Compose BOM / Foundation / UI | 2026.12.00（Compose 1.13.1） | Apache-2.0 |
| Compose Material 3 | 1.5.0 | Apache-2.0 |
| Activity Compose / Lifecycle Compose | 1.13.0 / 2.11.1 | Apache-2.0 |
| Kotlin stdlib、kotlinx.coroutines | 各版本 | Apache-2.0 |

## 📜 许可证

本项目采用 [MIT 许可证](LICENSE)。
