<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="84" alt="Status Bar Lyric icon">

# Status Bar Lyric

### Live synced & word-by-word karaoke lyrics in your Android status bar — works with any music player, no companion app required.

<br>

<img src="docs/assets/demo.gif" width="760" alt="Status Bar Lyric live karaoke demo in Android status bar">

<sub>Live per-word karaoke smooth sweep captured directly from the status bar</sub>

<br><br>

[![Download Latest](https://img.shields.io/github/v/release/afrizz19/io.github.afrizz19.statusbarlyric?label=Download&style=for-the-badge&color=1db954)](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/releases/latest)
[![GitHub downloads](https://img.shields.io/github/downloads/afrizz19/io.github.afrizz19.statusbarlyric/total?label=GitHub%20downloads&style=for-the-badge&color=2ea44f)](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/afrizz19/io.github.afrizz19.statusbarlyric/build.yml?branch=master&style=for-the-badge)](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/actions/workflows/build.yml)
[![Android 11+ (API 30+)](https://img.shields.io/badge/Android-11%2B%20%28API%2030%2B%29-3ddc84?style=for-the-badge&logo=android&logoColor=white)](#requirements)
[![LSPosed downloads](https://img.shields.io/github/downloads/Xposed-Modules-Repo/io.github.afrizz19.statusbarlyric/total?label=LSPosed%20downloads&style=for-the-badge&color=blue)](https://github.com/Xposed-Modules-Repo/io.github.afrizz19.statusbarlyric)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue?style=for-the-badge)](#license)
[![Support on Ko-fi](https://img.shields.io/badge/Ko--fi-Support-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/afrizz19)

[**Download**](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/releases/latest) · [**Features**](#features) · [**Screenshots**](#screenshots) · [**Setup**](#setup) · [**Tested Devices**](#tested-devices--roms) · [**Xposed Repo**](https://github.com/Xposed-Modules-Repo/io.github.afrizz19.statusbarlyric) · [**Report a bug**](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/issues/new) · [**Support**](#support)

</div>

> **Requirements:** Rooted Android **11+** (`minSdk 30`, `targetSdk 36`) + **LSPosed / Vector** (libxposed API 101+ or legacy API 93). Works with **any music player** (Spotify, YouTube Music, ReVanced, Apple Music, Poweramp, Metrolist, Musicolet, etc.) — **no companion app, no SuperLyric, and no notification listener permission**.

---

## Features

| Feature | Details |
| --- | --- |
| **Synced status-bar lyrics** | Replaces the status bar clock while a line is active and restores it automatically on pause, stop, or Quick Settings expansion |
| **Line or per-word karaoke mode** | Word-by-word highlighting with an optional frame-rate **Smooth sweep** |
| **Any music player** | Reads active `MediaSession` metadata directly inside SystemUI, with a toggle to ignore browsers/video apps and a custom blocked-package list |
| **Automatic lyrics source** | Picks the best source for each song from **lrcmux** (`api.lrcmux.dev`), **BetterLyrics** (`api.betterlyrics.org`) and **LRCLIB** (`lrclib.net`) with hedged fast fallback and automatic karaoke word-timing upgrades — nothing to configure |
| **Two-row or marquee layout** | Balanced two-row word wrap or horizontal **Marquee long lines** scrolling |
| **Custom max width** | Adjustable **20% to 80%** screen width cap for Dynamic Islands and camera cutouts |
| **Disable on lock screen** | Keeps the regular status bar clock visible while the device is locked |
| **Lyrics in fullscreen landscape** *(experimental)* | When a fullscreen app such as a game hides the status bar in landscape, shows the current line in the top-left corner on a semi-transparent box. Taps pass through to the app, and it steps aside while you pull down the notification shade. Optionally word by word, with each word appearing as it is sung. Off by default; turn it on under **Playback → Experimental** |
| **Lyrics on Always-on display** *(experimental)* | Shows the current line on the AOD screen, line by line, with an adjustable position and a small burn-in shift every minute. Off by default; turn it on under **Playback → Experimental** |
| **Material You settings UI** | Automatic light and dark theme with Android 12+ dynamic color, pinned live status-bar preview (with Dark/Light bar toggle), and Appearance / Playback / Setup tabs |
| **Full text styling** | Clock-following or custom `#RRGGBB` / `#AARRGGBB` colour, drop shadow, and outline |
| **Sync offset** | `-1500 ms` to `+1500 ms` (50 ms steps) for Bluetooth or audio pipeline latency |
| **Modern libxposed API 101+ & legacy v93** | Uses `RemotePreferences` on modern LSPosed/Vector and falls back to `XSharedPreferences` on older LSPosed releases |
| **In-app update checker** | Checks GitHub Releases directly from the Setup tab |

---

## Screenshots

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/assets/settings-appearance.png" width="270" alt="Appearance settings tab with Material You UI and live preview"></td>
    <td align="center"><img src="docs/assets/settings-playback.png" width="270" alt="Playback settings tab with sync offset, media filters and experimental features"></td>
  </tr>
  <tr>
    <td align="center"><b>Appearance &amp; Karaoke</b><br><sub>Live status-bar preview, swatches, smooth sweep</sub></td>
    <td align="center"><b>Playback</b><br><sub>Sync offset, player filtering, experimental features</sub></td>
  </tr>
</table>
</div>

---

## Requirements

- A **rooted** Android device with **LSPosed** or **Vector** (supports modern **libxposed API 101+** and legacy **API 93**)
- **Android 11+** (`minSdk 30`, `targetSdk 36`; tested through Android 16/17 including Compose status-bar clocks)
- Any Android music player that publishes a standard `MediaSession`

---

## Setup

1. **Download and install the APK** from [GitHub Releases](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/releases/latest) or via LSPosed Manager's **Repository** tab ([Xposed-Modules-Repo](https://github.com/Xposed-Modules-Repo/io.github.afrizz19.statusbarlyric)).
2. Open **LSPosed / Vector**, go to **Modules**, enable **Status Bar Lyric**, and verify **System UI** (`com.android.systemui`) is ticked in its scope.
3. **Reboot** (or restart SystemUI) so the hook loads.
4. **Open the Status Bar Lyric app once** to confirm the hook status is **Active**, then play a song in your music player.

> **Updating between sources:** Android requires matching signing keys for in-place updates. Releases from GitHub Releases and Xposed-Modules-Repo share the same persistent release key from v1.2.0 onward.

> **Want updates faster?** Every push to `master` is built automatically on [GitHub Actions](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/actions/workflows/build.yml?query=branch%3Amaster). Open the latest successful run and download the **`StatusBarLyric-release`** artifact (a zip containing the APK; you need to be signed in to GitHub). These builds land **before official releases**, so they may be less tested and can keep the previous version number.

<details>
<summary><b>Using your own lyrics API mirrors</b></summary>

Default base URLs are `https://api.lrcmux.dev`, `https://api.betterlyrics.org` and `https://lrclib.net`. To override any of them at build time without editing code, add them to `local.properties`:

```properties
lrcmuxBaseUrl=https://your-lrcmux-mirror.example.com
betterlyricsBaseUrl=https://your-betterlyrics-mirror.example.com
lrclibBaseUrl=https://your-lrclib-mirror.example.com
```

</details>

---

## Tested devices & ROMs

| Device | Android / ROM | Framework | Status |
| --- | --- | --- | --- |
| Xiaomi Redmi Note 11 Pro 4G (`2201116SG`) | Android 16 & 17 (AOSP / Compose clock) | Vector / LSPosed (API 101+) | Verified |
| AOSP / Pixel-based ROMs | Android 11 – 16 | LSPosed (API 93 & 101+) | Supported |

Using it on another device or custom ROM? [Share your result in an issue](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/issues/new) to help expand this list.

---

## Known limitations

- **Position accuracy:** Position is extrapolated between `PlaybackState` samples assuming steady playback speed.
- **Unsynced tracks:** If no provider has synced lyrics, or the track is instrumental, no lyric is shown.
- **BetterLyrics uncached tracks:** BetterLyrics serves cached tracks publicly without an API key, while uncached lookups return HTTP 401, which counts as "no lyrics here", and the next provider is used.
- **Always-on display (experimental):** Works only where System UI draws the AOD (AOSP, Pixel and most custom ROMs). Samsung, MIUI/HyperOS and ColorOS draw AOD in a separate app and are not supported. On some displays the AOD only refreshes occasionally, so a line can change late.
- **Fullscreen landscape lyrics (experimental):** The box is a System UI overlay, so it also shows up in screenshots and screen recordings taken while it is visible.
- **ROM compatibility:** The hook targets `com.android.systemui.statusbar.policy.Clock` and `com.android.systemui.statusbar.views.Clock`. Heavily customized ROMs may need another class added to `ClockInjector.CLOCK_CLASSES`.

---

## Technical details & building

<details>
<summary><b>How it works (architecture, rendering &amp; sync)</b></summary>

Everything runs **inside the SystemUI process**. SystemUI already holds `MEDIA_CONTENT_CONTROL` and `INTERNET`, so the module reads active media sessions without notification-listener access and fetches lyrics directly.

```text
                    ┌─────────────────────────── SystemUI process ───────────────────────────┐
 ┌────────────────┐ │  MediaSessionReader -> LyricsRepository (lrcmux/BetterLyrics/LRCLIB)  │
 │ Any music app  │─┼─> (getActiveSessions)   hedged fallback + TranslationFilter           │
 │ (MediaSession) │ │                         -> LyricSyncEngine -> LyricView (status bar)  │
 └────────────────┘ └────────────────────────────────────────────────────────────────────────┘
```

1. `ModernSystemUiLyricModule` (libxposed API 101+) or `SystemUiLyricHook` (legacy API 93) hooks `Clock.onAttachedToWindow` and delegates to `ClockInjector` to inject a `LyricView` next to the status bar `clock` (and observe `MotionLayout` Quick Settings headers read-only so the QS clock stays intact).
2. `LyricController` ticks every **100 ms** while `MediaSessionReader` polls active media sessions every **500 ms** (filtering out browsers and video apps via `MediaSessionPolicy`).
3. On a track change, `LyricsRepository` fetches lyrics off the main thread using a 4-thread daemon pool. If the primary provider does not respond within **1.2 s**, the next provider starts in parallel. In karaoke mode, line-level lyrics are shown as soon as they arrive while the next providers are checked (each given up to **12 s**) for word-level timings.
4. `LyricSyncEngine` binary-searches the active line for the current extrapolated playback position.
5. The line renders in place of the clock (or sibling Compose clock view on Android 16/17), and the clock returns automatically on pause, stop, lock screen (if enabled), or Quick Settings expansion.

- **Line and karaoke mode:** In **Per-word (karaoke)** mode, the sung portion draws in the lyric colour while the unsung portion draws in a dimmed alpha (default `0.45`, adjustable `0.1` to `0.9`) or explicit colour. Enabling **Smooth sweep** interpolates frame-by-frame between 100 ms ticks. Tracks without word timings render as a plain line.
- **Bilingual lyrics:** `TranslationFilter` strips interleaved Chinese translation lines returned by some sources.
- **Two rows or marquee on overflow:** By default, overflowing lines split at the most balanced word boundary (`balancedSplit`). With **Marquee long lines** enabled, overflowing lines stay single-row with horizontal edge fade.
- **Bogus-rewind protection:** YouTube Music sometimes republishes `position=0` mid-song with a fresh timestamp. `MediaSessionReader` ignores near-zero (`<= 1500 ms`) reports once playback is past `5000 ms`, while still honouring genuine seeks.
- **Sync offset:** Adjusts timing from `-1500 ms` to `+1500 ms` in 50 ms steps. Positive values show lines earlier (Bluetooth headphones typically need `+150` to `+300 ms`).

</details>

<details>
<summary><b>Project layout</b></summary>

```text
app/src/main/
├── resources/META-INF/xposed/   module.prop, java_init.list, scope.list (libxposed API 101+)
├── assets/xposed_init           Legacy Xposed API 93 entry point
└── kotlin/io/github/afrizz19/statusbarlyric/
    ├── StatusBarLyricApp.kt     Application class binding XposedService for RemotePreferences
    ├── xposed/                  ModernSystemUiLyricModule, SystemUiLyricHook, ClockInjector,
    │                            HookLog, HookPrefs, LyricController, LyricView, SlotPolicy
    ├── api/                     LyricsProvider, LyricsRepository (hedged fallback & word upgrade),
    │                            LrcMuxApiClient, BetterLyricsApiClient, LrcLibApiClient,
    │                            TtmlParser, LyricsfileParser,
    │                            LyricsModels, TranslationFilter
    ├── media/                   MediaSessionReader, MediaSessionPolicy, TrackInfo
    ├── prefs/                   LyricPrefs (RemotePreferences + legacy fallback)
    ├── sync/                    LyricSyncEngine, WordProgressResolver, WordTimingSynthesizer
    ├── update/                  AppUpdateChecker (GitHub Releases)
    └── ui/                      MainActivity, Theme, StatusBarPreview, SettingsComponents,
                                 AppearanceTab, PlaybackTab, SetupTab
```

> **Why no OkHttp / kotlinx-serialization?** Networking runs inside the **SystemUI** process, so runtime code uses only Android framework classes (`HttpURLConnection`, `org.json`, platform SAX) to avoid injecting third-party libraries into SystemUI.

</details>

<details>
<summary><b>Building from source &amp; signing</b></summary>

Prerequisites: **JDK 21** and the Android SDK (**API 36**). Ensure `local.properties` points to a valid `sdk.dir`.

```bash
./gradlew assembleDebug        # debug APK
./gradlew assembleRelease      # release APK
./gradlew testDebugUnitTest    # JVM unit tests
./gradlew lintDebug            # Android lint
```

Local APK output: `app/build/outputs/apk/<variant>/StatusBarLyric-<versionName>-<variant>.apk` (for example `StatusBarLyric-1.2.0-release.apk`).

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

## Contributing & bug reports

This project is under active development and pull requests are welcome. If you run into a bug or ROM quirk, [open an issue](https://github.com/afrizz19/io.github.afrizz19.statusbarlyric/issues/new) with:

- **Bugs:** lyrics out of sync, the clock not restoring, or SystemUI crashes (include your LSPosed/Vector log and which player you used)
- **ROM compatibility:** device model, ROM name, and Android version
- **Missing or wrong lyrics:** song title and artist

To contribute code: fork the repo, create a branch, run `./gradlew testDebugUnitTest lintDebug`, and open a pull request.

## Support

Status Bar Lyric is free and open source, and always will be. If it brightens your status bar and you'd like to support its development, you can [buy me a coffee on Ko-fi](https://ko-fi.com/afrizz19). Starring the repo and reporting bugs help a lot too.

[![Support on Ko-fi](https://img.shields.io/badge/Ko--fi-Support%20development-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/afrizz19)

## License

Released under the **GPL-3.0** license. See [LICENSE](LICENSE).
