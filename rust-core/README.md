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
