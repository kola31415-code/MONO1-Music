# MONO NODE

An independently installable offline music player with smartwatch media controls (version 1.4).

## What it does

- Plays audio files imported through Android's system document picker.
- Publishes playback state and track metadata through AndroidX Media3 MediaSession.
- Supports standard play/pause, previous-track and next-track media commands, including legacy platform skip actions used by some watch controllers.
- Lets compatible Wear OS watches and Bluetooth media remotes control playback through Android's system media controls.
- Keeps imported audio and crash diagnostics in this app's private storage.

## Offline lyrics recognition

- MP3 files can be transcribed locally with the multilingual Whisper Tiny model.
- The model is included in APK builds and copied into app-private storage on first use; the app does not download it.
- Russian and English are supported through automatic language detection.
- The recognized lyrics appear in the MP3 editor and can be reviewed and saved to the MP3 tags.
- Singing, instrumental accompaniment, effects and rap may reduce recognition accuracy. Recognition is limited to 20 minutes per track.

The APK is larger because it contains the speech-recognition model and native libraries.

## Smartwatch setup

1. Install MONO NODE on the Android phone.
2. Pair the watch with the phone using the watch manufacturer's normal setup process.
3. Open MONO NODE and start a playlist.
4. On the watch, open its media controls / media player screen and select the phone's active media session if prompted.

No separate watch companion app, account, cloud service, or Bluetooth permission is required for standard media-session controls. Actual watch UI and compatibility depend on the watch model and its operating system. MONO NODE does not promise standalone playback on the watch.

## Build

From the repository root:

```bash
gradle :node:assembleDebug
```

APK output:

`node/build/outputs/apk/debug/node-debug.apk`

The app ID is `com.mono.node`, so it can be installed alongside the original MONO Music app.

## Security notes

- No INTERNET, Bluetooth, contacts, location, or broad storage permission is declared.
- Audio is selected using Android's system document picker and copied into app-private storage.
- Imports are capped at 300 MiB per track and 1 GiB total, with a maximum of 500 tracks.
- The media-session service is exported so Android and watch media controllers can connect; the session grants only limited playback and metadata commands.
- Android cleartext traffic is disabled.
- Android backup is disabled.
- The crash report remains local unless the user explicitly copies it.

The APK is a debug build until a release signing key and release process are configured.
