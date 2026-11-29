# NightlyFox

PlayStation 5 emulator for Android (ARM64), built from open-source parts:

* **Emulation core** – C++ (`src/`, `CMakeLists.txt`, `3rdparty/`). Guest x86-64 code runs on an embedded FEXCore JIT,
  GPU work is translated to Vulkan (Adreno + Mesa Turnip).
* **Launcher** – Kotlin/Java (`android/`): dark PS5-style portrait UI with bottom navigation (**Games**, **Search**, **Settings**); the game itself runs in landscape. English only for now.

> Not affiliated with Sony Interactive Entertainment. No games, keys or system software are included.
> Use only game dumps that you own.

## Build

```
git submodule update --init --recursive      # SDL3, libadrenotools, Vulkan headers, ... (needed by CMake)
```

The GitHub Actions workflow `.github/workflows/android.yml` builds FFmpeg, the native core (NDK 28) and the APK.
Locally: build `kyty_emulator` with CMake into `_Build/android`, then `cd android && ./gradlew assembleRelease`.

Application id: `com.nightlyfox.ps5`. Package / namespace: `com.nightlyfox.ps5`.

## License

GPL-2.0 (see `LICENSE` and `LICENSES/`). Keep these files and the copyright headers in the source files.

## Credits

NightlyFox is derived from the open-source KytyPS5 project and its Android port (GPL-2.0). Thanks to their authors.
The GPL requires this attribution and the original copyright notices to stay.
