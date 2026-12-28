# Hecker TV Ultra (Armaan Tech Tips Edition)

<div align="center">

![Hecker TV Ultra Screenshot](assets/screen.png)

**A calm, cozy home screen for Android TV. No ads, no tracking.**

[![Platform](https://img.shields.io/badge/Platform-Android%20TV%20%7C%20Google%20TV-3DDC84?style=flat-square&logo=android)](https://github.com/Subset28/hecker-tv)
[![API](https://img.shields.io/badge/API-28%2B%20(Target%2034)-blue?style=flat-square)](https://github.com/Subset28/hecker-tv)
[![License](https://img.shields.io/badge/License-MIT-purple?style=flat-square)](LICENSE)

</div>

---

## Highlights

- 🏔️ **A view that follows your day:** landscapes and city skylines that suit the time of day, with a new one every 15 minutes. Prefer one view? Keep the mountain photo in four kinds of light (morning, daylight, golden hour, night).
- 🎬 **Continue watching from Plex:** pause on a show and its artwork and title fill the screen. It talks only to a server on your home network.
- 🗂️ **Your apps, your order:** hold OK on an app to pick it up, move it with the arrows, press OK to drop it. Hide what you don't use, and give apps a row of their own with groups.
- 📺 **Inputs:** switch to HDMI, antenna or cable from the home screen, on TVs that let apps do so.
- 🎙️ **Search:** say or type an app, a show or a video.
- ⛅ **Clock and weather:** from Open-Meteo, no account or key.
- 📦 **Install app files:** choose an `.apk` from the TV's storage. Android always asks before installing.

---

## Performance

Measured on a **Sony BRAVIA 4K UR3** (Android 10, 2.2 GB of memory) with the same button presses, using `dumpsys gfxinfo` and `dumpsys meminfo`, on 2026-12-27:

| | Version 1 | Version 2.0 |
|---|---|---|
| Median frame | 5 ms | 5 ms |
| Slow frames while browsing | 0% | 0% |
| Opening from a fresh start | about 0.4 s | about 0.4 s |
| Memory behind another app | about 72 MB (one reading) | about 32 MB |

The memory figures are from before the animations and changing photos were added; with them, 2.0 uses about 45 to 60 MB while it is on screen. The first time each screen is used after an install or update, up to about 20% of frames can be slow, once. The first frames after a start or on coming home can also be slow. Version 1 was not measured right after an install.

---

## Plex Integration (Optional)

Place your connection configuration in `/sdcard/tvhome/plex.json` (or `/sdcard/Android/data/com.hecking.tvlauncher/files/plex.json`):

```json
{
  "url": "http://192.168.1.50:32400",
  "token": "YOUR_PLEX_TOKEN"
}
```

Then switch on **Continue watching** in Settings. Plain HTTP is strictly guarded and only allowed for RFC1918 private home subnets (`192.168.x.x`, `10.x.x.x`, `172.16.x.x`), ensuring your token never transmits over public networks.

---

## Building from Source

The project builds standalone using pure Java and Android SDK command-line tools without requiring Android Studio:

### Prerequisites
- JDK 17
- Android SDK Build-Tools 34.0.0 (`aapt2`, `d8`, `zipalign`, `apksigner`)
- Android 34 platform jar (`android.jar`)

The script looks for these in `~\tv-tools`; use `-Tools <folder>` for another place.

It signs with the release keystore when there is one. Otherwise it makes a local key and says so. Android only updates an app in place when both versions have the same key, so a TV with a build signed by another key needs that one uninstalled first.

### Build Command
```powershell
.\build.ps1
```
Output APK is generated at `build\tvhome.apk`.

---

## Testing

- `tests\fake_plex.py` — Standalone local Python server mocking Plex MediaContainer XML/JSON endpoints for test suites.
- `tests\smoke.ps1` — Automated ADB smoke test for the emulator: install, launch, D-pad, and no crashes. It never touches a real TV.

---

## Author & License

Engineered by **Armaan Yadav** ([Subset28](https://github.com/Subset28)) · **Armaan Tech Tips**.  
Licensed under the [MIT License](LICENSE). The background photos are CC0, from Wikimedia Commons: see [CREDITS.md](assets/backgrounds/CREDITS.md).
