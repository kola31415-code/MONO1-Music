package com.mono.music

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.ConcurrentHashMap

class MainActivity : Activity() {
    companion object {
        private const val PICK_AUDIO = 1001
        private const val PICK_COVER = 1002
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
    private lateinit var trackArtist: TextView
    private lateinit var coverArt: ImageView
    private lateinit var status: TextView
    private lateinit var timeLabel: TextView
    private lateinit var seekBar: SeekBar
    private val progressHandler = Handler(Looper.getMainLooper())
    private var userSeeking = false
    private var activityResumed = false
    private val progressUpdater = object : Runnable {
        override fun run() {
            if (!activityResumed || player?.isPlaying != true) return
            updateProgress()
            progressHandler.postDelayed(this, 1_000L)
        }
    }

    private fun scheduleProgressUpdates() {
        progressHandler.removeCallbacks(progressUpdater)
        if (activityResumed && player?.isPlaying == true) {
            progressHandler.postDelayed(progressUpdater, 1_000L)
        }
    }
    private lateinit var playButton: TextView
    private lateinit var library: LinearLayout
    private lateinit var countLabel: TextView
    private lateinit var searchField: EditText
    private var importing = false
    private var searchQuery = ""
    private var sortMode = 0
    private var selectedPlaylist: String? = null
    private lateinit var shuffleButton: TextView
    private lateinit var repeatButton: TextView
    private var tracks: List<File> = emptyList()
    private var libraryRefreshToken = 0
    private var currentIndex = -1
    private var shuffleEnabled = false
    private var repeatMode = Player.REPEAT_MODE_OFF
    private val preferences by lazy { getSharedPreferences("mono_node_state", MODE_PRIVATE) }
    private val metadataCache = ConcurrentHashMap<String, Mp3Metadata>()
    private var editDialog: AlertDialog? = null
    private var editTitleField: EditText? = null
    private var editArtistField: EditText? = null
    private var editLyricsField: EditText? = null
    private var editCoverLabel: TextView? = null
    private var editTarget: File? = null
    private var pendingCoverUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        sortMode = preferences.getInt("sort_mode", 0).coerceIn(0, 2)
        selectedPlaylist = preferences.getString("selected_playlist", null)
        buildInterface()
        val folder = File(filesDir, "music")
        folder.listFiles()
            ?.filter { it.isFile && it.name.startsWith("mono-import-") && it.extension == "part" }
            ?.forEach { it.delete() }
        refreshLibrary()

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                val controller = controllerFuture?.get() ?: return@addListener
                if (isFinishing || isDestroyed) return@addListener
                player = controller
                controller.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        currentIndex = controller.currentMediaItemIndex
                        updateNowPlaying()
                        savePlaybackState()
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) { updatePlayButton(); updateProgress(); scheduleProgressUpdates() }
                    override fun onPlaybackStateChanged(playbackState: Int) { savePlaybackState(); updateProgress() }
                    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = updateProgress()
                    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = updateProgress()
                })
                shuffleEnabled = preferences.getBoolean("shuffle", false)
                repeatMode = preferences.getInt("repeat", Player.REPEAT_MODE_OFF)
                controller.shuffleModeEnabled = shuffleEnabled
                controller.repeatMode = repeatMode
                updateModeButtons()
                restoreLastTrack(controller)
                status.text = if (tracks.isEmpty()) "Добавьте музыку с устройства" else "Плеер готов"
                updatePlayButton()
                updateProgress()
                scheduleProgressUpdates()
            } catch (_: Exception) {
                status.text = "Не удалось запустить плеер"
            }
        }, Executor { command -> runOnUiThread(command) })
    }

    private fun buildInterface() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(30))
            setBackgroundColor(BG)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = rounded(PANEL, 24)
        }
        card.addView(label("СЕЙЧАС ИГРАЕТ", 10f, MUTED, true).apply {
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
        })
        coverArt = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(ACTIVE, 18)
            setImageDrawable(roundedPlaceholder())
            contentDescription = "Обложка текущего трека"
        }
        card.addView(coverArt, LinearLayout.LayoutParams(-1, dp(260)).apply {
            topMargin = dp(16)
            bottomMargin = dp(18)
        })
        trackTitle = label("Музыка не выбрана", 20f, WHITE, true).apply {
            maxLines = 2
            gravity = Gravity.CENTER
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        card.addView(trackTitle)
        trackArtist = label("MONO NODE · OFFLINE", 11f, MUTED, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, dp(10))
        }
        card.addView(trackArtist)
        status = label("Добавьте аудиофайлы с устройства", 11f, MUTED, false).apply {
            gravity = Gravity.CENTER
        }
        card.addView(status)
        timeLabel = label("00:00 / --:--", 10f, MUTED, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(2))
        }
        card.addView(timeLabel)
        seekBar = SeekBar(this).apply {
            max = 1000
            progress = 0
            isEnabled = false
            contentDescription = "Позиция воспроизведения"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar?) { userSeeking = true }
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) updateTimeText(progress)
                }
                override fun onStopTrackingTouch(bar: SeekBar?) {
                    val active = player
                    val duration = active?.duration ?: androidx.media3.common.C.TIME_UNSET
                    if (active != null && duration > 0L && duration != androidx.media3.common.C.TIME_UNSET) {
                        active.seekTo((duration * (bar?.progress ?: 0) / 1000L).coerceIn(0L, duration))
                    }
                    userSeeking = false
                    updateProgress()
                }
            })
        }
        card.addView(seekBar, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(2) })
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
        val libraryActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        libraryActions.addView(modeControl("СОРТИРОВКА") { showSortDialog() }, weightParams(1f, 46, 4))
        libraryActions.addView(modeControl("ПЛЕЙЛИСТЫ") { showPlaylists() }, weightParams(1f, 46, 4))
        content.addView(libraryActions)
        searchField = EditText(this).apply {
            hint = "Поиск по названию, исполнителю или файлу"
            setSingleLine(true)
            setTextColor(WHITE)
            setHintTextColor(MUTED)
            textSize = 14f
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            background = rounded(PANEL, 14)
            setPadding(dp(14), 0, dp(14), 0)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    searchQuery = s?.toString()?.trim().orEmpty()
                    renderLibrary()
                }
            })
        }
        content.addView(searchField, LinearLayout.LayoutParams(-1, dp(50)).apply {
            bottomMargin = dp(12)
        })
        library = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(library)
        content.addView(label("ФАЙЛЫ ОСТАЮТСЯ НА УСТРОЙСТВЕ", 9f, MUTED, false).apply {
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

    private fun roundedPlaceholder() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF242424.toInt(), 0xFF080808.toInt())
    ).apply { cornerRadius = dp(18).toFloat() }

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
        if (requestCode == PICK_COVER && resultCode == Activity.RESULT_OK && data?.data != null) {
            pendingCoverUri = data.data
            editCoverLabel?.text = "ОБЛОЖКА ВЫБРАНА"
            return
        }
        if (requestCode != PICK_AUDIO || resultCode != Activity.RESULT_OK || data == null) return
        val selected = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri)
        } ?: data.data?.let { selected.add(it) }

        if (importing) {
            status.text = "Импорт уже выполняется"
            return
        }
        importing = true
        val files = selected.distinctBy { it.toString() }
        status.text = "Добавление музыки…"
        Thread {
            var imported = 0
            var rejected = 0
            files.forEach {
                if (importTrack(it)) imported++ else rejected++
            }
            runOnUiThread {
                importing = false
                if (!isFinishing && !isDestroyed) {
                    refreshLibrary()
                    if (imported > 0 && tracks.isNotEmpty() && player?.isPlaying != true) playTrack(0)
                    status.text = when {
                        imported > 0 && rejected == 0 -> "Добавлено файлов: $imported"
                        imported > 0 -> "Добавлено: $imported · пропущено: $rejected"
                        else -> "Не удалось добавить выбранные файлы"
                    }
                }
            }
        }.start()
    }

    private fun importTrack(uri: Uri): Boolean {
        var output: File? = null
        var temporary: File? = null
        return try {
            val mime = contentResolver.getType(uri)
            if (mime != null && !mime.startsWith("audio/", ignoreCase = true) &&
                !mime.equals("application/octet-stream", ignoreCase = true) &&
                !mime.equals("application/ogg", ignoreCase = true) &&
                !mime.equals("video/mp4", ignoreCase = true)) return false
            val name = queryDisplayName(uri) ?: return false
            val safeName = name.replace(Regex("[^A-Za-z0-9А-Яа-яЁё._ -]"), "_")
                .trim().take(100).ifBlank { "audio_file" }
            val folder = File(filesDir, "music")
            if (!folder.exists() && !folder.mkdirs()) throw IllegalStateException("storage")
            var candidate = File(folder, "${System.currentTimeMillis()}_$safeName")
            var suffix = 1
            while (candidate.exists()) {
                candidate = File(folder, "${System.currentTimeMillis()}_${suffix++}_$safeName")
            }

            // Keep incomplete copies out of the visible music library.
            val tempFile = File.createTempFile("mono-import-", ".part", folder)
            temporary = tempFile
            var total = 0L
            contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().buffered().use { out ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_TRACK_BYTES) {
                            throw IllegalArgumentException("too_large")
                        }
                        out.write(buffer, 0, read)
                    }
                }
            } ?: throw IllegalStateException("unreadable")
            if (total <= 0L || tempFile.length() != total) {
                throw IllegalArgumentException("empty_or_incomplete_file")
            }

            val finalized = RustMusicCore.finalizeImport(
                tempFile, candidate, MAX_TRACK_COUNT, MAX_TRACK_BYTES, MAX_LIBRARY_BYTES
            )
            if (!finalized) throw IllegalStateException("Rust core rejected audio import")
            temporary = null
            output = candidate
            true
        } catch (_: Exception) {
            output?.delete()
            false
        } finally {
            temporary?.delete()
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
        val refreshToken = ++libraryRefreshToken
        Thread {
            val cachePreferences = getSharedPreferences("mono_library", MODE_PRIVATE)
            val previousCache = cachePreferences.getString("metadata_index", "[]").orEmpty()
            val index = RustMusicCore.scanLibraryIndex(folder, MAX_TRACK_COUNT, MAX_LIBRARY_BYTES, previousCache)
            if (index != null) {
                runOnUiThread {
                    if (isFinishing || refreshToken != libraryRefreshToken) return@runOnUiThread
                    tracks = index.tracks.map { it.file }
                    val activePaths = tracks.mapTo(HashSet()) { it.absolutePath }
                    metadataCache.keys.retainAll(activePaths)
                    index.tracks.forEach { track ->
                        if (track.file.extension.equals("mp3", ignoreCase = true)) {
                            metadataCache[track.file.absolutePath] = Mp3Metadata(track.title, track.artist)
                        }
                    }
                    cachePreferences.edit().putString("metadata_index", index.cacheJson).apply()
                    renderLibrary()
                }
                return@Thread
            }

            val scanned = RustMusicCore.scanLibrary(folder, MAX_TRACK_COUNT, MAX_LIBRARY_BYTES)
                ?: folder.listFiles()
                    ?.filter {
                        it.isFile && it.length() > 0L &&
                            !it.name.startsWith("mono-import-") &&
                            it.parentFile?.canonicalFile == folder.canonicalFile
                    }
                    ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
            val loadedMetadata = HashMap<String, Mp3Metadata>()
            scanned.filter { it.extension.equals("mp3", ignoreCase = true) }.forEach { file ->
                loadedMetadata[file.absolutePath] = try { Mp3TagEditor.read(file) } catch (_: Exception) { Mp3Metadata() }
            }
            runOnUiThread {
                if (isFinishing || refreshToken != libraryRefreshToken) return@runOnUiThread
                tracks = scanned
                val activePaths = tracks.mapTo(HashSet()) { it.absolutePath }
                metadataCache.keys.retainAll(activePaths)
                metadataCache.putAll(loadedMetadata)
                renderLibrary()
            }
        }.start()
        renderLibrary()
    }

    private fun renderLibrary() {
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

        val query = searchQuery.trim()
        val playlist = selectedPlaylist
        val members = playlist?.let { playlistMembers(it) }
        val filterRows = org.json.JSONArray()
        tracks.forEachIndexed { index, file ->
            filterRows.put(org.json.JSONObject()
                .put("index", index)
                .put("title", displayName(file))
                .put("artist", metadataCache[file.absolutePath]?.artist.orEmpty())
                .put("fileName", file.name)
                .put("playlistMember", members == null || file.name in members))
        }
        val rustIndices = RustMusicCore.filterLibrary(filterRows.toString(), query, sortMode)
        val visibleTracks = if (rustIndices != null) {
            rustIndices.mapNotNull { index ->
                tracks.getOrNull(index)?.let { IndexedValue(index, it) }
            }
        } else {
            // Preserve local behavior if Rust declines the filter request.
            tracks.withIndex().filter { indexed ->
                val file = indexed.value
                val artist = metadataCache[file.absolutePath]?.artist.orEmpty()
                (members == null || file.name in members) && (query.isBlank() ||
                    displayName(file).contains(query, ignoreCase = true) ||
                    artist.contains(query, ignoreCase = true) ||
                    file.name.contains(query, ignoreCase = true))
            }.let { entries ->
                when (sortMode) {
                    1 -> entries.sortedBy { displayName(it.value).lowercase() }
                    2 -> entries.sortedWith(compareBy({ metadataCache[it.value.absolutePath]?.artist.orEmpty().lowercase() }, { displayName(it.value).lowercase() }))
                    else -> entries
                }
            }
        }
        countLabel.text = if (query.isBlank() && selectedPlaylist == null) {
            "${tracks.size} ТРЕКОВ"
        } else {
            "${visibleTracks.size} / ${tracks.size} ТРЕКОВ"
        }
        if (visibleTracks.isEmpty()) {
            library.addView(label("НИЧЕГО НЕ НАЙДЕНО", 11f, MUTED, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(26), dp(16), dp(26))
                background = rounded(PANEL, 18)
            })
            return
        }

        visibleTracks.forEach { indexed ->
            val index = indexed.index
            val file = indexed.value
            val row = LinearLayout(this).apply {
                tag = index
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
            val editButton = control("✎", 42) { showEditDialog(file) }.apply {
                textSize = 15f
                background = rounded(ACTIVE, 12)
            }
            row.addView(editButton, LinearLayout.LayoutParams(dp(42), dp(42)).apply { leftMargin = dp(8) })
            row.addView(label(if (index == currentIndex) "●" else "›", 16f, WHITE, true).apply {
                setPadding(dp(8), 0, 0, 0)
            })
            library.addView(row, LinearLayout.LayoutParams(-1, dp(66)).apply {
                bottomMargin = dp(7)
            })
        }
        updateNowPlaying()
    }

    private fun showSortDialog() {
        val labels = arrayOf("Недавно добавленные", "По названию", "По исполнителю")
        AlertDialog.Builder(this).setTitle("Сортировка")
            .setSingleChoiceItems(labels, sortMode) { dialog, which ->
                sortMode = which
                preferences.edit().putInt("sort_mode", which).apply()
                renderLibrary()
                dialog.dismiss()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun updatePlaylistReferences(old: String, replacement: String?) {
        val editor = preferences.edit()
        for (name in playlistNames()) {
            val members = playlistMembers(name)
            if (old in members) {
                val updated = (members - old).toMutableSet()
                if (replacement != null) updated.add(replacement)
                editor.putStringSet("playlist:" + name, updated)
            }
        }
        editor.apply()
    }

    private fun playlistNames(): Set<String> =
        preferences.getStringSet("playlists", emptySet())?.toSet() ?: emptySet()

    private fun playlistMembers(name: String): Set<String> =
        preferences.getStringSet("playlist:" + name, emptySet())?.toSet() ?: emptySet()

    private fun showPlaylists() {
        val names = playlistNames().sorted()
        val labels = listOf("Все треки", "Создать плейлист") + names
        AlertDialog.Builder(this).setTitle("Плейлисты")
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    0 -> selectPlaylist(null)
                    1 -> createPlaylist()
                    else -> showPlaylistActions(names[which - 2])
                }
            }.setNegativeButton("Отмена", null).show()
    }

    private fun selectPlaylist(name: String?) {
        selectedPlaylist = name
        preferences.edit().putString("selected_playlist", name).apply()
        renderLibrary()
        status.text = if (name == null) "Все треки" else "Плейлист: " + name
    }

    private fun createPlaylist() {
        val input = EditText(this).apply { hint = "Название"; setSingleLine(true) }
        val dialog = AlertDialog.Builder(this).setTitle("Новый плейлист").setView(input)
            .setNegativeButton("Отмена", null).setPositiveButton("Создать", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                if (name.isBlank() || name.length > 60 || name in playlistNames()) {
                    input.error = "Введите уникальное название до 60 символов"
                } else {
                    preferences.edit().putStringSet("playlists", playlistNames() + name).apply()
                    dialog.dismiss()
                    selectPlaylist(name)
                }
            }
        }
        dialog.show()
    }

    private fun showPlaylistActions(name: String) {
        AlertDialog.Builder(this).setTitle(name)
            .setItems(arrayOf("Открыть", "Выбрать треки", "Удалить плейлист")) { _, which ->
                when (which) {
                    0 -> selectPlaylist(name)
                    1 -> {
                        val files = tracks.toList()
                        val members = playlistMembers(name)
                        val checked = BooleanArray(files.size) { files[it].name in members }
                        AlertDialog.Builder(this).setTitle("Треки плейлиста")
                            .setMultiChoiceItems(files.map { displayName(it) }.toTypedArray(), checked) { _, index, value ->
                                checked[index] = value
                            }.setNegativeButton("Отмена", null).setPositiveButton("Сохранить") { _, _ ->
                                val chosen = files.indices.filter { checked[it] }.map { files[it].name }.toSet()
                                preferences.edit().putStringSet("playlist:" + name, chosen).apply()
                                selectPlaylist(name)
                            }.show()
                    }
                    2 -> AlertDialog.Builder(this).setMessage("Удалить плейлист? Файлы останутся.")
                        .setNegativeButton("Отмена", null).setPositiveButton("Удалить") { _, _ ->
                            preferences.edit().putStringSet("playlists", playlistNames() - name)
                                .remove("playlist:" + name).apply()
                            if (selectedPlaylist == name) selectPlaylist(null)
                        }.show()
                }
            }.setNegativeButton("Отмена", null).show()
    }

    private fun displayName(file: File): String {
        val tagged = metadataCache[file.absolutePath]?.title.orEmpty()
        return preferences.getString("display_name:" + file.name, null)?.takeIf { it.isNotBlank() }
            ?: tagged.ifBlank { file.name.substringAfter('_', file.name).substringBeforeLast('.', file.name) }
    }

    private fun showEditDialog(file: File) {
        val actions = if (file.extension.equals("mp3", ignoreCase = true))
            arrayOf("Редактировать теги", "Переименовать файл", "Удалить из приложения")
        else arrayOf("Переименовать файл", "Удалить из приложения")
        AlertDialog.Builder(this).setTitle("Действия с треком")
            .setItems(actions) { _, which ->
                when (actions[which]) {
                    "Редактировать теги" -> showTagDialog(file)
                    "Переименовать файл" -> showRenameDialog(file)
                    else -> AlertDialog.Builder(this)
                        .setTitle("Удалить трек?")
                        .setMessage("Копия в приложении будет удалена. Исходный файл на устройстве останется.")
                        .setNegativeButton("Отмена", null)
                        .setPositiveButton("Удалить") { _, _ -> removeTrack(file) }.show()
                }
            }.setNegativeButton("Отмена", null).show()
    }

    private fun showRenameDialog(file: File) {
        val input = EditText(this).apply {
            setSingleLine(true)
            setText(displayName(file))
            selectAll()
        }
        AlertDialog.Builder(this).setTitle("Переименовать файл").setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить", null).create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val name = input.text.toString().trim()
                        if (name.isEmpty() || name.length > 100 || name.any { it == '/' || it == '\\' || it.code < 32 } || name == "." || name == "..") {
                            input.error = "Недопустимое имя"
                            return@setOnClickListener
                        }
                        val parent = file.parentFile ?: return@setOnClickListener
                        val extension = file.extension
                        val target = File(parent, "${System.currentTimeMillis()}_$name" + if (extension.isEmpty()) "" else ".$extension")
                        if (!file.isFile || target.exists() || !file.renameTo(target)) {
                            input.error = "Не удалось переименовать файл"
                            return@setOnClickListener
                        }
                        metadataCache.remove(file.absolutePath)?.let { metadataCache[target.absolutePath] = it }
                        updatePlaylistReferences(file.name, target.name)
                        preferences.edit().remove("display_name:" + file.name)
                            .putString("display_name:" + target.name, name).apply()
                        resetQueueAfterFileChange(file, target)
                        dialog.dismiss()
                        status.text = "Файл переименован"
                    }
                }
                dialog.show()
            }
    }

    private fun removeTrack(file: File) {
        if (!file.isFile || !file.delete()) {
            status.text = "Не удалось удалить файл"
            return
        }
        metadataCache.remove(file.absolutePath)
        updatePlaylistReferences(file.name, null)
        preferences.edit().remove("display_name:" + file.name).apply()
        resetQueueAfterFileChange(file, null)
        status.text = "Трек удалён из приложения"
    }

    private fun resetQueueAfterFileChange(old: File, replacement: File?) {
        val active = player
        val selected = tracks.getOrNull(currentIndex)
        val position = active?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val playing = active?.isPlaying == true
        val next = if (selected?.absolutePath == old.absolutePath) replacement else selected
        active?.stop()
        active?.clearMediaItems()
        currentIndex = -1
        preferences.edit().remove("last_track").remove("last_position").apply()
        refreshLibrary()
        val index = tracks.indexOfFirst { it.absolutePath == next?.absolutePath }
        if (active != null && index >= 0) {
            currentIndex = index
            active.setMediaItems(buildMediaItems(), index, if (selected?.absolutePath == old.absolutePath && replacement == null) 0L else position)
            active.prepare()
            if (playing) active.play() else active.pause()
            savePlaybackState()
        }
        updateNowPlaying()
        updatePlayButton()
    }

    private fun showTagDialog(file: File) {
        if (!file.extension.equals("mp3", ignoreCase = true)) {
            status.text = "Редактирование тегов доступно для MP3"
            return
        }
        status.text = "Читаю теги MP3…"
        Thread {
            val meta = try { Mp3TagEditor.read(file) } catch (_: Exception) { Mp3Metadata() }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                editTarget = file
                pendingCoverUri = null
                val form = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(8), dp(20), dp(4))
                }
                fun field(hint: String, value: String, multiline: Boolean = false): EditText = EditText(this).apply {
                    this.hint = hint
                    setText(value)
                    setTextColor(WHITE)
                    setHintTextColor(MUTED)
                    textSize = 15f
                    setSingleLine(!multiline)
                    if (multiline) {
                        minLines = 4
                        maxLines = 8
                        gravity = Gravity.TOP
                        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    } else {
                        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    }
                    backgroundTintList = android.content.res.ColorStateList.valueOf(MUTED)
                }
                editTitleField = field("Название", meta.title.ifBlank { file.name.substringAfter('_', file.name).substringBeforeLast('.', file.name) })
                editArtistField = field("Исполнитель", meta.artist)
                editLyricsField = field("Текст песни", meta.lyrics, true)
                form.addView(editTitleField)
                form.addView(editArtistField)
                form.addView(editLyricsField)
                lateinit var transcribeButton: TextView
                transcribeButton = control("РАСПОЗНАТЬ ТЕКСТ ОФЛАЙН", 46) {
                    transcribeButton.isEnabled = false
                    status.text = "Подготовка Whisper и распознавание…"
                    Thread {
                        try {
                            val recognized = WhisperTranscriber.transcribe(this@MainActivity, file)
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    editLyricsField?.setText(recognized)
                                    status.text = "Текст распознан офлайн — проверьте результат перед сохранением"
                                    transcribeButton.isEnabled = true
                                }
                            }
                        } catch (error: Exception) {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    status.text = error.message?.take(140) ?: "Не удалось распознать текст"
                                    transcribeButton.isEnabled = true
                                }
                            }
                        }
                    }.start()
                }.apply {
                    textSize = 11f
                    background = rounded(ACTIVE, 14)
                }
                form.addView(transcribeButton, LinearLayout.LayoutParams(-1, dp(46)).apply {
                    topMargin = dp(8)
                })
                form.addView(label("РАБОТАЕТ БЕЗ ИНТЕРНЕТА · РУССКИЙ И АНГЛИЙСКИЙ", 9f, MUTED, false).apply {
                    setPadding(0, dp(6), 0, dp(4))
                })
                editCoverLabel = label("ОБЛОЖКА НЕ ИЗМЕНЕНА", 10f, MUTED, true).apply { setPadding(0, dp(12), 0, dp(8)) }
                form.addView(editCoverLabel)
                form.addView(control("ВЫБРАТЬ ОБЛОЖКУ", 46) {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }
                    startActivityForResult(intent, PICK_COVER)
                })
                val scroll = ScrollView(this).apply { addView(form) }
                val dialog = AlertDialog.Builder(this)
                    .setTitle("РЕДАКТИРОВАНИЕ MP3")
                    .setView(scroll)
                    .setNegativeButton("ОТМЕНА", null)
                    .setPositiveButton("СОХРАНИТЬ", null)
                    .create()
                editDialog = dialog
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val title = editTitleField?.text?.toString().orEmpty()
                        val artist = editArtistField?.text?.toString().orEmpty()
                        val lyrics = editLyricsField?.text?.toString().orEmpty()
                        if (title.length > 200 || artist.length > 200 || lyrics.length > 100_000) {
                            status.text = "Слишком длинные данные"
                            return@setOnClickListener
                        }
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                        status.text = "Сохраняю изменения…"
                        val selectedCover = pendingCoverUri
                        Thread {
                            var coverFile: File? = null
                            try {
                                if (selectedCover != null) coverFile = prepareCover(selectedCover)
                                Mp3TagEditor.write(file, title, artist, lyrics, coverFile)
                                metadataCache[file.absolutePath] = Mp3TagEditor.read(file)
                                preferences.edit().remove("display_name:" + file.name).apply()
                                runOnUiThread {
                                    if (!isFinishing) {
                                        status.text = "Теги MP3 успешно обновлены"
                                        refreshLibrary()
                                        val index = tracks.indexOfFirst { it.absolutePath == file.absolutePath }
                                        if (index >= 0 && index == currentIndex) {
                                            val oldPosition = player?.currentPosition ?: 0L
                                            val wasPlaying = player?.isPlaying == true
                                            playTrack(index)
                                            player?.seekTo(oldPosition)
                                            if (!wasPlaying) player?.pause()
                                        }
                                        dialog.dismiss()
                                    }
                                }
                            } catch (_: Exception) {
                                runOnUiThread {
                                    if (!isFinishing) {
                                        status.text = "Не удалось сохранить теги. Исходный MP3 сохранён."
                                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                                    }
                                }
                            } finally {
                                coverFile?.delete()
                            }
                        }.start()
                    }
                }
                dialog.show()
                status.text = "Можно изменить название, исполнителя, текст и обложку"
            }
        }.start()
    }

    private fun prepareCover(uri: Uri): File {
        val raw = File(cacheDir, "cover-source-${System.nanoTime()}.img")
        val output = File(cacheDir, "cover-${System.nanoTime()}.jpg")
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                raw.outputStream().use { out ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= 8L * 1024L * 1024L) { "Обложка слишком большая" }
                        out.write(buffer, 0, n)
                    }
                }
            } ?: throw IllegalArgumentException("Не удалось прочитать изображение")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(raw.absolutePath, bounds)
            require(bounds.outWidth in 1..8000 && bounds.outHeight in 1..8000 &&
                bounds.outWidth.toLong() * bounds.outHeight.toLong() <= 40_000_000L) { "Недопустимые размеры изображения" }
            val options = BitmapFactory.Options()
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
            options.inSampleSize = sample
            val bitmap = BitmapFactory.decodeFile(raw.absolutePath, options)
                ?: throw IllegalArgumentException("Файл не является корректным изображением")
            try {
                output.outputStream().use { stream ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)) throw IllegalStateException("Ошибка обработки обложки")
                }
            } finally { bitmap.recycle() }
            require(output.length() in 1..(5L * 1024L * 1024L)) { "Обложка слишком большая после обработки" }
            return output
        } catch (e: Exception) {
            output.delete()
            throw e
        } finally { raw.delete() }
    }

    private fun playTrack(index: Int) {
        if (index !in tracks.indices) return
        val active = player
        if (active == null) {
            status.text = "Плеер ещё запускается"
            return
        }
        currentIndex = index
        val items = buildMediaItems()
        active.setMediaItems(items, index, 0L)
        active.prepare()
        active.play()
        updateNowPlaying()
        updatePlayButton()
        updateProgress()
        savePlaybackState()
    }

    private fun updateNowPlaying() {
        val file = tracks.getOrNull(currentIndex)
        trackTitle.text = file?.let { displayName(it) } ?: "Музыка не выбрана"
        trackArtist.text = file?.let { metadataCache[it.absolutePath]?.artist?.ifBlank { "НЕИЗВЕСТНЫЙ ИСПОЛНИТЕЛЬ" } ?: "ЛОКАЛЬНАЯ КОЛЛЕКЦИЯ" } ?: "MONO NODE · OFFLINE"
        val artwork = file?.let { metadataCache[it.absolutePath]?.artwork }
        if (artwork != null && artwork.isNotEmpty()) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(artwork, 0, artwork.size, options)
            options.inSampleSize = maxOf(1, maxOf(options.outWidth, options.outHeight) / 900)
            options.inJustDecodeBounds = false
            val bitmap = BitmapFactory.decodeByteArray(artwork, 0, artwork.size, options)
            if (bitmap != null) coverArt.setImageBitmap(bitmap) else coverArt.setImageDrawable(roundedPlaceholder())
        } else {
            coverArt.setImageDrawable(roundedPlaceholder())
        }
        if (::library.isInitialized) {
            for (childIndex in 0 until library.childCount) {
                val row = library.getChildAt(childIndex)
                row.background = rounded(
                    if ((row.tag as? Int) == currentIndex) ACTIVE else PANEL,
                    16
                )
            }
        }
    }


    private fun formatTime(milliseconds: Long): String {
        if (milliseconds < 0L || milliseconds == androidx.media3.common.C.TIME_UNSET) return "--:--"
        val totalSeconds = milliseconds / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        else String.format(java.util.Locale.ROOT, "%02d:%02d", minutes, seconds)
    }

    private fun updateTimeText(progress: Int? = null) {
        if (!::timeLabel.isInitialized) return
        val active = player
        val duration = active?.duration ?: androidx.media3.common.C.TIME_UNSET
        val position = if (progress != null && duration > 0L && duration != androidx.media3.common.C.TIME_UNSET)
            duration * progress / 1000L else active?.currentPosition ?: 0L
        timeLabel.text = "${formatTime(position)} / ${formatTime(duration)}"
    }

    private fun updateProgress() {
        if (!::seekBar.isInitialized) return
        val active = player
        val duration = active?.duration ?: androidx.media3.common.C.TIME_UNSET
        val validDuration = duration > 0L && duration != androidx.media3.common.C.TIME_UNSET
        seekBar.isEnabled = validDuration
        if (!userSeeking) {
            val position = active?.currentPosition?.coerceAtLeast(0L) ?: 0L
            seekBar.progress = if (validDuration) ((position.coerceAtMost(duration) * 1000L) / duration).toInt() else 0
            updateTimeText()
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
        else active.seekToPrevious()
    }

    private fun skipNext() {
        val active = player ?: return
        if (active.mediaItemCount == 0) {
            if (tracks.isNotEmpty()) playTrack(0)
        } else active.seekToNext()
    }

    private fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        player?.shuffleModeEnabled = shuffleEnabled
        preferences.edit().putBoolean("shuffle", shuffleEnabled).apply()
        updateModeButtons()
    }

    private fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        player?.repeatMode = repeatMode
        preferences.edit().putInt("repeat", repeatMode).apply()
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

    private fun savePlaybackState() {
        val active = player ?: return
        val file = tracks.getOrNull(active.currentMediaItemIndex) ?: tracks.getOrNull(currentIndex) ?: return
        preferences.edit()
            .putString("last_track", file.absolutePath)
            .putLong("last_position", active.currentPosition.coerceAtLeast(0L))
            .putBoolean("shuffle", active.shuffleModeEnabled)
            .putInt("repeat", active.repeatMode)
            .apply()
    }

    private fun restoreLastTrack(controller: MediaController) {
        val savedPath = preferences.getString("last_track", null) ?: return
        val index = tracks.indexOfFirst { it.absolutePath == savedPath }
        if (index < 0) return
        val items = buildMediaItems()
        controller.setMediaItems(items, index, preferences.getLong("last_position", 0L).coerceAtLeast(0L))
        controller.prepare()
        currentIndex = index
        updateNowPlaying()
        updatePlayButton()
    }

    private fun buildMediaItems() = tracks.map { file ->
        val meta = metadataCache[file.absolutePath]
        MediaItem.Builder().setUri(Uri.fromFile(file))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(displayName(file)).setArtist(meta?.artist).setArtworkData(meta?.artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER).build())
            .build()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        updateProgress()
        scheduleProgressUpdates()
    }

    override fun onPause() {
        activityResumed = false
        progressHandler.removeCallbacks(progressUpdater)
        savePlaybackState()
        super.onPause()
    }

    override fun onDestroy() {
        savePlaybackState()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        player = null
        progressHandler.removeCallbacks(progressUpdater)
        super.onDestroy()
    }
}
