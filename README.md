<div align="center">

<h1 align="center"><img src="docs/images/AppIcon.svg" width="56" height="56" alt="Pen Battery icon" align="absmiddle"> Pen Battery</h1>

**Reads a stylus battery level over Bluetooth LE on Android** — including on devices whose system UI
never shows it.

**English** · [简体中文](README.zh-CN.md)

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Release: 2.10.1](https://img.shields.io/badge/release-2.10.1-3F6500)](https://github.com/NotRealRobot/pen-battery/releases/tag/v2.10.1)
![Android 13+](https://img.shields.io/badge/Android-13%2B-2d2d2d?logo=android&logoColor=8bc34a)
![Language: Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%C2%B7%20Material%203%20Expressive-7f52ff?logo=kotlin&logoColor=white)
![Network: none](https://img.shields.io/badge/INTERNET-never%20requested-4c1?logo=networkx&logoColor=white)
![Tracking: none](https://img.shields.io/badge/Analytics%20%C2%B7%20telemetry%20%C2%B7%20crash%20reporting-0-4c1)
[![Android checks](https://github.com/NotRealRobot/pen-battery/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/NotRealRobot/pen-battery/actions/workflows/android.yml)

</div>

> Developed end-to-end with AI assistance — code, documentation and tooling — under human direction,
> with behaviour verified on real hardware.

| | | | |
|:---:|:---:|:---:|:---:|
| 🔌 **Standard GATT**<br>`0x180F` → `0x2A19` | 📴 **Offline by design**<br>no `INTERNET` permission | 🗣️ **Four languages**<br>follows the system | 🧭 **Runtime target**<br>no address baked in |

<details open>
<summary>📖 Contents</summary>

- [⬇️ Installation](#-installation)
- [🆕 Latest release](#-latest-release)
- [📸 Screenshots](#-screenshots)
- [✨ Features](#-features)
- [🔒 Permissions and privacy](#-permissions-and-privacy)
- [📱 Supported devices](#-supported-devices)
- [⚠️ Limitations](#-limitations)
- [🧱 Architecture](#-architecture)
- [🤝 Contributing](#-contributing)
- [📚 Third-party notices](#-third-party-notices)
- [📜 License](#-license)

</details>

Styluses report their charge through the standard Bluetooth Battery Service (`0x180F`), but a
tablet's Bluetooth stack does not necessarily subscribe to that service's Battery Level
characteristic (`0x2A19`), so the value never appears in the system settings. This app subscribes
directly over GATT and records the readings locally.

- No network access: the manifest declares no `INTERNET` permission.
- The target device is selected at runtime rather than fixed at build time; the Dell PN7522W
  remains the only model verified so far.
- English, Simplified Chinese and Traditional Chinese (Taiwan and Hong Kong), following the
  system language.

## 🆕 Latest release

**2.10.1 (85)** is a history and Bluetooth reliability update for 2.10.0. It binds destructive
confirmations to the exact pen and cycle, serializes history writes, keeps cycles independent of
the 30-day chart window, and aligns detail, CSV and clock-rollback boundaries while preserving
the GATT polling fallback, saved-pen access and four-language support.

- [Download `app-release.apk`](https://github.com/NotRealRobot/pen-battery/releases/download/v2.10.1/app-release.apk)
- [Release notes](https://github.com/NotRealRobot/pen-battery/releases/tag/v2.10.1) ·
  [Changes since 2.10.0](https://github.com/NotRealRobot/pen-battery/compare/v2.10.0...v2.10.1)
- Android 13+ · same signing key as 2.10.0 · in-place upgrades keep recorded history
- SHA-256: `d0f4b92d39cac2f21391caa9a9f23c48d1981832db24ace1ab1bab08896ba1de`

## ⬇️ Installation

Install `app-release.apk` from [v2.10.1](https://github.com/NotRealRobot/pen-battery/releases/tag/v2.10.1) or the repository's [latest release](https://github.com/NotRealRobot/pen-battery/releases/latest). It is signed with the project's
release key — signing certificate SHA-1 `4374fe36ebc1326bc9be2e338ecfaae675e6de3a` — and later
releases use the same key, so updating in place keeps the recorded history.

To build from source instead:

```bash
git clone https://github.com/NotRealRobot/pen-battery.git && cd pen-battery/gradle-app
./gradlew :app:assembleDebug          # Windows: gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Requires Android 13 (API 33) or later on the tablet. Building requires JDK 17+ and an Android SDK;
Gradle itself is provided by the wrapper. See [CONTRIBUTING.md](CONTRIBUTING.md) for signing a
release and for build-environment details.

## 📸 Screenshots

The interface uses **Material 3 Expressive**: warm mineral surfaces carry a restrained lime energy
role and teal measurement role, the charge value uses the official Circular Wavy Progress
Indicator, and navigation adapts from a phone bottom bar to a tablet navigation rail. The same
Mineral Paper mark is used for the adaptive launcher icon, themed monochrome icon and in-app badge.

| ☀️ Battery | ☀️ History |
|:---:|:---:|
| <img src="docs/images/Battery_Light.png" width="470"> | <img src="docs/images/History_Light.png" width="470"> |
| 🌙 Battery | 🌙 History |
| <img src="docs/images/Battery_Dark.png" width="470"> | <img src="docs/images/History_Dark.png" width="470"> |

## ✨ Features

| | |
|---|---|
| 🔋 Live level | Subscribes to Battery Level (`0x2A19`) and updates on notification, with a 60-second poll as fallback. |
| ⏱️ Charge-cycle duration | Elapsed time from the last 100 % reading (or from the moment you start a cycle manually) to the first reading at or below 10 %, or until the cycle is ended manually. |
| 📈 History | Each pen has its own daily trend and table. The trend leaves gaps on days without data. Completed charge cycles are grouped in expandable rows. Records from older versions are available under **View previous history**. |
| 📤 Export | Exports all daily summaries for the selected history through the system file picker. A blank Reads field means that only deduplicated samples survive. The CSV cannot restore individual samples or cycles. |
| 🧹 Clear | Removes the history identified in the confirmation dialog. Switching pens cancels the pending confirmation. |
| 🗣️ Languages | English, Simplified Chinese and Traditional Chinese (Taiwan and Hong Kong); default follows the system, overridable in app and persisted by the platform. |
| 🎨 Interface | Material 3 Expressive components, light and dark themes, the official wavy circular charge indicator, and adaptive bottom-bar/navigation-rail layouts. |

## 🔒 Permissions and privacy

| | |
|---|---|
| Requested | `BLUETOOTH_CONNECT` — the only runtime permission. The merged manifest additionally carries one app-internal permission that AndroidX declares for its own receiver; it grants nothing outside this app. |
| Not requested | Location, camera, microphone, storage, `BLUETOOTH_SCAN`, `BLUETOOTH_ADMIN`. No device discovery: only already-paired devices can be selected. |
| Network | No `INTERNET` permission, so no socket can be opened. No analytics, telemetry or crash reporting. |
| Storage | Records are kept in the app's private directory. `android:allowBackup="false"`. |
| About screen | Shows the selected device's name and its full Bluetooth address. |

The full declaration is [AndroidManifest.xml](gradle-app/app/src/main/AndroidManifest.xml): one
`uses-permission` element and one activity.

## 📱 Supported devices

The app connects to the supported Dell PN7522W model and uses the standard Battery Service
(`0x180F`) and Battery Level characteristic (`0x2A19`). This pairing was verified on a Xiaomi Pad 5
running Android 13 (API 33).

The app remembers a manual selection while the device remains paired. Automatic selection
prefers a single supported pen over devices that only match a stylus keyword. When multiple
supported pens are paired, choose the one you want to track. An unsupported selection shows a
notice and leaves sampling disabled. Previously recorded history remains available. **Browse saved pens** lets you
view and export an unpaired pen’s records without changing which pen is being sampled.
A cycle can span more than the 30 days shown on the trend. Rows marked *samples* count
retained points for a day or part of a day when the actual read count is unknown.

## ⚠️ Limitations

- Sampling continues while the app holds an open session, including with the screen off, and stops
  when the app is closed or the system reclaims the process. There is no foreground service, no boot
  receiver and no persistent notification; gaps in the chart correspond to gaps in the data.
- One recorded point per day.
- A charge cycle completes after both endpoints (100 %, then ≤ 10 %) have been observed, or when
  it is ended manually. The next 100 % reading starts a new cycle. You can also start a new cycle
  manually after the previous one has closed — for example after a partial charge.
- Battery values are reported by the device firmware (0–100) and are not reinterpreted.
- Some vendor firmware reports an unreliable Bluetooth adapter state.

## 🧱 Architecture

Subscribe to `0x180F` → `0x2A19`, enable the client characteristic configuration descriptor, record
the level on each callback and every 60 seconds, persist one value per day, reconnect with backoff.
Kotlin + Jetpack Compose + ViewModel/StateFlow, split into `ui / domain / storage / bluetooth`.
The chart and charge meter use Compose APIs directly; no third-party chart or blur library is
required. A file-by-file map is in [CONTRIBUTING.md](CONTRIBUTING.md#source-map).

Colour roles, typography, shape, motion and the visual review gate are documented in
[DESIGN.md](DESIGN.md).

## 🤝 Contributing

Issue reports and pull requests are welcome. [CONTRIBUTING.md](CONTRIBUTING.md) documents the build
environment, the translation constraint (every `strings.xml` must keep an identical key set)
and the policy that new permissions require a specific justification.

## 📚 Third-party notices

All direct and transitive dependencies on the release runtime classpath are licensed under
Apache-2.0; no GPL or LGPL component is included.

| Library | Version | License |
|---|---|---|
| Jetpack Compose BOM / Foundation / UI | 2026.12.00 (Compose 1.13.1) | Apache-2.0 |
| Compose Material 3 | 1.5.0 | Apache-2.0 |
| Activity Compose / Lifecycle Compose | 1.13.0 / 2.11.1 | Apache-2.0 |
| Kotlin stdlib, kotlinx.coroutines | various | Apache-2.0 |

## 📜 License

Distributed under the [MIT License](LICENSE).
