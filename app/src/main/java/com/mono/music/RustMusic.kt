package com.mono.music

/** Optional native helper; retain the Kotlin implementation on host builds. */
object RustMusic {
    private val available = try {
        System.loadLibrary("mono_music_core")
        true
    } catch (_: UnsatisfiedLinkError) { false }

    @JvmStatic private external fun nativeDisplayName(filename: String): String?

    @JvmStatic private external fun nativeSafeFilename(filename: String): String?

    fun safeFilename(filename: String): String =
        (if (available) nativeSafeFilename(filename) else null)
            ?: filename.replace(Regex("[^A-Za-z0-9А-Яа-яЁё._ -]"), "_")
                .trim().take(100).ifBlank { "audio_file" }

    fun displayName(filename: String): String =
        (if (available) nativeDisplayName(filename) else null)
            ?: filename.substringAfter('_', filename).substringBeforeLast('.', filename)
}
