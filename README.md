<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="84" alt="Status Bar Lyric icon">

# Status Bar Lyric

### Synced and word-by-word karaoke lyrics, right in your Android status bar.

An **Xposed / LSPosed module** for **Android 11+** (`minSdk 30`, `targetSdk 36`) that replaces the status bar clock with live synced lyrics while music plays. Works with **any active music player** (Spotify, YouTube Music, YouTube Music ReVanced, Apple Music, Poweramp, Musicolet, Metrolist, and more), with **no companion app, no notification access, and no background service**.

[![Latest release](https://img.shields.io/github/v/release/afrizz19/io.github.afrizz19.statusbarlyric?style=for-the-badge&color=1db954)](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/afrizz19/io.github.afrizz19.statusbarlyric/total?style=for-the-badge&color=2ea44f)](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/afrizz19/io.github.afrizz19.statusbarlyric/build.yml?branch=master&style=for-the-badge)](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/actions/workflows/build.yml)
[![Android 11+ (API 30+)](https://img.shields.io/badge/Android-11%2B%20%28API%2030%2B%29-3ddc84?style=for-the-badge&logo=android&logoColor=white)](#requirements)
[![LSPosed Repo](https://img.shields.io/badge/LSPosed-Repo-blue?style=for-the-badge)](https://github.com/Xposed-Modules-Repo/io.github.afrizz19.statusbarlyric)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue?style=for-the-badge)](#license)
[![Issues](https://img.shields.io/github/issues/afrizz19/io.github.afrizz19.statusbarlyric?style=for-the-badge)](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/issues)

[**Download**](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/releases/latest) · [**Xposed Repo**](https://github.com/Xposed-Modules-Repo/io.github.afrizz19.statusbarlyric) · [**Features**](#features) · [**Setup**](#setup) · [**Report a bug**](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/issues/new) · [**Request a feature**](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/issues/new)

</div>

---

## Active development

This project is under active development. If you run into a bug or ROM quirk, [open an issue](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/issues/new) with:

- **Bugs:** lyrics out of sync, the clock not restoring, or SystemUI crashes (include your LSPosed/Vector log and which player you used)
- **ROM compatibility:** device model, ROM name, and Android version
- **Missing or wrong lyrics:** song title, artist, and which lyrics source order you selected

Pull requests are welcome.

---

## Features

| Feature | Details |
| --- | --- |
| **Synced lyrics** | Replaces the status bar clock while a line is active and restores it when paused, stopped, or when Quick Settings opens |
| **Line or per-word karaoke mode** | Word-by-word highlighting with an optional frame-rate **Smooth sweep** |
| **Any music player** | Reads active `MediaSession` metadata directly inside SystemUI, with a toggle to ignore browsers/video apps and a custom blocked-package list |
| **Dual lyrics providers** | Uses **lrcmux** (`api.lrcmux.dev`) and **BetterLyrics** (`api.betterlyrics.org`) with configurable order, hedged fast fallback, and automatic karaoke word-timing upgrades |
| **Two-row or marquee layout** | Balanced two-row word wrap or horizontal **Marquee long lines** scrolling |
| **Custom max width** | Adjustable **20% to 80%** screen width cap for Dynamic Islands and camera cutouts |
| **Disable on lock screen** | Keeps the regular status bar clock visible while the device is locked |
| **Material You settings UI** | Automatic light and dark theme with Android 12+ dynamic color, pinned live status-bar preview (with Dark/Light bar toggle), and Appearance / Playback / Setup tabs |
| **Full text styling** | Clock-following or custom `#RRGGBB` / `#AARRGGBB` colour, drop shadow, and outline |
| **Sync offset** | `-1500 ms` to `+1500 ms` (50 ms steps) for Bluetooth or audio pipeline latency |
| **Modern libxposed API 101+ & legacy v93** | Uses `RemotePreferences` on modern LSPosed/Vector and falls back to `XSharedPreferences` on older LSPosed releases |
| **In-app update checker** | Checks GitHub Releases directly from the Setup tab |

---

## Requirements

- A **rooted** Android device with **LSPosed** or **Vector** (supports modern **libxposed API 101+** and legacy **API 93**)
- **Android 11+** (`minSdk 30`, `targetSdk 36`; tested through Android 16/17 including Compose status-bar clocks)
- Any Android music player that publishes a standard `MediaSession`

No SuperLyric, no notification listener permission, and no separate renderer app.

---

## Setup

1. **Download and install the APK** from [GitHub Releases](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/releases/latest) or via LSPosed Manager's **Repository** tab ([Xposed-Modules-Repo](https://github.com/Xposed-Modules-Repo/io.github.afrizz19.statusbarlyric)).
2. Open **LSPosed / Vector**, go to **Modules**, enable **Status Bar Lyric**, and verify **System UI** (`com.android.systemui`) is ticked in its scope.
3. **Reboot** (or restart SystemUI) so the hook loads.
4. **Open the Status Bar Lyric app once** to confirm the hook status is **Active**, then play a song in your music player.

> **Updating between sources:** Android requires matching signing keys for in-place updates. Releases from GitHub Releases share the same persistent release key from v1.2.0 onward.

<details>
<summary><b>Using your own lyrics API mirrors</b></summary>

Default base URLs are `https://api.lrcmux.dev` and `https://api.betterlyrics.org`. To override either at build time without editing code, add them to `local.properties`:

```properties
lrcmuxBaseUrl=https://your-lrcmux-mirror.example.com
betterlyricsBaseUrl=https://your-betterlyrics-mirror.example.com
```

</details>

---

## How it works

Everything runs **inside the SystemUI process**. SystemUI already holds `MEDIA_CONTENT_CONTROL` and `INTERNET`, so the module reads active media sessions without notification-listener access and fetches lyrics directly.

```text
                    ┌─────────────────────────── SystemUI process ───────────────────────────┐
 ┌────────────────┐ │  MediaSessionReader -> LyricsRepository (lrcmux / BetterLyrics)       │
 │ Any music app  │─┼─> (getActiveSessions)   hedged fallback + TranslationFilter           │
 │ (MediaSession) │ │                         -> LyricSyncEngine -> LyricView (status bar)  │
 └────────────────┘ └────────────────────────────────────────────────────────────────────────┘
```

1. `ModernSystemUiLyricModule` (libxposed API 101+) or `SystemUiLyricHook` (legacy API 93) hooks `Clock.onAttachedToWindow` and delegates to `ClockInjector` to inject a `LyricView` next to the status bar `clock` (and observe `MotionLayout` Quick Settings headers read-only so the QS clock stays intact).
2. `LyricController` ticks every **100 ms** while `MediaSessionReader` polls active media sessions every **500 ms** (filtering out browsers and video apps via `MediaSessionPolicy`).
3. On a track change, `LyricsRepository` fetches lyrics off the main thread using a 4-thread daemon pool. If the primary provider does not respond within **1.2 s**, the next provider starts in parallel. In karaoke mode, if the first provider returns only line-level timing, the next provider is checked (capped at **1.5 s**) for word-level timings.
4. `LyricSyncEngine` binary-searches the active line for the current extrapolated playback position.
5. The line renders in place of the clock (or sibling Compose clock view on Android 16/17), and the clock returns automatically on pause, stop, lock screen (if enabled), or Quick Settings expansion.

<details>
<summary><b>Rendering, layout, and sync details</b></summary>

- **Line and karaoke mode:** In **Per-word (karaoke)** mode, the sung portion draws in the lyric colour while the unsung portion draws in a dimmed alpha (default `0.45`, adjustable `0.1` to `0.9`) or explicit colour. Enabling **Smooth sweep** interpolates frame-by-frame between 100 ms ticks. Tracks without word timings render as a plain line.
- **Bilingual lyrics:** `TranslationFilter` strips interleaved Chinese translation lines returned by some sources.
- **Two rows or marquee on overflow:** By default, overflowing lines split at the most balanced word boundary (`balancedSplit`). With **Marquee long lines** enabled, overflowing lines stay single-row with horizontal edge fade.
- **Bogus-rewind protection:** YouTube Music sometimes republishes `position=0` mid-song with a fresh timestamp. `MediaSessionReader` ignores near-zero (`<= 1500 ms`) reports once playback is past `5000 ms`, while still honouring genuine seeks.
- **Sync offset:** Adjusts timing from `-1500 ms` to `+1500 ms` in 50 ms steps. Positive values show lines earlier (Bluetooth headphones typically need `+150` to `+300 ms`).

</details>

---

## Building

Prerequisites: **JDK 21** and the Android SDK (**API 36**). Ensure `local.properties` points to a valid `sdk.dir`.

```bash
./gradlew assembleDebug        # debug APK
./gradlew assembleRelease      # release APK
./gradlew testDebugUnitTest    # JVM unit tests
./gradlew lintDebug            # Android lint
```

Local APK output: `app/build/outputs/apk/<variant>/StatusBarLyric-<versionName>(<versionCode>)-<variant>.apk` (for example `StatusBarLyric-1.2.0(3)-release.apk`).

<details>
<summary><b>Signing and publishing a release</b></summary>

Without a keystore, `assembleRelease` signs with the debug key. To sign locally, add your keystore details to `local.properties` (git-ignored):

```properties
androidStoreFile=/path/to/keystore.jks
androidStorePassword=...
androidKeyAlias=...
androidKeyPassword=...
```

Keep signing with the **same key** across releases so Android allows in-place updates.

</details>

---

## Project layout

```text
app/src/main/
├── resources/META-INF/xposed/   module.prop, java_init.list, scope.list (libxposed API 101+)
├── assets/xposed_init           Legacy Xposed API 93 entry point
└── kotlin/io/github/afrizz19/statusbarlyric/
    ├── StatusBarLyricApp.kt     Application class binding XposedService for RemotePreferences
    ├── xposed/                  ModernSystemUiLyricModule, SystemUiLyricHook, ClockInjector,
    │                            HookLog, HookPrefs, LyricController, LyricView, SlotPolicy
    ├── api/                     LyricsProvider, LyricsRepository (hedged fallback & word upgrade),
    │                            LrcMuxApiClient, BetterLyricsApiClient, TtmlParser,
    │                            LyricsModels, TranslationFilter
    ├── media/                   MediaSessionReader, MediaSessionPolicy, TrackInfo
    ├── prefs/                   LyricPrefs (RemotePreferences + legacy fallback)
    ├── sync/                    LyricSyncEngine, WordProgressResolver, WordTimingSynthesizer
    ├── update/                  AppUpdateChecker (GitHub Releases)
    └── ui/                      MainActivity, Theme, StatusBarPreview, SettingsComponents,
                                 AppearanceTab, PlaybackTab, SetupTab
```

> **Why no OkHttp / kotlinx-serialization?** Networking runs inside the **SystemUI** process, so runtime code uses only Android framework classes (`HttpURLConnection`, `org.json`, platform SAX) to avoid injecting third-party libraries into SystemUI.

---

## Known limitations

- **Position accuracy:** Position is extrapolated between `PlaybackState` samples assuming steady playback speed.
- **Unsynced tracks:** If neither provider has synced lyrics, or the track is instrumental, no lyric is shown.
- **BetterLyrics uncached tracks:** BetterLyrics serves cached tracks publicly without an API key, while uncached lookups return HTTP 401 and fall back to `lrcmux`.
- **ROM compatibility:** The hook targets `com.android.systemui.statusbar.policy.Clock` and `com.android.systemui.statusbar.views.Clock`. Heavily customized ROMs may need another class added to `ClockInjector.CLOCK_CLASSES`.

---

## Contributing

1. Found a bug or have an idea? [Open an issue](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/issues/new).
2. Want to contribute code? Fork the repo, create a branch, run `./gradlew testDebugUnitTest lintDebug`, and open a pull request.

## License

Released under the **GPL-3.0** license. See [LICENSE](LICENSE).
