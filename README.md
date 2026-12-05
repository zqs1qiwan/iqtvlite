<div align="center">
  <p>
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="assets/logo-white-transparent.png" />
      <source media="(prefers-color-scheme: light)" srcset="assets/logo-transparent.png" />
      <img src="assets/logo-transparent.png" alt="IQTV Lite" width="300" />
    </picture><br />
    <strong>A clean, lightweight, fast-zapping IPTV player for Android TV &amp; TV boxes</strong><br />
    <sub>D-pad first · Hardware 4K HEVC/HDR · Direct RTP/UDP Multicast · Zero-PIN LAN WebUI</sub>
  </p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-2563EB.svg?style=flat-square" alt="License: GPLv3" /></a>
    <a href="https://github.com/zqs1qiwan/iqtvlite/releases/latest"><img src="https://img.shields.io/github/v/release/zqs1qiwan/iqtvlite?style=flat-square&color=16A34A&label=Release" alt="Latest Release" /></a>
    <a href="https://github.com/zqs1qiwan/iqtvlite/actions/workflows/apk.yml"><img src="https://github.com/zqs1qiwan/iqtvlite/actions/workflows/apk.yml/badge.svg" alt="Android CI" /></a>
    <img src="https://img.shields.io/badge/Universal-Android%207.0%2B-3DDC84?style=flat-square" alt="Universal Android TV 7.0+" />
    <img src="https://img.shields.io/badge/Legacy-Android%204.2%2B-16A34A?style=flat-square" alt="Legacy Android 4.2+" />
    <img src="https://img.shields.io/badge/Core-Kotlin%20%2B%20Rust-F97316?style=flat-square" alt="Kotlin + Rust" />
    <a href="https://zqs1qiwan.github.io/iqtvlite/#en/home"><img src="https://img.shields.io/badge/User%20Wiki-GitHub%20Pages-0EA5E9?style=flat-square" alt="User Wiki" /></a>
  </p>

  <p>
    <b>English</b> ·
    <a href="README.zh-CN.md">简体中文</a> ·
    <a href="https://zqs1qiwan.github.io/iqtvlite/#en/home">📖 User Wiki (GitHub Pages)</a>
  </p>
</div>

---

**IQTV Lite** is a native **Android TV** IPTV **player** built with Jetpack Compose for TV, Media3 ExoPlayer, and a Rust native core (`iqtvlite-capi`), engineered to stay snappy even on 512 MB–1 GB set-top boxes while delivering 4K HDR &amp; native LAN multicast playback.

> ⚠️ **Player Only:** IQTV Lite ships **no** built-in channels, playlists, EPG sources, or subscriptions. You bring your own M3U/TXT playlists and XMLTV guides.

> ### 📖 New here? **[Open Project Home &amp; User Wiki →](https://zqs1qiwan.github.io/iqtvlite/#en/home)**
> Full feature guides, multicast setup, remote keymaps, troubleshooting, and diagnostics — searchable in English &amp; Chinese.

---

## ✨ Features

### 🎬 Playback, Decoders &amp; Display
- **Hardware-First Ladder + Per-Channel Override**: Prioritizes `MediaCodec` hardware decoding (with 4K HEVC/HDR capabilities workarounds for legacy TV box firmwares) and gracefully falls back to decoder rebuild / FFmpeg on failure, while letting you pin **Force Hardware** or **Force Software** per channel.
- **Auto Frame Rate Matching (AFR)**: Debounced `1,200 ms` refresh-rate matching (`23.976` / `25 → 50Hz` / `29.97 → 59.94Hz`) with zero downscaling and zero HDMI flicker while channel surfing.
- **4K Anti-Artifacting**: Optional decoder reset when tuning into UHD/4K feeds to prevent green frames on older SoCs.
- **Audio-Only Mode &amp; Dual-Screen Multi-view**: Toggle video decoding off from the quick action bar for radio/background listening, or watch two live channels side-by-side via in-app PiP.

### 🔊 Audio Tuning
- **Per-Route Audio Delay (`±500 ms`)**: Independent lip-sync offsets remembered per output device (**Speaker**, **Bluetooth Audio**, **HDMI / ARC**).
- **150% Volume Boost**: Zero-dependency soft-clipped PCM loudness gain (`100%–150%`) with exact bypass (`0` CPU / `0` allocations) when untouched.
- **HDMI / eARC Passthrough & Decoder Preference**: Send raw AC-3 / E-AC-3 / Atmos / DTS / TrueHD bitstreams to an AV receiver or soundbar (boost/delay bypassed in passthrough), or set the PCM decoder priority for non-passthrough playback; built-in AC-3 frame resync fixes noise/silence from malformed frames.

### 🌐 Networking, Multicast &amp; EPG
- **Direct `rtp://` / `udp://` Multicast Engine**: Dedicated non-blocking socket reader with a **4 MB ring buffer** and dynamic Wi-Fi multicast locks alongside standard HTTP/udpxy support.
- **Dual-Stack IPv6 / IPv4 Preference**: Configurable IPv6-first (default) or IPv4-first resolution with seamless secondary-family fallback.
- **Multi-Source Racing**: HTTP(S) variants of one channel are probed concurrently (first healthy host wins, rest cancelled); recently healthy variants start directly by time-to-first-frame, and failing ones enter exponential-backoff cooldown.
- **Zero-Dependency RFC 8484 Encrypted DNS (DoH)**: Built-in **System DNS (Default)**, **AliDNS (`223.5.5.5`)**, **Tencent DNSPod (`doh.pub`)**, and **Cloudflare (`1.1.1.1`)** with a 256-entry TTL cache, LAN/IP bypass, and automatic system fallback.
- **SQLite EPG + `±12h` Guide Offset**: Off-thread XMLTV indexing into SQLite for millisecond channel switching, plus instant query-time timezone offset (`-12h .. +12h`).

### 📱 LAN WebUI, Search, Timer &amp; Diagnostics
- **Zero-PIN Home LAN WebUI &amp; Local Upload**: Scan the TV QR code from your phone to push URLs, **upload local `.m3u / .txt` files** offline, search &amp; trigger playback, edit global User-Agent / HTTP headers, tune network/EPG settings, and **export/restore full JSON backups**.
- **Channel Search &amp; Sleep Timer**: Built-in Pinyin-initial / keyword / number channel search overlay (`Search` quick action) plus `15–120 min` Sleep Timer countdown and Boot Auto-Start.
- **Live Stream Diagnostics &amp; `/api/diag`**: Real-time TV overlay (codec, FPS, decoder, AFR, audio route, DoH counters, RTP packet loss) plus one-click JSON diagnostics download from the WebUI (`GET /api/diag`).
- **YouTube-style Performance HUD (Stats for Nerds)**: Optional in-play overlay sampled once per second — live/nominal bitrate, resolution/FPS/AFR, codecs/HDR, buffer/time-to-first-frame, dropped frames/stalls, RTP loss. Uses a standalone composable with minimal recomposition cost.

---

## 🖼️ Screenshots

<table>
  <tr>
    <td width="50%" align="center">
      <img src="assets/screenshots/first-run-language.png" alt="First-Run Step 1 — Language Selection" />
      <br />
      <sub><b>First-Run Step 1 · Language Selection</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="assets/screenshots/first-run-setup.png" alt="First-Run Step 2 — QR Scan & Manual Source Setup" />
      <br />
      <sub><b>First-Run Step 2 · QR Scan &amp; Manual Source Setup</b></sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="assets/screenshots/player-infocard.png" alt="Player Info Card & Quick Actions" />
      <br />
      <sub><b>Two-Step Info Card &amp; Quick Actions</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="assets/screenshots/channel-drawer.png" alt="Channel List & EPG Timeline" />
      <br />
      <sub><b>Channel Browser &amp; EPG Schedule</b></sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="assets/screenshots/drawer-groups-sources.png" alt="Groups & Multi-Source Drawer" />
      <br />
      <sub><b>Groups &amp; Multi-Source Columns</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="assets/screenshots/settings.png" alt="7-Category Settings Center" />
      <br />
      <sub><b>7-Category Settings Center</b></sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="assets/screenshots/settings-playback.png" alt="Playback Settings" />
      <br />
      <sub><b>Playback · Per-Channel Decoder, AFR &amp; Audio DSP</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="assets/screenshots/stream-diag.png" alt="Live Stream Diagnostics" />
      <br />
      <sub><b>Live Stream Diagnostics View</b></sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="assets/screenshots/webui-qr.png" alt="Phone QR WebUI Setup" />
      <br />
      <sub><b>Phone QR Setup &amp; Backup</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="assets/screenshots/about-updates.png" alt="About & In-App Updates" />
      <br />
      <sub><b>About &amp; In-App Updater</b></sub>
    </td>
  </tr>
</table>

---

## 📦 Installation &amp; Quick Start

1. Pick the APK matching your Android version from Releases:
   - **Universal (Recommended)**: [**`IQTV-Lite-latest.apk`**](https://github.com/zqs1qiwan/iqtvlite/releases/latest/download/IQTV-Lite-latest.apk) (Android 7.0+ · 64-bit + 32-bit)
   - **Legacy Android 32-bit**: [**`IQTV-Lite-android4-legacy-latest.apk`**](https://github.com/zqs1qiwan/iqtvlite/releases/download/legacy-latest/IQTV-Lite-android4-legacy-latest.apk) (Android 4.2 ~ 6.0)
2. Sideload onto your Android TV or box via USB drive or `adb install -r IQTV-Lite-latest.apk`.
3. **2-Step First-Run Setup**: On first launch, choose **English / 简体中文**, then on the streamlined **First-Time Setup** screen either **scan the QR code with your phone** on the same Wi-Fi (playback starts automatically once pushed) or **manually enter your Playlist URL (`M3U` / `TXT`) and optional EPG URL** and press **Save &amp; Start Watching**.
4. Once inside the player, open **Settings → General → Phone QR Setup &amp; Backup** anytime to manage multiple sources, custom headers, DoH, AFR, `/api/diag`, and full JSON backups, or browse the [**Interactive User Wiki**](https://zqs1qiwan.github.io/iqtvlite/#en/getting-started).

---

## 🎮 Remote Control Shortcuts

| Key | Default Action | Notes |
| --- | --- | --- |
| `↑` / `↓` | Previous / Next channel | Immediate tune + bottom info card |
| `OK` / `Enter` | Two-step info console | 1st press: channel + Now/Next EPG · 2nd press / `↓`: Recent &amp; 8 Quick Actions |
| `←` | Open sidebar columns | **Channels + EPG → Groups → Sources** |
| `→` | Previous channel | Quick swap back (or swaps PiP windows in Multi-view) |
| `0–9` | Numeric jump | Real-time top-right match list |
| `Back` | Close / 2x Exit | Dismisses top layer, or double-Back to exit fullscreen |

<p align="center">
  <img src="assets/screenshots/numeric-jump.png" alt="Numeric Direct Tuning & Real-Time Candidate List" width="680" />
  <br />
  <sub><b>Numeric Direct Tuning · Real-time top-right match list with D-pad candidate selection</b></sub>
</p>

> Customize per-action short/long press keys under **Settings → Remote Control**, or open the full [**Wiki Remote Guide**](https://zqs1qiwan.github.io/iqtvlite/#en/ui-remote).
