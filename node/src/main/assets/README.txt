The build workflow downloads the multilingual Whisper Tiny model (ggml-tiny.bin)
into this directory before assembling MONO NODE. The model is packaged in the APK
and copied to app-private storage on first use. The application does not download
models or make network requests at runtime.
