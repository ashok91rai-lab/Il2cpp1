package com.example.engine

/**
 * JNI bridge for the native Rust engine (`rust_engine/il2cpp_toolkit_engine`).
 *
 * Cross-compilation runs remotely via GitHub Actions (`.github/workflows/android.yml`) using
 * `cargo-ndk` to emit `libil2cpp_toolkit_engine.so` for `arm64-v8a`, `armeabi-v7a`, and `x86_64`
 * into `app/src/main/jniLibs/<abi>/`. When those `.so` artifacts are present in the APK,
 * this bridge loads automatically and reports `EngineBackend.RUST_JNI`. Otherwise it falls back
 * transparently to the matching pure-Kotlin safe binary parser and exposes the exact reason.
 */
object NativeEngineBridge {

    private const val LIB_NAME = "il2cpp_toolkit_engine"

    val isAvailable: Boolean
    val unavailableReason: String?
    val loadedVersion: String?

    init {
        var loaded = false
        var reason: String? = null
        var version: String? = null
        try {
            System.loadLibrary(LIB_NAME)
            loaded = true
            version = runCatching { nativeEngineVersion() }.getOrNull()
        } catch (_: UnsatisfiedLinkError) {
            reason = "lib$LIB_NAME.so is not bundled in this APK. Build via GitHub Actions (cargo-ndk) to bundle arm64-v8a/armeabi-v7a/x86_64 Rust libraries."
        } catch (err: SecurityException) {
            reason = "Native library load blocked: ${err.message}"
        }
        isAvailable = loaded
        unavailableReason = reason
        loadedVersion = version
    }

    fun activeBackend(): EngineBackend =
        if (isAvailable) EngineBackend.RUST_JNI else EngineBackend.KOTLIN_SAFE

    /**
     * Safely calls the Rust ELF inspector when the JNI library is bundled.
     * Returns null if unavailable or if an unexpected linkage issue occurs.
     */
    fun inspectElfJsonSafe(bytes: ByteArray, fileName: String): String? {
        if (!isAvailable) return null
        return runCatching { nativeInspectElfJson(bytes, fileName) }.getOrNull()
    }

    /**
     * Safely calls the Rust IL2CPP metadata inspector when the JNI library is bundled.
     * Returns null if unavailable or if an unexpected linkage issue occurs.
     */
    fun inspectMetadataJsonSafe(bytes: ByteArray, fileName: String): String? {
        if (!isAvailable) return null
        return runCatching { nativeInspectMetadataJson(bytes, fileName) }.getOrNull()
    }

    external fun nativeEngineVersion(): String
    external fun nativeInspectElfJson(bytes: ByteArray, fileName: String): String
    external fun nativeInspectMetadataJson(bytes: ByteArray, fileName: String): String
    external fun nativeCancel(): Unit
}
