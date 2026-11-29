package com.mono.music

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.util.concurrent.Executor

class MainActivity : Activity() {
    private var player: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private lateinit var trackTitle: TextView
    private lateinit var status: TextView
    private lateinit var playButton: Button
    private lateinit var library: LinearLayout
    private lateinit var shuffleButton: Button
    private lateinit var repeatButton: Button
    private var tracks: List<File> = emptyList()
    private var currentIndex = -1
    private var shuffleEnabled = false
    private var repeatMode = Player.REPEAT_MODE_OFF

    private val pickAudioRequest = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        window.decorView.systemUiVisibility = 0

        buildInterface()
        refreshLibrary()
        val sessionToken = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture?.addListener({
            try {
                val controller = controllerFuture?.get() ?: return@addListener
                player = controller
                controller.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        currentIndex = controller.currentMediaItemIndex
                        updateNowPlaying()
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        updatePlayButton()
                    }
                })
                controller.shuffleModeEnabled = shuffleEnabled
                controller.repeatMode = repeatMode
                updatePlayButton()
            } catch (e: Exception) {
                status.text = "Не удалось подключить аудиоплеер"
            }
        }, Executor { command -> runOnUiThread(command) })
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 32, 24, 28)
            setBackgroundColor(Color.rgb(10, 10, 10))
        }

        val logo = TextView(this).apply {
            text = "M O N O"
            textSize = 25f
            letterSpacing = 0.22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(logo, LinearLayout.LayoutParams(-1, 48))

        val subtitle = TextView(this).apply {
            text = "M U S I C"
            textSize = 10f
            letterSpacing = 0.35f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, LinearLayout.LayoutParams(-1, 32))

        val spacer = View(this)
        root.addView(spacer, LinearLayout.LayoutParams(1, 36))

        trackTitle = TextView(this).apply {
            text = "Музыка не выбрана"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 2
        }
        root.addView(trackTitle, LinearLayout.LayoutParams(-1, 58))

        status = TextView(this).apply {
            text = "Добавьте аудиофайлы из памяти телефона"
            textSize = 12f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        root.addView(status, LinearLayout.LayoutParams(-1, 38))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(makeButton("◀|") { skipPrevious() }, controlParams())
        playButton = makeButton("ВОСПРОИЗВЕСТИ") { togglePlayback() }
        controls.addView(playButton, LinearLayout.LayoutParams(0, 54, 2f).apply {
            setMargins(8, 8, 8, 8)
        })
        controls.addView(makeButton("|▶") { skipNext() }, controlParams())
        root.addView(controls, LinearLayout.LayoutParams(-1, 70))

        val modes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        shuffleButton = makeButton("ПЕРЕМЕШАТЬ: ВЫКЛ") { toggleShuffle() }
        repeatButton = makeButton("ПОВТОР: ВЫКЛ") { cycleRepeat() }
        modes.addView(shuffleButton, LinearLayout.LayoutParams(0, 46, 1f).apply {
            setMargins(4, 4, 4, 4)
        })
        modes.addView(repeatButton, LinearLayout.LayoutParams(0, 46, 1f).apply {
            setMargins(4, 4, 4, 4)
        })
        root.addView(modes, LinearLayout.LayoutParams(-1, 56))

        val addButton = makeButton("＋  ДОБАВИТЬ МУЗЫКУ") { openAudioPicker() }
        root.addView(addButton, LinearLayout.LayoutParams(-1, 54).apply {
            setMargins(0, 12, 0, 20)
        })

        val libraryHeading = TextView(this).apply {
            text = "МЕДИАТЕКА"
            textSize = 12f
            letterSpacing = 0.18f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER_VERTICAL
        }
        root.addView(libraryHeading, LinearLayout.LayoutParams(-1, 38))

        library = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(library, LinearLayout.LayoutParams(-1, -2))

        val note = TextView(this).apply {
            text = "Музыка хранится локально на устройстве."
            textSize = 11f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        root.addView(note, LinearLayout.LayoutParams(-1, 48))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.rgb(10, 10, 10))
            addView(root)
        }
        setContentView(scroll)
        updateModeButtons()
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(38, 38, 38))
            setOnClickListener { action() }
        }

    private fun controlParams() = LinearLayout.LayoutParams(0, 54, 1f).apply {
        setMargins(4, 8, 4, 8)
    }

    private fun openAudioPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, pickAudioRequest)
    }

    @Deprecated("Handled for compatibility with the system document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickAudioRequest || resultCode != Activity.RESULT_OK || data == null) return

        try {
            val selected = mutableListOf<Uri>()
            data.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri)
            } ?: data.data?.let { selected.add(it) }

            var imported = 0
            selected.distinct().forEach { uri ->
                if (importTrack(uri)) imported++
            }
            refreshLibrary()
            if (tracks.isNotEmpty()) playTrack(0)
            status.text = if (imported > 0) {
                "Добавлено файлов: $imported"
            } else {
                "Не удалось добавить выбранные файлы"
            }
        } catch (e: Exception) {
            status.text = "Не удалось добавить музыку"
        }
    }

    private fun importTrack(uri: Uri): Boolean {
        return try {
            val name = queryDisplayName(uri) ?: "track_${System.currentTimeMillis()}.audio"
            val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(100)
            val destination = File(filesDir, "music").apply { mkdirs() }
            val output = File(destination, "${System.currentTimeMillis()}_$safeName")
            contentResolver.openInputStream(uri)?.use { input ->
                output.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("Не удалось открыть файл")
            output.length() > 0L
        } catch (e: Exception) {
            false
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0)
        }
        return null
    }

    private fun refreshLibrary() {
        val folder = File(filesDir, "music")
        tracks = folder.listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

        library.removeAllViews()
        if (tracks.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Здесь пока пусто. Добавьте свои MP3 или другие аудиофайлы."
                textSize = 13f
                setTextColor(Color.GRAY)
                setPadding(4, 14, 4, 14)
            }
            library.addView(empty)
            trackTitle.text = "Музыка не выбрана"
            currentIndex = -1
            return
        }

        tracks.forEachIndexed { index, file ->
            val item = makeButton("${index + 1}. ${displayName(file)}") {
                playTrack(index)
            }
            item.gravity = Gravity.CENTER_VERTICAL
            item.textSize = 13f
            item.setPadding(16, 0, 12, 0)
            library.addView(item, LinearLayout.LayoutParams(-1, 52).apply {
                setMargins(0, 3, 0, 3)
            })
        }

        val latest = tracks.firstOrNull()
        if (latest != null && currentIndex == -1) {
            trackTitle.text = "Выберите трек"
        }
        status.text = "Треков в медиатеке: ${tracks.size}"
    }

    private fun displayName(file: File): String =
        file.name.substringAfter('_', file.name)

    private fun playTrack(index: Int) {
        if (index !in tracks.indices) return
        currentIndex = index
        val items = tracks.map { file ->
            MediaItem.Builder()
                .setUri(Uri.fromFile(file))
                .setMediaMetadata(
                    androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(displayName(file))
                        .build()
                )
                .build()
        }
        player?.setMediaItems(items, index, 0L)
        player?.prepare()
        player?.play()
        updateNowPlaying()
        updatePlayButton()
    }

    private fun updateNowPlaying() {
        val file = tracks.getOrNull(currentIndex)
        trackTitle.text = file?.let { displayName(it) } ?: "Музыка не выбрана"
        for (index in 0 until library.childCount) {
            val view = library.getChildAt(index)
            if (view is Button && index < tracks.size) {
                view.setTextColor(if (index == currentIndex) Color.WHITE else Color.LTGRAY)
                view.setBackgroundColor(
                    if (index == currentIndex) Color.rgb(65, 65, 65) else Color.rgb(38, 38, 38)
                )
            }
        }
    }

    private fun togglePlayback() {
        val activePlayer = player ?: return
        if (tracks.isEmpty()) {
            status.text = "Сначала добавьте аудиофайл"
            return
        }
        if (activePlayer.isPlaying) {
            activePlayer.pause()
        } else {
            if (activePlayer.mediaItemCount == 0) {
                playTrack(if (currentIndex >= 0) currentIndex else 0)
            } else {
                activePlayer.play()
            }
        }
        updatePlayButton()
    }

    private fun updatePlayButton() {
        if (::playButton.isInitialized) {
            playButton.text = if (player?.isPlaying == true) "ПАУЗА" else "ВОСПРОИЗВЕСТИ"
        }
    }

    private fun skipPrevious() {
        val activePlayer = player ?: return
        if (activePlayer.mediaItemCount == 0) {
            if (tracks.isNotEmpty()) playTrack(0)
        } else if (activePlayer.currentPosition > 3000L) {
            activePlayer.seekTo(0L)
        } else {
            activePlayer.seekToPreviousMediaItem()
        }
    }

    private fun skipNext() {
        val activePlayer = player ?: return
        if (activePlayer.mediaItemCount == 0) {
            if (tracks.isNotEmpty()) playTrack(0)
        } else {
            activePlayer.seekToNextMediaItem()
        }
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
        shuffleButton.text = if (shuffleEnabled) "ПЕРЕМЕШАТЬ: ВКЛ" else "ПЕРЕМЕШАТЬ: ВЫКЛ"
        repeatButton.text = when (repeatMode) {
            Player.REPEAT_MODE_ALL -> "ПОВТОР: ВСЁ"
            Player.REPEAT_MODE_ONE -> "ПОВТОР: ТРЕК"
            else -> "ПОВТОР: ВЫКЛ"
        }
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        player = null
        super.onDestroy()
    }
}
