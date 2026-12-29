package com.mono.music

/** Small JNI boundary for validation and future native media processing. */
internal object RustMusicCore {
    init {
        System.loadLibrary("mono_music_core")
    }

    external fun nativeValidateMetadata(title: String, artist: String, lyrics: String): Boolean
}
