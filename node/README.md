# MONO NODE

Offline Android music player with smartwatch media controls and local song-lyrics transcription (version 1.5).

## Features

- Plays audio imported through Android's system document picker.
- Transcribes the currently playing MONO NODE MP3 track into text, with automatic language detection.
- Uses embedded MP3 lyrics when available; otherwise runs Whisper Small locally.
- Copies or exports the resulting text as UTF-8 TXT.
- MediaSession controls for compatible Wear OS watches and Bluetooth remotes.
- Audio, model files, transcripts and crash diagnostics stay on the device.

## Offline lyrics transcription

The app uses the multilingual Whisper Small model (ggml-small.bin, approximately 466 MiB) through the Android whisper.cpp runtime. GitHub Actions downloads the model and verifies its published SHA-1 before bundling it into the APK. At runtime, the model is copied from app assets into the app's cache and inference runs locally. No network connection or API key is used.

When a track contains lyrics in its MP3 tags, MONO NODE uses those lyrics first. Otherwise, it decodes the current MP3 to temporary 16 kHz mono WAV audio and transcribes it with multilingual Whisper language detection. The temporary WAV is deleted after recognition.

**Important limitation:** Whisper is a general multilingual speech-recognition model, not a model fine-tuned specifically for singing. It can produce more coherent results than the previous small Vosk speech model, but loud accompaniment, unusual vocal delivery, backing vocals and unclear pronunciation can still cause mistakes. The app does not promise a perfect lyric transcript.

The model is large, so the APK and the first model load require substantial storage. The model also needs several hundred MiB of working memory. The Android runtime currently targets ARM64 devices.

## Smartwatch setup

1. Install MONO NODE on the phone.
2. Pair the watch through the manufacturer's normal setup.
3. Start playback in MONO NODE.
4. Open the watch's media controls and select the phone's media session if prompted.

No companion app, account, cloud service or Bluetooth permission is required for standard media-session controls. Watch UI and compatibility depend on the watch and its operating system. MONO NODE does not promise standalone playback on the watch.

## Build

From the repository root:

```bash
gradle :node:assembleDebug
```

The standalone Gradle command expects the model at node/src/main/assets/models/ggml-small.bin. GitHub Actions downloads and prepares it automatically before building.

APK output: node/build/outputs/apk/debug/node-debug.apk.
The app ID is com.mono.node, so it can be installed alongside MONO Music.

## Security

- No INTERNET, Bluetooth, contacts, location or broad storage permission is declared.
- Audio is imported through Android's document picker and stored in app-private storage.
- Imports are limited to 300 MiB per track, 1 GiB total and 500 tracks.
- The transcription activity is not exported to other apps.
- The media-session service remains exported for Android and watch controllers; its Media3 callback limits external controllers to playback, seeking and read-only metadata commands.
- Cleartext traffic and Android backup are disabled.
- Crash reports remain local unless the user explicitly copies them.

The APK is a debug build until a release signing key and release process are configured.
