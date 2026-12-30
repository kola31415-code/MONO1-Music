# Rust core

This crate is shared by MONO Music and MONO NODE. It owns the local media
library's data operations and is called from Android through JNI.

## Operations implemented in Rust

- ID3 title, artist and lyrics reading/writing, and front-cover artwork.
- MP3 input validation, including extension and file-size checks.
- Atomic metadata replacement: write and sync a same-directory temporary
  MP3, then rename it over the original only after the ID3 update succeeds.
- Local library scan with per-track, total-byte and track-count limits.
- A bounded metadata index that reuses title/artist values only when the file
  size and modification timestamp still match.
- Case-insensitive title, artist and file-name search, playlist-membership
  filtering, and title/artist sorting for MONO NODE.
- Import finalization: verify the temporary file, enforce library quotas and
  atomically move it into the app's private music directory.
- Optional offline Whisper transcription for MONO NODE, built with the
  `whisper` Cargo feature.

## Android responsibilities

Kotlin retains Android-specific integration: document picker and
`ContentResolver` streams, `MediaCodec` audio decoding to mono 16 kHz PCM,
Media3 playback/session control, UI, app lifecycle and SharedPreferences.
Search, ID3 parsing, library indexing, import finalization and transcription
inference run in Rust when the native library is available.

## Building

Install Rust, Android NDK, CMake and cargo-ndk. Add the Android targets:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk
```

Run core tests without Whisper:

```sh
cargo test --manifest-path rust-core/Cargo.toml
```

Run tests with the Whisper feature:

```sh
WHISPER_DONT_GENERATE_BINDINGS=1 cargo test --manifest-path rust-core/Cargo.toml --features whisper
```

The MONO Music Android target builds the default Rust feature set. MONO NODE
builds the same crate with `--features whisper` and packages the multilingual
quantized Whisper Tiny Q5_1 model as an APK asset. The CI workflow fetches Cargo dependencies
and the model before packaging.

## Offline behaviour

Neither Android manifest requests the `INTERNET` permission. Playback, ID3
editing, library management and Whisper inference are designed to work without
network access after installation. The standard CI build still downloads Rust
crates and the Whisper model; for a fully disconnected rebuild, those build
inputs and the model asset must already be present in the local cache/source
tree.

Whisper is provided by `whisper-rs`, Rust bindings to the bundled
`whisper.cpp` inference engine. The Rust API and JNI integration are Rust;
the low-level inference implementation includes native C/C++ code compiled
into the Android library.
