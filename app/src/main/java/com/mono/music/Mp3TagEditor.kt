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
        val written = RustMusicCore.nativeWriteMetadataAtomic(
            file.absolutePath, title, artist, lyrics, coverFile?.absolutePath.orEmpty()
        )
        require(written) {
            "Rust core не смог безопасно заменить MP3-файл или отклонил его метаданные"
        }
    }
}
