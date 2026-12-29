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


For the app library, Rust can also build a metadata index containing each track's
path, size, modification timestamp, title and artist. The Android app persists
that compact index in its private SharedPreferences store and passes it back to
Rust on the next refresh. Rust reuses cached tags only when both file size and
modification timestamp match; otherwise it rereads the MP3 ID3 tags. The cache
is bounded to 1 MB on input and the library scan remains bounded by track count
and aggregate file size.
