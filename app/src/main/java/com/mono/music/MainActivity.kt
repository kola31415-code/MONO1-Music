package com.mono.music

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.util.concurrent.Executor

class MainActivity : Activity() {
    companion object {
        private const val PICK_AUDIO = 1001
        private const val MAX_TRACK_BYTES = 300L * 1024L * 1024L
        private const val MAX_LIBRARY_BYTES = 1024L * 1024L * 1024L
        private const val MAX_TRACK_COUNT = 500
        private const val BG = 0xFF090909.toInt()
        private const val PANEL = 0xFF171717.toInt()
        private const val ACTIVE = 0xFF292929.toInt()
        private const val WHITE = 0xFFF5F5F5.toInt()
        private const val MUTED = 0xFF999999.toInt()
    }

    private var player: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private lateinit var trackTitle: TextView
    private lateinit var status: TextView
    private lateinit var playButton: TextView
    private lateinit var library: LinearLayout
    private lateinit var countLabel: TextView
    private lateinit var shuffleButton: TextView
    private lateinit var repeatButton: TextView
    private var tracks: List<File> = emptyList()
    private var currentIndex = -1
    private var shuffleEnabled = false
    private var repeatMode = Player.REPEAT_MODE_OFF

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        buildInterface()
        refreshLibrary()

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                val controller = controllerFuture?.get() ?: return@addListener
                player = controller
                controller.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        currentIndex = controller.currentMediaItemIndex
                        updateNowPlaying()
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) = updatePlayButton()
                })
                controller.shuffleModeEnabled = shuffleEnabled
                controller.repeatMode = repeatMode
                status.text = if (tracks.isEmpty()) "Добавьте музыку с устройства" else "Плеер готов"
                updatePlayButton()
            } catch (_: Exception) {
                status.text = "Не удалось запустить плеер"
            }
        }, Executor { command -> runOnUiThread(command) })
    }

    private fun buildInterface() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(30))
            setBackgroundColor(BG)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("M O N O", 23f, WHITE, true))
        brand.addView(label("PERSONAL AUDIO PLAYER", 9f, MUTED, false))
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(label("OFFLINE", 9f, WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(ACTIVE, 30)
            setPadding(dp(14), dp(9), dp(14), dp(9))
        })
        content.addView(header, LinearLayout.LayoutParams(-1, dp(54)))

        content.addView(label("ТВОЯ МУЗЫКА", 11f, MUTED, true).apply {
            letterSpacing = 0.18f
            setPadding(0, dp(26), 0, dp(12))
        })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            background = rounded(PANEL, 22)
        }
        card.addView(label("СЕЙЧАС ИГРАЕТ", 10f, MUTED, true))
        trackTitle = label("Музыка не выбрана", 21f, WHITE, true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(14), 0, dp(6))
        }
        card.addView(trackTitle)
        status = label("Добавьте аудиофайлы с устройства", 12f, MUTED, false)
        card.addView(status)
        content.addView(card)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(8))
        }
        controls.addView(control("|◀", 58) { skipPrevious() }, weightParams(1f, 58, 4))
        playButton = control("ВОСПРОИЗВЕСТИ", 58) { togglePlayback() }.apply {
            textSize = 12f
            setTextColor(Color.BLACK)
            background = rounded(WHITE, 18)
        }
        controls.addView(playButton, weightParams(2f, 58, 4))
        controls.addView(control("▶|", 58) { skipNext() }, weightParams(1f, 58, 4))
        content.addView(controls)

        val modes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        shuffleButton = modeControl("ПЕРЕМЕШАТЬ · ВЫКЛ") { toggleShuffle() }
        repeatButton = modeControl("ПОВТОР · ВЫКЛ") { cycleRepeat() }
        modes.addView(shuffleButton, weightParams(1f, 46, 4))
        modes.addView(repeatButton, weightParams(1f, 46, 4))
        content.addView(modes, LinearLayout.LayoutParams(-1, dp(52)))

        val addButton = control("＋    ДОБАВИТЬ МУЗЫКУ", 56) { openAudioPicker() }.apply {
            textSize = 12f
            setTextColor(Color.BLACK)
            background = rounded(WHITE, 16)
        }
        content.addView(addButton, LinearLayout.LayoutParams(-1, dp(56)).apply {
            topMargin = dp(14)
        })

        val section = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(28), 0, dp(12))
        }
        section.addView(label("МЕДИАТЕКА", 11f, WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
        countLabel = label("0 ТРЕКОВ", 10f, MUTED, true)
        section.addView(countLabel)
        content.addView(section)
        library = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(library)
        content.addView(label("МУЗЫКА ХРАНИТСЯ ЛОКАЛЬНО НА УСТРОЙСТВЕ", 9f, MUTED, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, 0)
        })

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(BG)
            addView(content)
        })
        updateModeButtons()
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun weightParams(weight: Float, height: Int, margin: Int) =
        LinearLayout.LayoutParams(0, dp(height), weight).apply {
            setMargins(dp(margin), 0, dp(margin), 0)
        }

    private fun control(value: String, height: Int, action: () -> Unit) =
        TextView(this).apply {
            text = value
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(WHITE)
            background = rounded(ACTIVE, 18)
            isClickable = true
            isFocusable = true
            minHeight = dp(height)
            setOnClickListener { action() }
        }

    private fun modeControl(value: String, action: () -> Unit) =
        TextView(this).apply {
            text = value
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(WHITE)
            background = rounded(PANEL, 14)
            isClickable = true
            isFocusable = true
            minHeight = dp(46)
            setOnClickListener { action() }
        }

    private fun openAudioPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, PICK_AUDIO)
    }

    @Deprecated("Handled for compatibility with the system document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_AUDIO || resultCode != Activity.RESULT_OK || data == null) return
        val selected = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri)
        } ?: data.data?.let { selected.add(it) }

        var imported = 0
        var rejected = 0
        selected.distinctBy { it.toString() }.forEach {
            if (importTrack(it)) imported++ else rejected++
        }
        refreshLibrary()
        if (imported > 0 && tracks.isNotEmpty()) playTrack(0)
        status.text = when {
            imported > 0 && rejected == 0 -> "Добавлено файлов: $imported"
            imported > 0 -> "Добавлено: $imported · пропущено: $rejected"
            else -> "Не удалось добавить выбранные файлы"
        }
    }

    private fun importTrack(uri: Uri): Boolean {
        var output: File? = null
        return try {
            val mime = contentResolver.getType(uri)
            if (mime != null && !mime.startsWith("audio/")) return false
            val name = queryDisplayName(uri) ?: return false
            val safeName = name.replace(Regex("[^A-Za-z0-9А-Яа-яЁё._ -]"), "_")
                .trim().take(100).ifBlank { "audio_file" }
            val folder = File(filesDir, "music")
            if (!folder.exists() && !folder.mkdirs()) throw IllegalStateException("storage")
            val existingFiles = folder.listFiles()?.filter { it.isFile } ?: emptyList()
            if (existingFiles.size >= MAX_TRACK_COUNT) throw IllegalArgumentException("library_full")
            val existingBytes = existingFiles.sumOf { it.length() }
            val remainingLibraryBytes = MAX_LIBRARY_BYTES - existingBytes
            if (remainingLibraryBytes <= 0L) throw IllegalArgumentException("library_full")
            val allowedBytes = minOf(MAX_TRACK_BYTES, remainingLibraryBytes)
            var candidate = File(folder, "${System.currentTimeMillis()}_$safeName")
            var suffix = 1
            while (candidate.exists()) {
                candidate = File(folder, "${System.currentTimeMillis()}_${suffix++}_$safeName")
            }
            output = candidate

            contentResolver.openInputStream(uri)?.use { input ->
                candidate.outputStream().buffered().use { out ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > allowedBytes) throw IllegalArgumentException("too_large")
                        out.write(buffer, 0, read)
                    }
                }
            } ?: throw IllegalStateException("unreadable")
            (candidate.length() > 0L).also { valid -> if (!valid) candidate.delete() }
        } catch (_: Exception) {
            output?.delete()
            false
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) return it.getString(0)
        }
        return null
    }

    private fun refreshLibrary() {
        val folder = File(filesDir, "music")
        tracks = folder.listFiles()
            ?.filter { it.isFile && it.length() > 0L && it.parentFile?.canonicalFile == folder.canonicalFile }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        library.removeAllViews()
        countLabel.text = "${tracks.size} ТРЕКОВ"

        if (tracks.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(26), dp(16), dp(26))
                background = rounded(PANEL, 18)
                addView(label("ПОКА ПУСТО", 12f, WHITE, true).apply { gravity = Gravity.CENTER })
                addView(label("Добавь музыку с устройства — она останется офлайн.", 11f, MUTED, false).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                })
            }
            library.addView(empty)
            trackTitle.text = "Музыка не выбрана"
            currentIndex = -1
            updatePlayButton()
            return
        }

        tracks.forEachIndexed { index, file ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = rounded(if (index == currentIndex) ACTIVE else PANEL, 16)
                isClickable = true
                isFocusable = true
                setOnClickListener { playTrack(index) }
            }
            row.addView(label(String.format("%02d", index + 1), 11f, MUTED, true),
                LinearLayout.LayoutParams(dp(32), -2))
            val titleColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            titleColumn.addView(label(displayName(file), 12f, WHITE, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            titleColumn.addView(label("ЛОКАЛЬНЫЙ ФАЙЛ", 8f, MUTED, false).apply {
                setPadding(0, dp(4), 0, 0)
            })
            row.addView(titleColumn, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(if (index == currentIndex) "●" else "›", 16f, WHITE, true))
            library.addView(row, LinearLayout.LayoutParams(-1, dp(66)).apply {
                bottomMargin = dp(7)
            })
        }
        updateNowPlaying()
    }

    private fun displayName(file: File) = file.name.substringAfter('_', file.name)

    private fun playTrack(index: Int) {
        if (index !in tracks.indices) return
        val active = player
        if (active == null) {
            status.text = "Плеер ещё запускается"
            return
        }
        currentIndex = index
        val items = tracks.map { file ->
            MediaItem.Builder().setUri(Uri.fromFile(file))
                .setMediaMetadata(MediaMetadata.Builder().setTitle(displayName(file)).build())
                .build()
        }
        active.setMediaItems(items, index, 0L)
        active.prepare()
        active.play()
        updateNowPlaying()
        updatePlayButton()
    }

    private fun updateNowPlaying() {
        trackTitle.text = tracks.getOrNull(currentIndex)?.let { displayName(it) } ?: "Музыка не выбрана"
        if (::library.isInitialized) {
            for (index in 0 until library.childCount) {
                library.getChildAt(index).background =
                    rounded(if (index == currentIndex) ACTIVE else PANEL, 16)
            }
        }
    }

    private fun togglePlayback() {
        val active = player
        if (active == null) {
            status.text = "Плеер ещё запускается"
            return
        }
        when {
            tracks.isEmpty() -> status.text = "Сначала добавьте музыку"
            active.isPlaying -> active.pause()
            active.mediaItemCount == 0 -> playTrack(if (currentIndex >= 0) currentIndex else 0)
            else -> active.play()
        }
        updatePlayButton()
    }

    private fun updatePlayButton() {
        if (::playButton.isInitialized) {
            playButton.text = if (player?.isPlaying == true) "ПАУЗА" else "ВОСПРОИЗВЕСТИ"
        }
    }

    private fun skipPrevious() {
        val active = player ?: return
        if (active.mediaItemCount == 0) {
            if (tracks.isNotEmpty()) playTrack(0)
        } else if (active.currentPosition > 3000L) active.seekTo(0L)
        else active.seekToPreviousMediaItem()
    }

    private fun skipNext() {
        val active = player ?: return
        if (active.mediaItemCount == 0) {
            if (tracks.isNotEmpty()) playTrack(0)
        } else active.seekToNextMediaItem()
    }

    private fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        player?.shuffleModeEnabled = shuffleEnabled
        updateModeButtons()
    }

    private fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        player?.repeatMode = repeatMode
        updateModeButtons()
    }

    private fun updateModeButtons() {
        if (!::shuffleButton.isInitialized) return
        shuffleButton.text = if (shuffleEnabled) "ПЕРЕМЕШАТЬ · ВКЛ" else "ПЕРЕМЕШАТЬ · ВЫКЛ"
        repeatButton.text = when (repeatMode) {
            Player.REPEAT_MODE_ALL -> "ПОВТОР · ВСЁ"
            Player.REPEAT_MODE_ONE -> "ПОВТОР · ТРЕК"
            else -> "ПОВТОР · ВЫКЛ"
        }
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        player = null
        super.onDestroy()
    }
}
