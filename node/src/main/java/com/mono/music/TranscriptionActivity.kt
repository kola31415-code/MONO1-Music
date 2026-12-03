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
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.ffmpegkit.whisper.Whisper
import dev.ffmpegkit.whisper.WhisperConfig
import kotlinx.coroutines.runBlocking
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

class TranscriptionActivity : Activity() {
    companion object {
        const val EXTRA_AUDIO_PATH = "com.mono.node.EXTRA_AUDIO_PATH"
        private const val SAVE_TEXT = 4102
        private const val MODEL_ASSET = "models/ggml-small.bin"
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
    private lateinit var copyButton: TextView
    private lateinit var saveButton: TextView
    private var transcript = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        buildUi()

        val path = intent.getStringExtra(EXTRA_AUDIO_PATH)
        if (path.isNullOrBlank()) {
            status.text = "Вернись в плеер и выбери песню."
        } else {
            startTranscription(File(path))
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            setBackgroundColor(BG)
        }
        root.addView(text("MONO NODE  /  LYRICS", 10f, MUTED, true))
        root.addView(text("Текст песни", 28f, WHITE, true).apply {
            setPadding(0, dp(12), 0, dp(6))
        })
        root.addView(text("Локальное распознавание вокала. Без сети.", 13f, MUTED, false).apply {
            setPadding(0, 0, 0, dp(22))
        })

        val modelCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(PANEL, 18)
        }
        modelCard.addView(text("МОДЕЛЬ РАСПОЗНАВАНИЯ", 9f, MUTED, true))
        modelCard.addView(text("Whisper Small · Multilingual", 15f, WHITE, true).apply {
            setPadding(0, dp(7), 0, dp(4))
        })
        modelCard.addView(text("Около 466 МБ · несколько языков · офлайн", 11f, MUTED, false))
        root.addView(modelCard)

        status = text("Подготовка…", 12f, MUTED, false).apply {
            setPadding(dp(2), dp(14), dp(2), dp(12))
        }
        root.addView(status)

        val resultCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(PANEL, 18)
        }
        resultCard.addView(text("РАСПОЗНАННЫЙ ТЕКСТ", 9f, MUTED, true))
        result = text("Здесь появится текст песни.", 14f, MUTED, false).apply {
            setPadding(0, dp(12), 0, dp(4))
            setTextIsSelectable(true)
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

        val back = button("НАЗАД К ПЛЕЕРУ", false) { finish() }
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

    private fun startTranscription(audio: File) {
        try {
            val musicDirectory = File(filesDir, "music").canonicalFile
            require(audio.isFile && audio.canonicalFile.parentFile == musicDirectory) {
                "Не удалось найти выбранный трек в медиатеке."
            }
            require(audio.extension.equals("mp3", ignoreCase = true)) {
                "Пока поддерживаются MP3-файлы."
            }
            require(audio.length() in 1..MAX_AUDIO_BYTES) { "Размер трека должен быть до 300 МБ." }
        } catch (error: Exception) {
            status.text = error.message ?: "Не удалось открыть песню."
            return
        }

        copyButton.isEnabled = false
        saveButton.isEnabled = false
        transcript = ""
        result.text = ""
        result.setTextColor(WHITE)
        status.text = "Проверяю, есть ли текст в тегах MP3…"

        worker.execute {
            var wavFile: File? = null
            try {
                val embeddedLyrics = try {
                    Mp3TagEditor.read(audio).lyrics.trim()
                } catch (_: Exception) {
                    ""
                }

                val recognized = if (embeddedLyrics.isNotBlank()) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            status.text = "Найден готовый текст внутри MP3."
                        }
                    }
                    embeddedLyrics
                } else {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            status.text = "Подготавливаю аудио для Whisper…"
                        }
                    }
                    wavFile = decodeToWav(audio)

                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            status.text = "Распознаю вокал. Это может занять несколько минут…"
                        }
                    }

                    val model = runBlocking {
                        Whisper.loadModelFromAsset(applicationContext, MODEL_ASSET)
                    }
                    try {
                        val config = WhisperConfig(
                            language = "auto",
                            translate = false,
                            threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                            printTimestamps = false
                        )
                        runBlocking {
                            Whisper.transcribe(model, wavFile!!.absolutePath, config).text.trim()
                        }
                    } finally {
                        Whisper.releaseModel(model)
                    }
                }

                transcript = recognized
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        result.text = transcript.ifBlank {
                            "Не удалось разобрать слова в этой записи."
                        }
                        result.setTextColor(WHITE)
                        status.text = if (embeddedLyrics.isNotBlank()) {
                            "Готово · использован текст из MP3."
                        } else {
                            "Готово · Whisper Small · " + audio.name
                        }
                        copyButton.isEnabled = transcript.isNotBlank()
                        saveButton.isEnabled = transcript.isNotBlank()
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        status.text = error.message?.take(180)
                            ?: "Не удалось распознать песню."
                    }
                }
            } finally {
                wavFile?.delete()
            }
        }
    }

    private fun decodeToWav(audio: File): File {
        val wavFile = File.createTempFile("mono-lyrics-", ".wav", cacheDir)
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null

        try {
            extractor.setDataSource(audio.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("В файле нет аудиодорожки.")
            extractor.selectTrack(trackIndex)

            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("Неизвестный формат аудио.")
            require(mime.equals("audio/mpeg", ignoreCase = true) ||
                mime.equals("audio/mp3", ignoreCase = true)) {
                "Этот файл не распознан как MP3."
            }

            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                -1L
            }
            require(durationUs < 0L || durationUs <= MAX_DURATION_US) {
                "Длительность трека превышает 3 часа."
            }

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            var dataBytes = 0L
            val output = BufferedOutputStream(FileOutputStream(wavFile))
            try {
                output.write(ByteArray(44))
                val chunk = ByteArray(8192)
                var chunkSize = 0

            fun flushChunk() {
                if (chunkSize > 0) {
                    output.write(chunk, 0, chunkSize)
                    dataBytes += chunkSize.toLong()
                    chunkSize = 0
                }
            }

            fun emitSample(sample: Float) {
                val pcm = (sample.coerceIn(-1f, 1f) * 32767f).toInt()
                chunk[chunkSize++] = (pcm and 0xFF).toByte()
                chunk[chunkSize++] = ((pcm shr 8) and 0xFF).toByte()
                if (chunkSize >= chunk.size - 1) flushChunk()
            }

            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false
            var outputFormat = inputFormat
            var inputFrameIndex = 0L
            var nextOutputPosition = 0.0
            var previousSample: Float? = null
            var encodedBytes = 0L

            while (!outputEnded) {
                if (!inputEnded) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)
                            ?: throw IllegalStateException("Ошибка аудиодекодера.")
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(
                                inputIndex, 0, 0, 0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEnded = true
                        } else {
                            encodedBytes += size.toLong()
                            require(encodedBytes <= MAX_AUDIO_BYTES) {
                                "Размер аудио превышает 300 МБ."
                            }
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
                            val pcmEncoding = if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            } else {
                                2
                            }
                            require(pcmEncoding == 2 || pcmEncoding == 4) {
                                "Неподдерживаемый формат PCM."
                            }
                            require(sampleRate in 8_000..192_000 && channels in 1..8) {
                                "Неподдерживаемые параметры аудио."
                            }

                            val bytesPerSample = if (pcmEncoding == 4) 4 else 2
                            val buffer = decoder.getOutputBuffer(outputIndex)
                                ?: throw IllegalStateException("Ошибка чтения аудио.")
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.order(ByteOrder.nativeOrder())

                            val step = sampleRate.toDouble() / SAMPLE_RATE.toDouble()
                            while (buffer.remaining() >= channels * bytesPerSample) {
                                var sum = 0f
                                repeat(channels) {
                                    val value = if (pcmEncoding == 4) {
                                        buffer.float
                                    } else {
                                        buffer.short.toFloat() / 32768f
                                    }
                                    sum += value
                                }
                                val currentSample = sum / channels
                                val previous = previousSample
                                if (previous == null) {
                                    emitSample(currentSample)
                                    nextOutputPosition = step
                                } else {
                                    while (nextOutputPosition <= inputFrameIndex.toDouble()) {
                                        val fraction = (nextOutputPosition - (inputFrameIndex - 1L))
                                            .coerceIn(0.0, 1.0).toFloat()
                                        emitSample(previous + (currentSample - previous) * fraction)
                                        nextOutputPosition += step
                                    }
                                }
                                previousSample = currentSample
                                inputFrameIndex += 1L
                            }
                        }

                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEnded = true
                        }
                        decoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }

                flushChunk()
                output.flush()
            } finally {
                output.close()
            }
            writeWavHeader(wavFile, dataBytes)
            require(dataBytes > 0L) { "Не удалось декодировать аудио." }
            return wavFile
        } catch (error: Exception) {
            wavFile.delete()
            throw error
        } finally {
            try {
                decoder?.stop()
            } catch (_: Exception) {
            }
            decoder?.release()
            extractor.release()
        }
    }

    private fun writeWavHeader(file: File, dataSize: Long) {
        require(dataSize <= Int.MAX_VALUE - 36L) { "Слишком длинный аудиофайл." }
        RandomAccessFile(file, "rw").use { wav ->
            wav.seek(0)
            wav.writeBytes("RIFF")
            writeLittleEndianInt(wav, (36L + dataSize).toInt())
            wav.writeBytes("WAVE")
            wav.writeBytes("fmt ")
            writeLittleEndianInt(wav, 16)
            writeLittleEndianShort(wav, 1)
            writeLittleEndianShort(wav, 1)
            writeLittleEndianInt(wav, SAMPLE_RATE)
            writeLittleEndianInt(wav, SAMPLE_RATE * 2)
            writeLittleEndianShort(wav, 2)
            writeLittleEndianShort(wav, 16)
            wav.writeBytes("data")
            writeLittleEndianInt(wav, dataSize.toInt())
        }
    }

    private fun writeLittleEndianInt(output: RandomAccessFile, value: Int) {
        output.write(value and 0xFF)
        output.write((value shr 8) and 0xFF)
        output.write((value shr 16) and 0xFF)
        output.write((value shr 24) and 0xFF)
    }

    private fun writeLittleEndianShort(output: RandomAccessFile, value: Int) {
        output.write(value and 0xFF)
        output.write((value shr 8) and 0xFF)
    }

    private fun copyTranscript() {
        if (transcript.isBlank()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("MONO NODE lyrics", transcript))
        status.text = "Текст скопирован."
    }

    private fun saveTranscript() {
        if (transcript.isBlank()) return
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "mono-lyrics.txt")
        }
        startActivityForResult(intent, SAVE_TEXT)
    }

    @Deprecated("Handled for compatibility with the system document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != SAVE_TEXT || resultCode != RESULT_OK || data?.data == null) return
        try {
            contentResolver.openOutputStream(data.data!!)?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(transcript)
            } ?: throw IllegalStateException("Не удалось открыть файл.")
            status.text = "Текст сохранён."
        } catch (error: Exception) {
            status.text = error.message ?: "Не удалось сохранить файл."
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
