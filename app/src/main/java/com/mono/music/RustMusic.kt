package com.mono.music

/** Optional native helper; retain the Kotlin implementation on host builds. */
object RustMusic {
    private val available = try {
        System.loadLibrary("mono_music_core")
        true
    } catch (_: UnsatisfiedLinkError) { false }

    @JvmStatic private external fun nativeDisplayName(filename: String): String?

    fun displayName(filename: String): String =
        (if (available) nativeDisplayName(filename) else null)
            ?: filename.substringAfter('_', filename).substringBeforeLast('.', filename)
}
