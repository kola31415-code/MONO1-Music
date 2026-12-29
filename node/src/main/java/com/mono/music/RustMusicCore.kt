package com.mono.music

/** JNI boundary for native validation and future local media processing. */
internal object RustMusicCore {
    init { System.loadLibrary("mono_music_core") }
    external fun nativeValidateMetadata(title: String, artist: String, lyrics: String): Boolean
}
