# Rust core

This library is shared by MONO Music and MONO NODE. Android owns MediaSession,
document-picker and lifecycle integration. Metadata validation is performed in
Rust through JNI. Audio playback and the local Whisper runtime remain on-device.

Install Rust, Android NDK and cargo-ndk:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk
cargo test --manifest-path rust-core/Cargo.toml
```

No runtime network API is introduced by this native library.


ID3 title, artist, lyrics and front-cover metadata are read and written by the Rust core through JNI. Android retains file selection and a temporary-file/backup replacement flow; the media library and playback engine are still separate migration work.


The Rust core also scans the app's private local music directory, filters empty/non-regular files, sorts tracks by modification time, and enforces library count and aggregate-size limits. Android retains document-picker access and import into the app's private storage.
