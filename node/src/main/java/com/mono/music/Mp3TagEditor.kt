package com.mono.music

import org.json.JSONObject
import java.io.File

data class Mp3Metadata(
    val title: String = "",
    val artist: String = "",
    val lyrics: String = "",
    val artwork: ByteArray? = null
)

object Mp3TagEditor {
    fun read(file: File): Mp3Metadata {
        require(file.isFile && file.extension.equals("mp3", ignoreCase = true))
        val json = RustMusicCore.nativeReadMetadata(file.absolutePath)
            ?: throw IllegalStateException("Rust core не смог прочитать ID3-теги")
        val data = JSONObject(json)
        return Mp3Metadata(
            title = data.optString("title", ""),
            artist = data.optString("artist", ""),
            lyrics = data.optString("lyrics", ""),
            artwork = RustMusicCore.nativeReadArtwork(file.absolutePath)
        )
    }

    fun write(file: File, title: String, artist: String, lyrics: String, coverFile: File?) {
        require(file.isFile && file.extension.equals("mp3", ignoreCase = true))
        require(file.length() in 1..(300L * 1024L * 1024L)) { "Недопустимый размер MP3" }
        require(RustMusicCore.nativeValidateMetadata(title, artist, lyrics)) {
            "Метаданные отклонены Rust core: превышен лимит или недопустимый символ"
        }
        if (coverFile != null) {
            require(coverFile.isFile && coverFile.length() in 1..(5L * 1024L * 1024L)) {
                "Недопустимый размер обложки"
            }
        }
        val parent = file.parentFile ?: throw IllegalArgumentException("Недоступна папка файла")
        val suffix = System.nanoTime().toString()
        val working = File(parent, ".mono-edit-$suffix.mp3")
        val backup = File(parent, ".mono-backup-$suffix.mp3")
        try {
            file.copyTo(working, overwrite = false)
            val written = RustMusicCore.nativeWriteMetadata(
                working.absolutePath, title, artist, lyrics, coverFile?.absolutePath.orEmpty()
            )
            require(written && working.isFile && working.length() > 0L) {
                "Rust core не смог записать ID3-теги"
            }
            if (!file.renameTo(backup)) throw IllegalStateException("Не удалось сохранить резервную копию")
            if (!working.renameTo(file)) {
                backup.renameTo(file)
                throw IllegalStateException("Не удалось заменить MP3-файл")
            }
            backup.delete()
        } finally {
            working.delete()
            if (backup.exists() && !file.exists()) backup.renameTo(file)
            else backup.delete()
        }
    }
}
