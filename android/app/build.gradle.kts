import java.io.IOException
import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
}

// SDL3's Java glue (SDLActivity and friends) is consumed straight from the SDL3 submodule.
val sdlJavaDir = rootProject.file("../3rdparty/SDL3/android-project/app/src/main/java")

// The emulator's native libraries from the NDK build (_Build/android at the repo root by default;
// override with -PnightlyfoxNativeDir=...). Staged into src/main/jniLibs/arm64-v8a by syncNightlyFoxNativeLibs
// so the normal jniLibs merge picks them up. Missing sources are not an error: GameActivity
// reports the missing library at runtime instead.
val nightlyfoxNativeDir: File = rootProject.file(
    providers.gradleProperty("nightlyfoxNativeDir").getOrElse("../_Build/android")
)
// SDL3 is built shared and must ship beside libmain.so (SDLActivity loads it first).
// libadrenotools' hook libraries are dlopen()ed from nativeLibraryDir when --gpu-driver selects a
// custom Vulkan driver.
val adrenotoolsHookDir: File = nightlyfoxNativeDir.resolve("3rdparty/libadrenotools/src/hook")
val nightlyfoxNativeLibs: Map<String, File> = mapOf(
    "libSDL3.so" to nightlyfoxNativeDir.resolve("3rdparty/SDL3/libSDL3.so"),
    "libmain.so" to nightlyfoxNativeDir.resolve("libmain.so"),
) + listOf("libhook_impl.so", "libmain_hook.so", "libfile_redirect_hook.so", "libgsl_alloc_hook.so")
    .associateWith { adrenotoolsHookDir.resolve(it) }
val nightlyfoxJniLibsDir: File = layout.projectDirectory.dir("src/main/jniLibs/arm64-v8a").asFile

// Khronos validation layer for KYTY_VK_VALIDATION runs, packaged only on request:
// -PnightlyfoxValidationLayer=<path to the arm64-v8a libVkLayer_khronos_validation.so> (Android loads
// layers from the app's own nativeLibraryDir). Without the property a staged copy is removed, so
// normal builds never ship it.
val validationLayerName = "libVkLayer_khronos_validation.so"
val validationLayer: File? = providers.gradleProperty("nightlyfoxValidationLayer").orNull?.let { file(it) }

val syncNightlyFoxNativeLibs = tasks.register("syncNightlyFoxNativeLibs") {
    description = "Copies the emulator's native libraries into src/main/jniLibs/arm64-v8a (if present)."
    nightlyfoxNativeLibs.forEach { (name, source) ->
        inputs.files(source).optional().withPropertyName("nightlyfoxNative_$name")
        outputs.file(nightlyfoxJniLibsDir.resolve(name))
    }
    inputs.property("nightlyfoxValidationLayer", validationLayer?.path ?: "")
    validationLayer?.let { inputs.file(it).withPropertyName("nightlyfoxValidationLayerFile") }
    outputs.file(nightlyfoxJniLibsDir.resolve(validationLayerName))
    doLast {
        val layer = validationLayer
        val stagedLayer = nightlyfoxJniLibsDir.resolve(validationLayerName)
        if (layer == null) {
            stagedLayer.delete()
        } else {
            if (!layer.isFile) {
                throw GradleException("nightlyfoxValidationLayer: ${layer.path} is not a file")
            }
            nightlyfoxJniLibsDir.mkdirs()
            layer.copyTo(stagedLayer, overwrite = true)
            logger.lifecycle("Staged $validationLayerName from ${layer.path}")
        }
        nightlyfoxNativeLibs.forEach { (name, source) ->
            val staged = nightlyfoxJniLibsDir.resolve(name)
            if (source.isFile) {
                nightlyfoxJniLibsDir.mkdirs()
                source.copyTo(staged, overwrite = true)
                logger.lifecycle("Staged $name from ${source.path}")
            } else {
                staged.delete()
                logger.warn("$name not found at ${source.path}; building without it")
            }
        }
    }
}

// GPU driver packages bundled as assets (DefaultGpuDriverSetup installs them on supported GPUs). They are
// downloaded at build time and pinned by sha256 so no binary is committed; -PnightlyfoxBundleDrivers=false skips
// them, and a failed download only warns (the app then falls back to the system driver).
data class BundledDriverPackage(val fileName: String, val url: String, val sha256: String)

val bundledDriverPackages = listOf(
    BundledDriverPackage(
        fileName = "mainline-turnip-v32.zip",
        url = "https://github.com/whitebelyash/AdrenoToolsDrivers/releases/download/tu_v32/mainline-turnip-V32.zip",
        sha256 = "a40b086926916e3960c832fce3014c26ec946b956c46681a726d927e2700ad10",
    ),
)
val bundleDrivers: Boolean = providers.gradleProperty("nightlyfoxBundleDrivers").getOrElse("true").toBoolean()
val bundledDriverAssetsDir: File = layout.buildDirectory.dir("generated/bundledDriverAssets").get().asFile
val bundledDriverDir: File = bundledDriverAssetsDir.resolve("gpu_drivers")

fun sha256Of(file: File): String = MessageDigest.getInstance("SHA-256")
    .digest(file.readBytes())
    .joinToString("") { "%02x".format(it) }

val fetchBundledDrivers = tasks.register("fetchBundledDrivers") {
    description = "Downloads the checksum-pinned GPU driver packages bundled into the APK's assets."
    outputs.dir(bundledDriverDir)
    onlyIf { bundleDrivers }
    doLast {
        bundledDriverDir.mkdirs()
        // Remove assets staged by earlier builds; only V32 is bundled now.
        bundledDriverDir.listFiles()?.filter { old -> bundledDriverPackages.none { it.fileName == old.name } }
            ?.forEach { it.delete() }
        bundledDriverPackages.forEach { pkg ->
            val target = bundledDriverDir.resolve(pkg.fileName)
            if (target.isFile && sha256Of(target) == pkg.sha256) return@forEach
            val partial = bundledDriverDir.resolve(pkg.fileName + ".part")
            try {
                URI(pkg.url).toURL().openStream().use { input ->
                    partial.outputStream().use { input.copyTo(it) }
                }
                val actual = sha256Of(partial)
                if (actual != pkg.sha256) {
                    throw GradleException("${pkg.fileName}: sha256 $actual does not match the pinned ${pkg.sha256}")
                }
                partial.renameTo(target)
                logger.lifecycle("Bundled ${pkg.fileName}")
            } catch (e: IOException) {
                target.delete()
                logger.warn("Could not download ${pkg.url} (${e.message}); building without ${pkg.fileName}")
            } finally {
                partial.delete()
            }
        }
    }
}

tasks.named("preBuild") {
    dependsOn(syncNightlyFoxNativeLibs)
    dependsOn(fetchBundledDrivers)
}

android {
    namespace = "com.nightlyfox.ps5"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nightlyfox.ps5"
        minSdk = 31
        targetSdk = 35
        // CI passes -PnightlyfoxVersionCode=<run number> -PnightlyfoxVersionName=<release version> so every
        // published APK installs over the previous one.
        versionCode = providers.gradleProperty("nightlyfoxVersionCode").getOrElse("1").toInt()
        versionName = providers.gradleProperty("nightlyfoxVersionName").getOrElse("1.11.0")

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // Release signing from the environment (CI secrets); without NIGHTLYFOX_KEYSTORE_FILE the release APK
    // is left unsigned and local builds keep using the debug key.
    val releaseKeystore = System.getenv("NIGHTLYFOX_KEYSTORE_FILE")?.takeIf { it.isNotEmpty() }?.let { file(it) }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("NIGHTLYFOX_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NIGHTLYFOX_KEY_ALIAS")
                keyPassword = System.getenv("NIGHTLYFOX_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // A fresh fork does not inherit the upstream GitHub Actions signing secrets.
            // Fall back to an installable debug-signed APK rather than publishing an unsigned APK.
            // Configure NIGHTLYFOX_* signing secrets for stable upgrade-compatible releases.
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // SDL's nativeRunMain dlopen()s libmain.so by its nativeLibraryDir path, so it must be extracted.
        jniLibs {
            useLegacyPackaging = true
        }
    }

    sourceSets {
        getByName("main") {
            java.directories.add(sdlJavaDir.path)
            assets.directories.add(bundledDriverAssetsDir.path)
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20180813")
}
