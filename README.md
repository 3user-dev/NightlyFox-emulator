# NightlyFox

PlayStation 5 emulator for Android (ARM64), built from open-source parts:

* **Emulation core** – C++ (`src/`, `CMakeLists.txt`, `3rdparty/`): the KytyPS5 Android port. Guest x86-64 code runs on an
  embedded FEXCore JIT, GPU work is translated to Vulkan (Adreno + Mesa Turnip).
* **Launcher** – Kotlin/Java (`android/`): dark PS5-style UI with two tabs, **Games** and **Settings**. English only for now.

> Not affiliated with Sony Interactive Entertainment. No games, keys or system software are included.
> Use only game dumps that you own.

## Build

```
git submodule update --init --recursive      # SDL3, libadrenotools, Vulkan headers, ... (needed by CMake)
```

The GitHub Actions workflow `.github/workflows/android.yml` builds FFmpeg, the native core (NDK 28) and the APK.
Locally: build `kyty_emulator` with CMake into `_Build/android`, then `cd android && ./gradlew assembleRelease`.

Application id: `com.nightlyfox.ps5`. Kotlin namespace stays `com.kytyps5.android` because the native JNI bindings use it.

## License

GPL-2.0 (see `LICENSE` and `LICENSES/`), inherited from KytyPS5.
