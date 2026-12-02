<p align="center">
  <img src="docs/banner.png" alt="NightlyFox - PlayStation 5 emulator for Android" width="100%">
</p>

<p align="center">
  <b>English</b> · <a href="README.ru.md">Русский</a>
</p>

# NightlyFox

**NightlyFox is a PlayStation 5 emulator for Android (ARM64).** It combines a fast native emulation core written in C++
with a modern launcher written in Kotlin: a Liquid Glass interface, a PS Remote Play-style on-screen controller, one-tap
performance modes and first-class DualSense support.

> NightlyFox is not affiliated with Sony Interactive Entertainment. It ships **no games, keys or system software**.
> Use only game dumps that you own.

## Hollow Knight at 26–30 FPS on a POCO F6

<p align="center">
  <img src="docs/screenshots/hollow-knight-poco-f6.jpg" alt="Hollow Knight running in NightlyFox on a POCO F6" width="100%">
</p>

*Hollow Knight running in NightlyFox on a **POCO F6** (Snapdragon 8s Gen 3, 12 GB RAM), 26–30 FPS, with the performance
HUD in the top-left corner and the on-screen controller.*

| Game | Device | Result |
|------|--------|--------|
| Hollow Knight | POCO F6 (Snapdragon 8s Gen 3, Adreno 735, 12 GB) | **26–30 FPS** |
| Minecraft | POCO F6, *Stability* mode, Turnip v27.0.0R3 | **26–30 FPS** |
| Little Nightmares | POCO F6 | Crashes while compiling a shader: the core does not yet support a shader feature the game uses |

Results depend on the device, the GPU driver and the game; they are the author's own measurements, not guarantees. Heavy
3D titles are still far from playable on phones.

## Highlights

### Interface
- **Liquid Glass design**: frosted translucent surfaces with a specular sheen and a refractive rim over a living backdrop
  of floating PlayStation symbols; dialogs blur the content behind them where Android supports it.
- **PS5-style boot animation**, smooth page transitions, animated game tiles and a floating glass tab bar.
- **Portrait launcher** in the spirit of Yuzu/Eden: *Games*, *Search* and *Settings* tabs, a "Continue playing" card and
  live status chips (performance mode, GPU driver, connected controller).
- **Swipe to refresh** the library: pull down at the top or swipe up past the end of the list.
- **Four themes**: Standard, Dark (AMOLED), White and Neon.
- **English and Русский** interface, switchable at any time.

### Controls
- **PS Remote Play-style on-screen controller** with glass diamonds for L1/L2/R1/R2, a petal D-pad, glass face buttons,
  floating-sphere sticks, a touch pad, Options, L3/R3, a **PS** button (opens the game menu), a **Settings** button
  (quick settings) and a **Hide** button.
- **Layout editor** with size and opacity sliders, a magnet to the screen's centre lines and per-game or default saving.
- **DualSense support** over USB-C or Bluetooth, with a native HID mode (rumble, player LED); touch controls hide
  automatically while a gamepad is connected.

### Performance and stability
- **Performance modes**: *Stability*, *Balanced*, *Performance*, *Maximum* and *Custom*. A mode sets resolution, render
  scale, GPU clock, shader threads, GPU memory budget, upload buffer size, idle behaviour and an optional 30 FPS cap.
- **Per-game mode** and a community recommendation database (`assets/game_profiles.json`).
- **Automatic protection**: starts one tier lighter when the phone is already hot, offers a one-tap restart in *Stability*
  mode when it overheats, asks Android for sustained performance and hints about the busiest threads (ADPF).
- **Shader worker threads on slower CPU cores** (profile-controlled) so the game and renderer keep the fast ones.
- **Crash watchdog**: one automatic retry of a first launch that crashes, then a dialog with *Retry*, *GPU driver* and
  *Export diagnostics*. Shader pipeline creation is retried before the core gives up.
- **GPU driver manager**: bundled Mainline Turnip for Adreno 8xx, download or import Turnip builds (recommended for
  Adreno 7xx), global or per-game driver, shader cache size and a clear button.
- **Low and high resolutions**: 540p, 720p, 1080p and 1440p, plus render scale 50% / 75% / native.

### Library
- Scans a folder you choose (including SD cards), reads `param.sfo` and icons, searches by title or ID.
- Lists `.pkg` installers with a **PKG** badge. They cannot be launched directly: unpack them into a game folder
  (the one with `eboot.bin` and `sce_sys`) first.
- Per-game settings: performance mode, resolution, render scale, GPU driver, HUD, environment variables and presets.

### Performance HUD
A compact glass pill with a colour-coded FPS number (green / amber / red) and CPU, GPU, RAM, swap, temperature and battery
lines in three levels of detail. Drag it anywhere.

## Requirements
- Android 12 (API 31) or newer, ARM64.
- A Vulkan-capable Adreno GPU is recommended; 8 GB of RAM or more.
- A Turnip driver build suited to your GPU (Adreno 7xx devices should download one in *Settings → GPU driver*).
- Game dumps that you own, in a folder on internal storage or an SD card.

## Getting started
1. Install the APK built by GitHub Actions (see below).
2. Open NightlyFox and allow *All files access* when asked.
3. Tap **+** and choose the folder with your games; pull down to rescan.
4. *Settings → GPU driver*: install a recommended Turnip build for your GPU.
5. *Settings → Performance mode*: start with **Stability**, move up if the phone stays cool.
6. Tap a game. The first launch compiles shaders and is slower; later launches use the saved cache.

## Building
The repository contains the C++ core (`src/`, `CMakeLists.txt`, `3rdparty/`) and the Android launcher (`android/`).

```
git submodule update --init --recursive   # SDL3, libadrenotools, Vulkan headers, ...
```

The GitHub Actions workflow `.github/workflows/android.yml` builds FFmpeg, the native core (NDK 28) and the APK: push to
`main`, or run **NightlyFox APK** from the *Actions* tab, and download the APK from the run's artifacts.
Locally: build `kyty_emulator` with CMake into `_Build/android`, then `cd android && ./gradlew assembleRelease`.

Application id `com.nightlyfox.ps5`. Themes are generated from one table by `tools/gen_theme.py`.

## Known limitations
- Some games crash because the core does not support a shader or system feature they use. Please report them with an
  exported diagnostics ZIP (*Settings → General → Export diagnostics*) and the game's title ID.
- `.pkg` files must be unpacked before use; NightlyFox does not decrypt packages.
- The emulator has no PS home screen, so the **PS** button opens the NightlyFox game menu instead.
- PS5 Pro-only game features are not emulated.
- Performance on phones is limited; expect 30 FPS or less in anything but light games.

## Credits and license
NightlyFox is derived from the open-source **KytyPS5** project and its Android port, and uses SDL3, FEX, Mesa Turnip and
libadrenotools, among other projects. Thanks to all their authors. Licensed under **GPL-2.0**: see `LICENSE` and
`LICENSES/`. The original copyright notices must stay.

See [CHANGELOG.md](CHANGELOG.md) for what changed in each version.
