package com.mono.music

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.app.Activity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var trackTitle: TextView
    private lateinit var status: TextView
    private lateinit var playButton: Button
    private var currentTrack: File? = null

    private val pickAudioRequest = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        window.decorView.systemUiVisibility = 0

        player = ExoPlayer.Builder(this).build()
        buildInterface()
        restoreLastTrack()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 48, 28, 32)
            setBackgroundColor(Color.rgb(10, 10, 10))
        }

        val logo = TextView(this).apply {
            text = "M O N O"
            textSize = 25f
            letterSpacing = 0.22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(logo, matchWrap())

        val subtitle = TextView(this).apply {
            text = "M U S I C"
            textSize = 10f
            letterSpacing = 0.35f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, LinearLayout.LayoutParams(-1, 44))

        val spacer = View(this)
        root.addView(spacer, LinearLayout.LayoutParams(1, 70))

        trackTitle = TextView(this).apply {
            text = "Музыка не выбрана"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(trackTitle, LinearLayout.LayoutParams(-1, 64))

        status = TextView(this).apply {
            text = "Добавьте аудиофайл из памяти телефона"
            textSize = 13f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        root.addView(status, LinearLayout.LayoutParams(-1, 48))

        playButton = makeButton("ВОСПРОИЗВЕСТИ") { togglePlayback() }
        root.addView(playButton, buttonParams())

        val addButton = makeButton("＋  ДОБАВИТЬ МУЗЫКУ") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {\n                addCategory(Intent.CATEGORY_OPENABLE)\n                type = "audio/*"\n            }\n            startActivityForResult(intent, pickAudioRequest)
        }
        root.addView(addButton, buttonParams())

        val note = TextView(this).apply {
            text = "Файлы копируются в хранилище приложения.\nМузыка остаётся на устройстве."
            textSize = 11f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        val noteParams = LinearLayout.LayoutParams(-1, 64)
        noteParams.topMargin = 24
        root.addView(note, noteParams)

        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(38, 38, 38))
            setOnClickListener { action() }
        }

    private fun buttonParams() = LinearLayout.LayoutParams(-1, 58).apply {
        topMargin = 14
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, 54)

    @Deprecated("Handled for compatibility with the system document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickAudioRequest && resultCode == Activity.RESULT_OK) {
            data?.data?.let { importTrack(it) }
        }
    }

    private fun importTrack(uri: Uri) {
        try {
            val name = queryDisplayName(uri) ?: "track_${System.currentTimeMillis()}.audio"
            val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(100)
            val destination = File(filesDir, "music").apply { mkdirs() }
            val output = File(destination, "${System.currentTimeMillis()}_$safeName")
            contentResolver.openInputStream(uri)?.use { input ->
                output.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("Не удалось открыть файл")
            loadTrack(output)
            status.text = "Сохранено в приложении"
        } catch (e: Exception) {
            status.text = "Не удалось добавить файл"
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0)
            }
        return null
    }

    private fun restoreLastTrack() {
        val folder = File(filesDir, "music")
        val latest = folder.listFiles()?.filter { it.isFile }?.maxByOrNull { it.lastModified() }
        if (latest != null) {
            loadTrack(latest)
            status.text = "Последний добавленный трек"
        }
    }

    private fun loadTrack(file: File) {
        currentTrack = file
        trackTitle.text = file.name.substringAfter('_', file.name)
        player?.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player?.prepare()
        playButton.text = "ВОСПРОИЗВЕСТИ"
    }

    private fun togglePlayback() {
        val activePlayer = player
        if (activePlayer == null || currentTrack == null) {
            status.text = "Сначала добавьте аудиофайл"
            return
        }
        if (activePlayer.isPlaying) {
            activePlayer.pause()
            playButton.text = "ПРОДОЛЖИТЬ"
        } else {
            activePlayer.play()
            playButton.text = "ПАУЗА"
        }
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
