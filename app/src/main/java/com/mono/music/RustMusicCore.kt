package com.mono.music

import org.json.JSONArray
import java.io.File

/** JNI boundary for local Rust media-library and ID3 operations. */


internal data class IndexedTrack(val file: File, val title: String, val artist: String)
internal data class LibraryIndex(val tracks: List<IndexedTrack>, val cacheJson: String)

internal object RustMusicCore {
    init { System.loadLibrary("mono_music_core") }
    external fun nativeValidateMetadata(title: String, artist: String, lyrics: String): Boolean
    external fun nativeReadMetadata(path: String): String?
    external fun nativeReadArtwork(path: String): ByteArray?
    external fun nativeWriteMetadata(path: String, title: String, artist: String, lyrics: String, coverPath: String): Boolean
    external fun nativeWriteMetadataAtomic(path: String, title: String, artist: String, lyrics: String, coverPath: String): Boolean
    external fun nativeScanLibrary(directory: String, maxTracks: Int, maxTotalBytes: Long): String?
    external fun nativeScanLibraryIndex(directory: String, maxTracks: Int, maxTotalBytes: Long, cachedJson: String): String?

    fun scanLibraryIndex(directory: File, maxTracks: Int, maxTotalBytes: Long, cachedJson: String): LibraryIndex? {
        val encoded = nativeScanLibraryIndex(directory.absolutePath, maxTracks, maxTotalBytes, cachedJson) ?: return null
        val entries = JSONArray(encoded)
        val tracks = buildList {
            for (index in 0 until entries.length()) {
                val item = entries.getJSONObject(index)
                val path = item.optString("path")
                if (path.isNotBlank()) add(IndexedTrack(
                    File(path), item.optString("title"), item.optString("artist")
                ))
            }
        }
        return LibraryIndex(tracks, encoded)
    }

    fun scanLibrary(directory: File, maxTracks: Int, maxTotalBytes: Long): List<File>? {
        val encoded = nativeScanLibrary(directory.absolutePath, maxTracks, maxTotalBytes) ?: return null
        val entries = JSONArray(encoded)
        return buildList {
            for (index in 0 until entries.length()) {
                val path = entries.getJSONObject(index).optString("path")
                if (path.isNotBlank()) add(File(path))
            }
        }
    }
}
