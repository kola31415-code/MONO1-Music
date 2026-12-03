package com.mono.music

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

class TranscriptionActivity : Activity() {
    companion object {
        private const val PICK_AUDIO = 4101
        private const val SAVE_TEXT = 4102
        private const val MODEL_ASSET = "vosk-model-small-ru-0.22"
        private const val SAMPLE_RATE = 16_000
        private const val MAX_AUDIO_BYTES = 300L * 1024L * 1024L
        private const val MAX_DURATION_US = 3L * 60L * 60L * 1_000_000L
        private const val BG = 0xFF090909.toInt()
        private const val PANEL = 0xFF171717.toInt()
        private const val ACTIVE = 0xFF292929.toInt()
        private const val WHITE = 0xFFF5F5F5.toInt()
        private const val MUTED = 0xFF999999.toInt()
    }

    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private lateinit var result: TextView
    private lateinit var selectButton: TextView
    private lateinit var copyButton: TextView
    private lateinit var saveButton: TextView
    private var transcript = ""
    @Volatile private var cancelled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        buildUi()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            setBackgroundColor(BG)
        }
        root.addView(text("MONO NODE  /  TOOLS", 10f, MUTED, true))
        root.addView(text("Аудио → текст", 28f, WHITE, true).apply {
            setPadding(0, dp(12), 0, dp(6))
        })
        root.addView(text("Распознавание речи на устройстве. Без сети.", 13f, MUTED, false).apply {
            setPadding(0, 0, 0, dp(22))
        })

        val modelCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(PANEL, 18)
        }
        modelCard.addView(text("МОДЕЛЬ", 9f, MUTED, true))
        modelCard.addView(text("Русский · Vosk Small", 15f, WHITE, true).apply {
            setPadding(0, dp(7), 0, dp(4))
        })
        modelCard.addView(text("Модель встроена в приложение. Интернет не нужен.", 11f, MUTED, false))
        root.addView(modelCard)

        selectButton = button("ВЫБРАТЬ MP3", true) { pickAudio() }
        root.addView(selectButton, LinearLayout.LayoutParams(-1, dp(54)).apply {
            topMargin = dp(18)
        })
        status = text("Выбери аудиофайл для распознавания.", 12f, MUTED, false).apply {
            setPadding(dp(2), dp(14), dp(2), dp(12))
        }
        root.addView(status)

        val resultCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(PANEL, 18)
        }
        resultCard.addView(text("РЕЗУЛЬТАТ", 9f, MUTED, true))
        result = text("Здесь появится распознанный текст.", 14f, MUTED, false).apply {
            setPadding(0, dp(12), 0, dp(4))
            setTextIsSelectable(true)
            textIsSelectable = true
        }
        val resultScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(result)
        }
        resultCard.addView(resultScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(resultCard, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(8)
        })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        copyButton = button("КОПИРОВАТЬ", false) { copyTranscript() }
        saveButton = button("СОХРАНИТЬ TXT", false) { saveTranscript() }
        copyButton.isEnabled = false
        saveButton.isEnabled = false
        actions.addView(copyButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            rightMargin = dp(6)
        })
        actions.addView(saveButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            leftMargin = dp(6)
        })
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(48)).apply {
            topMargin = dp(14)
        })

        val back = button("НАЗАД", false) { finish() }
        root.addView(back, LinearLayout.LayoutParams(-1, dp(44)).apply {
            topMargin = dp(10)
        })

        setContentView(root)
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean) =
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

    private fun button(value: String, primary: Boolean, action: () -> Unit) =
        TextView(this).apply {
            text = value
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(if (primary) Color.BLACK else WHITE)
            background = rounded(if (primary) WHITE else ACTIVE, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener { if (isEnabled) action() }
        }

    private fun pickAudio() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/mpeg"
        }
        startActivityForResult(intent, PICK_AUDIO)
    }

    @Deprecated("Handled for compatibility with the system document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data!!
        when (requestCode) {
            PICK_AUDIO -> transcribe(uri)
            SAVE_TEXT -> try {
                contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(transcript)
                } ?: throw IllegalStateException("Не удалось открыть файл")
                status.text = "Текст сохранён."
            } catch (_: Exception) {
                status.text = "Не удалось сохранить файл."
            }
        }
    }

    private fun transcribe(uri: Uri) {
        try {
            var displayName = ""
            var fileSize = -1L
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) {
                    displayName = it.getString(0).orEmpty()
                    fileSize = if (it.isNull(1)) -1L else it.getLong(1)
                }
            }
            val mime = contentResolver.getType(uri)?.lowercase().orEmpty()
            val isMp3Name = displayName.endsWith(".mp3", ignoreCase = true)
            val isMp3Mime = mime in setOf("audio/mpeg", "audio/mp3", "audio/x-mp3")
            require(displayName.isBlank() || isMp3Name || isMp3Mime) {
                "Выбери MP3-файл."
            }
            if (fileSize < 0L) {
                fileSize = contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            }
            require(fileSize < 0L || fileSize <= MAX_AUDIO_BYTES) { "Файл больше 300 МБ." }
        } catch (error: Exception) {
            status.text = error.message ?: "Не удалось открыть файл."
            return
        }
        selectButton.isEnabled = false
        copyButton.isEnabled = false
        saveButton.isEnabled = false
        transcript = ""
        result.text = ""
        result.setTextColor(WHITE)
        status.text = "Подготовка модели…"
        worker.execute {
            try {
                val modelPath = ensureModel()
                runOnUiThread { if (!isFinishing) status.text = "Распознавание…" }
                Model(modelPath).use { model ->
                    Recognizer(model, SAMPLE_RATE.toFloat()).use { recognizer ->
                        transcript = decodeAudio(uri, recognizer).trim()
                    }
                }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        result.text = transcript.ifBlank { "Речь не обнаружена." }
                        result.setTextColor(WHITE)
                        status.text = "Готово."
                        copyButton.isEnabled = transcript.isNotBlank()
                        saveButton.isEnabled = transcript.isNotBlank()
                        selectButton.isEnabled = true
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        status.text = error.message?.take(160) ?: "Не удалось распознать аудио."
                        selectButton.isEnabled = true
                    }
                }
            }
        }
    }

    private fun ensureModel(): String {
        val target = File(filesDir, MODEL_ASSET)
        val marker = File(target, "am/final.mdl")
        val ready = File(filesDir, "$MODEL_ASSET.ready")
        if (ready.isFile && marker.isFile && marker.length() > 0L) return target.absolutePath

        target.deleteRecursively()
        ready.delete()
        require(target.mkdirs()) { "Не удалось подготовить модель." }
        copyAssetDirectory(MODEL_ASSET, target)
        require(marker.isFile && marker.length() > 0L) { "Модель не найдена в приложении." }
        require(File(target, "conf/model.conf").isFile) { "Модель повреждена." }
        ready.writeText("ready")
        return target.absolutePath
    }

    private fun copyAssetDirectory(assetPath: String, destination: File) {
        val entries = assets.list(assetPath) ?: emptyArray()
        require(entries.isNotEmpty()) { "Файлы модели отсутствуют." }
        entries.forEach { entry ->
            val childAsset = "$assetPath/$entry"
            val childFile = File(destination, entry)
            val children = assets.list(childAsset)
            if (children != null && children.isNotEmpty()) {
                require(childFile.mkdirs() || childFile.isDirectory) { "Ошибка распаковки модели." }
                copyAssetDirectory(childAsset, childFile)
            } else {
                assets.open(childAsset).use { input ->
                    childFile.outputStream().buffered().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    private fun decodeAudio(uri: Uri, recognizer: Recognizer): String {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(this, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("В файле нет аудиодорожки.")
            extractor.selectTrack(trackIndex)
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("Неизвестный формат аудио.")
            require(mime.equals("audio/mpeg", ignoreCase = true) ||
                mime.equals("audio/mp3", ignoreCase = true)) {
                "Этот файл не распознан как MP3."
            }
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION))
                inputFormat.getLong(MediaFormat.KEY_DURATION) else -1L
            require(durationUs <= MAX_DURATION_US || durationUs < 0L) {
                "Длительность MP3 превышает 3 часа."
            }
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false
            var outputFormat = inputFormat
            var phase = 0
            var encodedBytes = 0L
            val samples = ArrayList<Short>(4096)
            val recognizedText = StringBuilder()

            while (!outputEnded && !cancelled && !Thread.currentThread().isInterrupted) {
                if (!inputEnded) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)
                            ?: throw IllegalStateException("Ошибка аудиодекодера.")
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            encodedBytes += size.toLong()
                            require(encodedBytes <= MAX_AUDIO_BYTES) { "Файл больше 300 МБ." }
                            decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outputFormat = decoder.outputFormat
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        if (info.size > 0) {
                            val sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            val channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            val pcmEncoding = if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING))
                                outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) else 2
                            require(pcmEncoding == 2 || pcmEncoding == 4) {
                                "Неподдерживаемый формат PCM."
                            }
                            val bytesPerSample = if (pcmEncoding == 4) 4 else 2
                            require(sampleRate in 8_000..192_000 && channels in 1..8) {
                                "Неподдерживаемые параметры аудио."
                            }
                            val buffer = decoder.getOutputBuffer(outputIndex)
                                ?: throw IllegalStateException("Ошибка чтения аудио.")
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.order(ByteOrder.nativeOrder())
                            while (buffer.remaining() >= channels * bytesPerSample) {
                                var sum = 0
                                repeat(channels) {
                                    val sample = if (pcmEncoding == 4) {
                                        (buffer.float.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
                                    } else {
                                        buffer.short.toInt()
                                    }
                                    sum += sample
                                }
                                val mono = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                phase += SAMPLE_RATE
                                while (phase >= sampleRate) {
                                    samples.add(mono)
                                    phase -= sampleRate
                                }
                            }
                            if (samples.isNotEmpty()) {
                                val pcm = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                                samples.forEach { pcm.putShort(it) }
                                val bytes = pcm.array()
                                if (recognizer.acceptWaveForm(bytes, bytes.size)) {
                                    val segment = JSONObject(recognizer.result).optString("text").trim()
                                    if (segment.isNotBlank()) recognizedText.append(segment).append(' ')
                                }
                                samples.clear()
                            }
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputEnded = true
                        decoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Распознавание отменено.")
            val finalSegment = JSONObject(recognizer.finalResult).optString("text").trim()
            if (finalSegment.isNotBlank()) recognizedText.append(finalSegment)
            return recognizedText.toString()
        } finally {
            try { decoder?.stop() } catch (_: Exception) { }
            decoder?.release()
            extractor.release()
        }
    }

    private fun copyTranscript() {
        if (transcript.isBlank()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("MONO NODE transcript", transcript))
        status.text = "Текст скопирован."
    }

    private fun saveTranscript() {
        if (transcript.isBlank()) return
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "mono-transcript.txt")
        }
        startActivityForResult(intent, SAVE_TEXT)
    }

    override fun onDestroy() {
        cancelled = true
        worker.shutdownNow()
        super.onDestroy()
    }
}
