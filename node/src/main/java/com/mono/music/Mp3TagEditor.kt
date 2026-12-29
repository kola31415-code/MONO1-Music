package com.mono.music

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.images.ArtworkFactory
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
        TagOptionSingleton.getInstance().setAndroid(true)
        val audio = AudioFileIO.read(file)
        require(audio is MP3File) { "Файл не распознан как MP3" }
        val tag = audio.tag
        return Mp3Metadata(
            title = tag?.getFirst(FieldKey.TITLE).orEmpty(),
            artist = tag?.getFirst(FieldKey.ARTIST).orEmpty(),
            lyrics = tag?.getFirst(FieldKey.LYRICS).orEmpty(),
            artwork = tag?.firstArtwork?.binaryData
        )
    }

    fun write(file: File, title: String, artist: String, lyrics: String, coverFile: File?) {
        require(file.isFile && file.extension.equals("mp3", ignoreCase = true))
        require(file.length() in 1..(300L * 1024L * 1024L)) { "Недопустимый размер MP3" }
        require(RustMusicCore.nativeValidateMetadata(title, artist, lyrics)) {
            "Метаданные отклонены Rust core: превышен лимит или недопустимый символ"
        }
        require(title.length <= 200 && artist.length <= 200 && lyrics.length <= 100_000) {
            "Слишком длинные метаданные"
        }
        if (coverFile != null) {
            require(coverFile.isFile && coverFile.length() in 1..(5L * 1024L * 1024L)) {
                "Недопустимый размер обложки"
            }
        }

        TagOptionSingleton.getInstance().setAndroid(true)
        val parent = file.parentFile ?: throw IllegalArgumentException("Недоступна папка файла")
        val suffix = System.nanoTime().toString()
        val working = File(parent, ".mono-edit-$suffix.mp3")
        val backup = File(parent, ".mono-backup-$suffix.mp3")
        try {
            file.copyTo(working, overwrite = false)
            val audio = AudioFileIO.read(working)
            require(audio is MP3File) { "Файл не распознан как MP3" }
            val tag = audio.tagOrCreateAndSetDefault
            if (title.isBlank()) tag.deleteField(FieldKey.TITLE)
            else tag.setField(FieldKey.TITLE, title.trim())
            if (artist.isBlank()) tag.deleteField(FieldKey.ARTIST)
            else tag.setField(FieldKey.ARTIST, artist.trim())
            if (lyrics.isBlank()) tag.deleteField(FieldKey.LYRICS)
            else tag.setField(FieldKey.LYRICS, lyrics)
            if (coverFile != null) {
                tag.setField(ArtworkFactory.createArtworkFromFile(coverFile))
            }
            audio.commit()
            require(working.isFile && working.length() > 0L) { "Не удалось записать теги" }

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
