# MONO NODE

Offline Android music player with smartwatch media controls and local speech-to-text (version 1.4).

## Features

- Plays audio imported through Android's system document picker.
- Offline Russian speech recognition: MP3 → text using the Vosk Small Russian model.
- Copies or exports transcripts as UTF-8 TXT files.
- MediaSession controls for compatible Wear OS watches and Bluetooth remotes.
- Audio, model files, transcripts and crash diagnostics stay on the device.

## Offline transcription

The Russian Vosk model is downloaded by the GitHub Actions build and bundled into the MONO NODE APK. On first use, the app copies it into private app storage. Recognition and MP3 decoding then run entirely on-device; the app does not request the INTERNET permission and does not upload audio.

The bundled model is `vosk-model-small-ru-0.22` (approximately 45 MB). It is compact and works on modest phones, but recognition quality and punctuation may be lower than larger Whisper models. The APK is correspondingly larger. The model is provided by the Vosk project; see the [official model catalogue](https://alphacephei.com/vosk/models) for model details and licensing.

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

The standalone Gradle command expects the model directory at `node/src/main/assets/vosk-model-small-ru-0.22/`. GitHub Actions downloads and prepares it automatically before building.

APK output: `node/build/outputs/apk/debug/node-debug.apk`.
The app ID is `com.mono.node`, so it can be installed alongside MONO Music.

## Security

- No INTERNET, Bluetooth, contacts, location or broad storage permission is declared.
- Audio is selected through Android's document picker and stored in app-private storage.
- Imports are limited to 300 MiB per track, 1 GiB total and 500 tracks.
- The transcription activity is not exported to other apps.
- The media-session service remains exported for Android and watch controllers; its Media3 callback limits external controllers to playback, seeking and read-only metadata commands.
- Cleartext traffic and Android backup are disabled.
- Crash reports remain local unless the user explicitly copies them.

The APK is a debug build until a release signing key and release process are configured.
