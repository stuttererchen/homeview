<div align="center">

<img src="docs/brand/icon.png" width="96" alt="HomeView Icon">

# HomeView

**A clean, pure-native smart home panel for Android wall panels and intercom screens.**

An Apple Home & StandBy-inspired native Android Home Assistant kiosk launcher: zero WebView lag, zero ads, and instant 60 FPS controls, StandBy clock, and Live Activities.<br>
Built for wall-mounted Android control panels (such as Judian M10), residential video intercom units, and repurposed Android tablets. No root required, never disables stock intercom or system apps, and fully reversible in one command.

[中文](README.md) · **English**

<a href="https://github.com/stuttererchen/homeview/releases/latest"><img alt="Download APK" src="https://img.shields.io/badge/Download%20APK-34a853?style=for-the-badge&logo=android&logoColor=white"></a>
<a href="#installation"><img alt="Install" src="https://img.shields.io/badge/Install-d97757?style=for-the-badge&logo=gnubash&logoColor=white"></a>
<a href="#device-adaptation"><img alt="Adapt" src="https://img.shields.io/badge/Adapt-1f6feb?style=for-the-badge&logo=homeassistant&logoColor=white"></a>

<a href="https://github.com/stuttererchen/homeview/releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/stuttererchen/homeview?style=flat-square&label=Release&color=2997ff"></a>
<a href="LICENSE"><img alt="MIT License" src="https://img.shields.io/badge/License-MIT-555555?style=flat-square"></a>
<img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white">
<img alt="APK 1.37 MB" src="https://img.shields.io/badge/APK-1.37%20MB-41bdf5?style=flat-square&logo=homeassistant&logoColor=white">

![HomeView Home Screen](site/img/home.jpg)

</div>

## Features

<p align="center">
  <img src="site/img/standby-widgets.jpg" width="49%" alt="StandBy Mode & Widgets">
  <img src="site/img/control-center.jpg" width="49%" alt="Pull-down Control Center">
</p>

- **Pure Native, Zero WebView (1.37 MB APK)**: Built directly on standard Android Views & Canvas with a zero-dependency RFC6455 WebSocket client (`ws://` and `wss://`). Engineered for low-end wall-panel SoCs (e.g., PowerVR GE8300) with zero offscreen GPU layer bloat (`Layers Total: 0.00 KB`).
- **Auto-Discovery + Lovelace Sync**: Enter your Home Assistant URL and Long-Lived Access Token once. HomeView syncs your existing Lovelace / Bubble Card dashboard automatically—or auto-generates a multi-tab smart home dashboard straight from live Home Assistant states with zero YAML setup. Responsive 1/2/3-column grid for landscape, portrait, and square wall panels.
- **StandBy Mode & Live Activities**: Works both as a system Android DreamService screensaver and via in-app pull-down / idle timer. Displays large typography clocks, date (with optional Chinese lunar calendar), indoor/outdoor climate, PM2.5, 2×2 quick status tiles, and Live Activities for active vacuums & media players.
- **Control Center & 4 Palettes**: Pull down from the top-right to adjust hardware backlight and media volume, toggle Auto/Day/Night themes across 4 curated palettes, reload HA config, or open Wi-Fi / System Settings.
- **Keep Stock Intercom Intact**: Never uninstalls or disables vendor intercom/doorphone apps. Control Center includes a built-in **Stock Intercom / Apps** switcher so you can always jump back to answer calls or unlock building doors (long-press to pin your intercom app).
- **Rich Device Details & Adaptive Lighting**: Tap/long-press cards for liquid-glass detail overlays supporting dimming, Kelvin color temperature, RGB presets, Home Assistant `adaptive_lighting` integration, climate controls, covers, locks, and media players.
- **Presence-Aware Backlight & Hardware Keys**: Automatically dims when occupancy radar reports vacant and wakes on presence or touch; maps vendor physical panel button broadcasts (e.g., Judian M10's 3 bottom keys) to any Home Assistant entity or scene via `panel_profile`.

## Installation

No root, no system app modifications, fully reversible. Connect your computer and panel to the same LAN (or via USB).

### One-line Install (macOS / Linux)

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh | PANEL=192.168.1.50 bash
```

Pass Home Assistant credentials directly during install to avoid typing on small panels:

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh \
  | PANEL=192.168.1.50 HA_URL=http://192.168.1.10:8123 HA_TOKEN=<YOUR_LONG_LIVED_TOKEN> bash
```

If your intercom firmware blocks third-party HOME launchers, install the app-only variant (`homeview-app.apk`):

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh | PANEL=192.168.1.50 bash -s app
```

### Manual ADB Install

Download `homeview-standard.apk` (or `homeview-app.apk`) from [GitHub Releases](https://github.com/stuttererchen/homeview/releases/latest):

```bash
adb connect 192.168.1.50:5555
adb install -r homeview-standard.apk
adb shell appops set io.github.stuttererchen.homeview SYSTEM_ALERT_WINDOW allow
adb shell appops set io.github.stuttererchen.homeview WRITE_SETTINGS allow
adb shell cmd package set-home-activity io.github.stuttererchen.homeview/.MainActivity
adb shell settings put secure screensaver_enabled 1
adb shell settings put secure screensaver_components io.github.stuttererchen.homeview/.StandbyDreamService
adb shell am start -n io.github.stuttererchen.homeview/.MainActivity
adb shell cmd package compile -m speed -f io.github.stuttererchen.homeview
```

### Restore Stock Launcher / Intercom

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/restore.sh | PANEL=192.168.1.50 bash
# Add `-- --uninstall` to also remove HomeView
```

<a id="device-adaptation"></a>

## Device Adaptation & `panel_profile`

Fine-tune hardware brightness bounds (`minBrightness`/`maxBrightness`), physical key broadcasts (`physicalKeys`), orientation (`landscape`/`portrait`/`auto`), or explicit sensor/scene bindings via ADB without rebuilding:

```bash
adb shell "am broadcast -a io.github.stuttererchen.homeview.CONFIG -n io.github.stuttererchen.homeview/.ConfigReceiver --es panel_profile '{\"minBrightness\":10,\"maxBrightness\":255}'"
```

See [docs/PANEL_PROFILE.md](docs/PANEL_PROFILE.md), [site/agent.md](site/agent.md), and [site/adapt.md](site/adapt.md) for complete documentation, or run `tools/report.sh` and `tools/selftest.sh` to collect a sanitized diagnostic report for GitHub Issues.

## Building from Source

No Gradle required. Only JDK 8/11/17 and Android SDK (`platforms/android-29` + `build-tools`):

```bash
python3 build.py
# Outputs dist/homeview-standard.apk and dist/homeview-app.apk
```

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for codebase architecture.

## License

[MIT](LICENSE). Bundled Inter / Nunito fonts are licensed under the [SIL Open Font License](FONT-LICENSE-OFL.txt). Icons reference [Material Design Icons](https://pictogrammers.com/library/mdi/) (Apache 2.0). Documentation layout and non-destructive takeover philosophy are inspired by [Aerial](https://github.com/pengchujin/aerial-tv).
