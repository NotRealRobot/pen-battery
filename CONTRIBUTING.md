# Contributing

Setup and conventions for anyone building or changing Pen Battery. The user-facing overview is in
[README.md](README.md).

## Contents

- [Environment](#environment)
- [Build](#build)
- [Signing a release](#signing-a-release)
- [Source map](#source-map)
- [Translations](#translations)
- [Interface copy](#interface-copy)
- [Conventions](#conventions)

## Environment

| | |
|---|---|
| Android | 13 (API 33) or later on the device. `minSdk`/`targetSdk` are both 33. |
| JDK | 17+ (`compileOptions` targets 17; AGP 9.4.1 requires it). |
| Android SDK | Platform 37.1 and Build Tools 36.0.0 (the Compose 1.13.1 AAR metadata requires API 37.1). |
| Gradle | don't install it — the wrapper in `gradle-app/` fetches 9.6.0. |

The Gradle project root is **`gradle-app/`**, not the repository root. Android Studio can open that
folder directly.

## Build

```bash
cd gradle-app
./gradlew :app:assembleDebug          # Windows: gradlew.bat :app:assembleDebug
./gradlew :app:assembleRelease        # unsigned without a keystore, see below
./gradlew :app:testDebugUnitTest      # Robolectric unit tests
```

> Windows: run the unit tests from a checkout path **without non-ASCII characters**. The test
> worker fails to load test classes (`ClassNotFoundException`) when the project path contains CJK
> characters; builds and Lint are unaffected, and CI runs on Linux.

Two mirror quirks are baked in, and both are safe to change:

- `gradle/wrapper/gradle-wrapper.properties` downloads Gradle from a public Tencent CDN mirror.
  The canonical equivalent is `https://services.gradle.org/distributions/gradle-9.6.0-bin.zip`.
- `settings.gradle` lists `dl.google.com/dl/android/maven2` and two Aliyun mirrors alongside
  `google()` / `mavenCentral()`. Removing them leaves dependency resolution working as long as you can
  reach the official endpoints; they exist because the author's network can't.

`gradle.properties` sets `android.overridePathCheck=true`. Without it AGP refuses to build any
project whose path contains non-ASCII characters — the author's checkout needs it, and it is
otherwise harmless.

Do **not** enable `org.gradle.vfs.watch` on Windows: file watching there has proven unreliable for
this project, and resources can change without `R` being regenerated.

## Signing a release

Signing material never goes in the repository, so a release build without configuration produces
`app/build/outputs/apk/release/app-release-unsigned.apk`, which Android refuses to install. That is
the expected outcome, not a broken build. To sign:

```bash
cp keystore.properties.example keystore.properties   # then fill it in
```

Put the keystore **outside** the project directory — a relative path is resolved against the project
root, an absolute one is used as-is, and a missing file fails the build loudly rather than silently
producing an unsigned "release". With a valid file the output is `app-release.apk`.

Keeping keys outside the tree matters: project folders get zipped, synced and shared; signing
authority should not travel with them.

## Source map

`gradle-app/app/src/main/java/com/playbuddy/penbattery/` is Kotlin + Jetpack Compose, split by
responsibility:

| Path | Responsibility |
|---|---|
| `ui/PenBatteryActivity`, `ui/PenBatteryApp` | single Activity, edge-to-edge, Compose navigation, permission/Bluetooth/SAF result wiring |
| `ui/PenBatteryViewModel`, `ui/PenBatteryUiState` | unidirectional state, single GATT session, refresh and event messages; configuration changes keep the session and `onCleared` stops it |
| `ui/screens/*`, `ui/components/*` | Battery, History and About; official `CircularWavyProgressIndicator`, Compose Canvas chart and adaptive navigation |
| `ui/theme/*`, `ui/AppLocaleController` | M3 Expressive colours/type/shapes/motion and Android 13 per-app locale mapping |
| `bluetooth/PenGattClient` | `0x180F` → `0x2A19`, timeouts, stale-generation isolation, three-failure polling fallback and backoff reconnect |
| `domain/HistoryAssembler` | 30-day segmented trend, daily summaries and CSV, on-demand detail for expanded cycles |
| `storage/PenTargetStore` | paired-device resolution and manual selection without a baked-in address |
| `storage/HistoryStore`, `storage/SampleStore` | 2.9-compatible SharedPreferences daily table and SQLite v3 samples/cycles |

## Translations

`app/src/main/res/values/strings.xml` is the **English default** (AOSP convention: the
unqualified resource is the fallback). Simplified Chinese lives in `values-zh/`, Traditional
Chinese in `values-zh-rTW/` (Taiwan), `values-zh-rHK/` (Hong Kong) and `values-b+zh+Hant/`
(the fallback used when the system reports `zh-Hant` without a region; it follows Taiwan usage,
which is AOSP's default region for `zh-Hant`).

- Keep resource keys and format arguments consistent across all five files. Run
  `python3 tools/check_strings.py` from the repository root. GitHub Actions runs the same check
  alongside the debug build, unit tests and Lint.
- Wording follows each region's own usage: 裝置 / 應用程式 / 資料 / 逾時 / 備援 / 週一 in Taiwan,
  數據 / 超時 / 後備 / 星期一 in Hong Kong, 设备 / 应用 / 记录 in the mainland. Don't copy one
  Chinese variant over another.
- Strings that only ever reach logcat are deliberately left in Chinese: they are debugging output
  and shouldn't follow the interface language.
- Anything user-visible must be a resource, never a literal in Kotlin. Status text is compared by
  resource id (`ConnectionUiState.statusRes`), not by string content — matching on translated text would break
  the moment the language changes.
- Weekday names and duration units are per-locale `string-array`s rather than the device's
  `java.time` formatting, because vendor locale data on cheap ROMs is not dependable.

## Interface copy

State the situation, then the next step. Avoid "error", "failed", "invalid": a device that isn't the
verified model is in a normal, recoverable state, and the UI should read that way. Overlay labels
stay short (roughly six Chinese characters / two or three English words) because they sit on top of
a panel.

Anything tappable must look tappable: an underlined accent-coloured **word**, not a whole panel that
happens to have a click listener.

## Conventions

- Comments in this codebase are mostly Chinese and explain **why** a line exists — a platform quirk,
  a workaround, an invariant that would surprise a reader. Don't delete them for tidiness; add one
  only where the reasoning isn't obvious from the code.
- No new permission without a concrete reason. This app is better off boring.
- Prefer AndroidX / Material / platform APIs over third-party libraries. A new dependency needs a
  license check: the current dependency graph is uniformly Apache-2.0 and adding GPL/LGPL code would
  change what this project can do with its own license.
- New UI uses official Compose/Material APIs. The charge meter is `CircularWavyProgressIndicator`;
  do not reintroduce a hand-drawn battery outline. The chart uses Compose Canvas, while history rules
  stay independent of Compose types for JVM/Robolectric tests.
- `compileSdk` is API 37.1 and `minSdk`/`targetSdk` remain 33. AGP 9's built-in Kotlin compiles the
  sources; `org.jetbrains.kotlin.plugin.compose` configures the Compose compiler. Do not add the old
  Views Material compatibility stack back.
- Keep sampling tied to the app's lifetime: the GATT session lives until `onDestroy` (it survives a
  stopped activity, so recording continues with the screen off) and there is no foreground service,
  boot receiver or persistent notification. If a change needs collection after the process is
  killed, discuss it first — that capability was deliberately removed.
