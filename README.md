# IL2CPP Toolkit

Native Android developer application (Kotlin, Jetpack Compose, and Rust JNI) with exactly **two core modules** for authorized static inspection of Unity IL2CPP builds:

1. **Metadata Dumper** — Imports `libil2cpp.so` and `global-metadata.dat` via zero-permission Android Storage Access Framework, validates headers/versions (`v24`, `v27`, `v29`, `v31`), cross-references verifiable ELF symbols, and exports `dump.cs`, `script.json`, `stringliteral.json`, `il2cpp.h`, and `.zip` bundles.
2. **Static Analyzer** — Inspects ELF32/ELF64 headers, segments, sections, symbols, build ID, searchable expandable classes/methods/fields/events, verified `PT_LOAD` `VA ↔ RVA ↔ File Offset` conversions, compatibility diagnostics, and exportable `static_analysis_report.json`.

## Verified Crate & License Audit

- **`il2cpp_dumper` (`8.5.0`, MIT License)**: Published on crates.io (Rodroidmods), targets `edition = "2024"` and bundles a relative path dependency (`dotnetdll = { path = "dotnetdll-main" }`) plus CLI dependencies (`clap`, `dialoguer`, `indicatif`).
- **This repository's Rust engine (`rust_engine/il2cpp_toolkit_engine/`)**: A clean, MIT-licensed, zero-unsafe, bounds-checked native crate with optional Android JNI bindings (`jni = "0.21"`) and cooperative atomic cancellation, avoiding unverified upstream path dependencies for reliable Android cross-compilation.

## Remote Rust + Android NDK Builds (Free GitHub Actions)

Cloud environments without Rust or Android NDK installed cannot compile native `.so` binaries locally. Push this repository to GitHub to run `.github/workflows/android.yml` on free Ubuntu runners, which:

1. Installs Rust stable + `aarch64-linux-android`, `armv7-linux-androideabi`, and `x86_64-linux-android` targets.
2. Runs `cargo test --no-default-features` (host unit tests).
3. Cross-compiles `libil2cpp_toolkit_engine.so` via `cargo-ndk` into `app/src/main/jniLibs/<abi>/`.
4. Runs `./gradlew :app:testDebugUnitTest` (JVM unit + Robolectric Compose UI tests).
5. Assembles and verifies `app/build/outputs/apk/debug/app-debug.apk` includes all `.so` libraries and uploads both artifacts.

## Honest Technical Limitations

- **Runtime backend fallback**: When `libil2cpp_toolkit_engine.so` is not bundled in a build (e.g., builds produced without NDK/Rust installed), the app automatically executes the matching pure-Kotlin safe parser and reports the active backend honestly in Settings and Diagnostics.
- **`DummyDLL` format**: Explicitly marked **Unsupported** because emitting valid ECMA-335 .NET PE assemblies requires a dedicated .NET writer (such as `dotnetdll` or Mono.Cecil).
- **Stripped binaries**: Release `libil2cpp.so` binaries normally strip `.symtab`; missing RVAs, VAs, file offsets, and field offsets are reported as `<unavailable>` rather than fabricated.
- **Protected/encrypted files**: Files with invalid magic or high entropy are flagged and rejected safely; no decryption, unpacking, runtime memory manipulation, or anti-cheat bypass is implemented.
