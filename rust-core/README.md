# Rust core

The Rust library is shared by MONO Music and MONO NODE. Android continues to own
MediaSession, document-picker and lifecycle integration. Metadata validation is
performed in Rust through JNI. The audio player and local Whisper runtime remain
on-device; no network API is introduced.

## Local build

Install Rust, Android NDK and cargo-ndk:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk
cargo test --manifest-path rust-core/Cargo.toml
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o app/src/main/jniLibs build --release --manifest-path rust-core/Cargo.toml
```

Copy the generated `libmono_music_core.so` ABI directories to
`node/src/main/jniLibs` as well before building MONO NODE.
