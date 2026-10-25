# Hecker TV Ultra (Armaan Tech Tips Edition)

<div align="center">

![Hecker TV Ultra Screenshot](assets/screen.png)

**A high-performance, ultra-minimalist, telemetry-free custom home launcher for Android TV.**  
*Engineered for zero-jank 60 FPS navigation on Sony BRAVIA and Android TV devices.*

[![Platform](https://img.shields.io/badge/Platform-Android%20TV%20%7C%20Google%20TV-3DDC84?style=flat-square&logo=android)](https://github.com/Subset28/hecker-tv)
[![API](https://img.shields.io/badge/API-28%2B%20(Target%2034)-blue?style=flat-square)](https://github.com/Subset28/hecker-tv)
[![License](https://img.shields.io/badge/License-MIT-purple?style=flat-square)](LICENSE)
[![Frame Latency](https://img.shields.io/badge/Frame%20Latency-5ms%20Median-brightgreen?style=flat-square)](https://github.com/Subset28/hecker-tv)

</div>

---

## Highlights

- ⚡ **Zero-Jank Performance:** Custom lean view pipeline achieving **5 ms median frame latency** and **0 missed vsync frames** on real 4K TV hardware.
- 🎨 **Modern Minimalist UI:** Elegant typography, subtle letterspaced *Armaan Tech Tips* branding badge, and glowing Electric Cyan (`#38BDF8`) elevation focus rings.
- 📺 **Instant TV Inputs:** Direct one-click switching between HDMI inputs, cable/tuner, and external sources without fumbling for manufacturer remotes.
- 🎙️ **Intelligent Search:** Voice and typed search with local app auto-launching and fallback to YouTube TV/media search.
- 🍿 **Private Plex Integration:** Local-only "Continue Watching" and "On Deck" row fetched directly from your self-hosted Plex server (no external relays or token leaks).
- ⛅ **Live Weather & Clock:** Keyless, privacy-respecting live local weather fetched from Open-Meteo.
- 🛡️ **Built-in App Manager:** Hold any tile on the remote to reorder with a live tilt animation; hide bloatware apps; install sideloaded APKs directly from storage.

---

## Performance Benchmarks

Measured on physical **Sony BRAVIA 4K UR3** via `dumpsys gfxinfo`:

| Metric | Stock Google TV Launcher | Hecker TV Ultra |
|---|---|---|
| **Janky Frames** | ~29% – 82% | **< 2.5%** |
| **Median Frame Latency** | ~17 ms | **5 ms** |
| **Missed Vsync Frames** | 96+ | **0** |
| **Background Memory** | 180+ MB | **~38 MB** |

---

## Plex Integration (Optional)

Place your connection configuration in `/sdcard/tvhome/plex.json` (or `/sdcard/Android/data/com.hecking.tvlauncher/files/plex.json`):

```json
{
  "url": "http://192.168.1.50:32400",
  "token": "YOUR_PLEX_TOKEN"
}
```

Then toggle on **Plex** in Customize settings. Plain HTTP is strictly guarded and only allowed for RFC1918 private home subnets (`192.168.x.x`, `10.x.x.x`, `172.16.x.x`), ensuring your token never transmits over public networks.

---

## Building from Source

The project builds standalone using pure Java and Android SDK command-line tools without requiring Android Studio:

### Prerequisites
- JDK 17
- Android SDK Build-Tools 34.0.0 (`aapt2`, `d8`, `zipalign`, `apksigner`)
- Android 34 platform jar (`android.jar`)
- Release keystore (`tvhome-release.keystore`)

### Build Command
```powershell
.\build.ps1
```
Output APK is generated at `build\tvhome.apk`.

---

## Testing

- `tests\fake_plex.py` — Standalone local Python server mocking Plex MediaContainer XML/JSON endpoints for test suites.
- `tests\smoke.ps1` — Automated ADB smoke test verifying install, launch, D-pad traversal, and crash buffer integrity on emulators and real TVs.

---

## Author & License

Engineered by **Armaan Yadav** ([Subset28](https://github.com/Subset28)) · **Armaan Tech Tips**.  
Licensed under the [MIT License](LICENSE).
