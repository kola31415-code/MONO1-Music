package com.mono.music

/** JNI boundary for local ID3 metadata operations. */
internal object RustMusicCore {
    init { System.loadLibrary("mono_music_core") }
    external fun nativeValidateMetadata(title: String, artist: String, lyrics: String): Boolean
    external fun nativeReadMetadata(path: String): String?
    external fun nativeWriteMetadata(path: String, title: String, artist: String, lyrics: String, coverPath: String): Boolean
}
