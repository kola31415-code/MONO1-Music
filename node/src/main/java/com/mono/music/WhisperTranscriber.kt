package com.mono.music

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Fully offline transcription. The multilingual Whisper Tiny model is packaged
 * in the APK by the build workflow and copied to app-private storage on demand.
 */
object WhisperTranscriber {
    private const val MODEL_ASSET = "ggml-tiny.bin"
    private const val MODEL_FILE = "ggml-tiny.bin"
    private const val TARGET_SAMPLE_RATE = 16_000
    private const val MAX_DURATION_SECONDS = 20 * 60

    private val native = WhisperNative()

    init {
        System.loadLibrary("mono_whisper")
    }

    fun transcribe(context: Context, mp3: File): String {
        require(mp3.isFile && mp3.extension.equals("mp3", ignoreCase = true)) {
            "Распознавание доступно для MP3"
        }
        val model = ensureModel(context)
        val samples = decodeToMono16k(context, mp3)
        require(samples.isNotEmpty()) { "В MP3 не найден аудиосигнал" }
        val result = native.transcribe(model.absolutePath, samples)
        require(result.isNotBlank()) { "Не удалось распознать речь или вокал" }
        return result.trim()
    }

    private fun ensureModel(context: Context): File {
        val folder = File(context.filesDir, "whisper").apply {
            if (!exists() && !mkdirs()) error("Не удалось подготовить папку модели")
        }
        val target = File(folder, MODEL_FILE)
        if (target.isFile && target.length() > 10_000_000L) return target

        val temporary = File(folder, "$MODEL_FILE.part")
        try {
            context.assets.open(MODEL_ASSET).buffered().use { input ->
                temporary.outputStream().buffered().use { output ->
                    input.copyTo(output, 1024 * 1024)
                }
            }
            require(temporary.length() > 10_000_000L) { "Модель Whisper отсутствует или повреждена" }
            if (target.exists()) target.delete()
            check(temporary.renameTo(target)) { "Не удалось сохранить модель Whisper" }
            return target
        } finally {
            temporary.delete()
        }
    }

    private fun decodeToMono16k(context: Context, file: File): FloatArray {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        val samples = FloatAccumulator()
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = index
                    format = candidate
                    break
                }
            }
            require(audioTrack >= 0 && format != null) { "В MP3 нет аудиодорожки" }
            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sourceIndex = 0L
            var nextOutputPosition = 0.0
            var previous = 0f
            var hasPrevious = false
            val step = sampleRate.toDouble() / TARGET_SAMPLE_RATE

            while (!outputEnded) {
                if (!inputEnded) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)!!
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outputFormat = decoder.outputFormat
                        sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val outputBuffer = decoder.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && info.size > 0) {
                            outputBuffer.position(info.offset)
                            outputBuffer.limit(info.offset + info.size)
                            outputBuffer.order(ByteOrder.LITTLE_ENDIAN)
                            val frames = info.size / (2 * channels.coerceAtLeast(1))
                            repeat(frames) {
                                var mixed = 0f
                                repeat(channels) { mixed += outputBuffer.short / 32768f }
                                val current = mixed / channels.coerceAtLeast(1)
                                if (!hasPrevious) {
                                    samples.add(current)
                                    previous = current
                                    hasPrevious = true
                                    sourceIndex++
                                    nextOutputPosition = step
                                } else {
                                    while (nextOutputPosition <= sourceIndex.toDouble()) {
                                        val fraction = (nextOutputPosition - (sourceIndex - 1).toDouble()).toFloat()
                                        samples.add(previous + (current - previous) * fraction)
                                        nextOutputPosition += step
                                    }
                                    previous = current
                                    sourceIndex++
                                }
                                if (samples.size > TARGET_SAMPLE_RATE * MAX_DURATION_SECONDS) {
                                    throw IllegalArgumentException("Для первой версии ограничение — 20 минут на трек")
                                }
                            }
                        }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputEnded = true
                        decoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            return samples.toArray()
        } finally {
            try { decoder?.stop() } catch (_: Exception) { }
            decoder?.release()
            extractor.release()
        }
    }

    private class FloatAccumulator {
        private var values = FloatArray(16_384)
        var size: Int = 0
            private set

        fun add(value: Float) {
            if (size == values.size) values = values.copyOf(values.size * 2)
            values[size++] = value
        }

        fun toArray(): FloatArray = values.copyOf(size)
    }
}

internal class WhisperNative {
    external fun transcribe(modelPath: String, samples: FloatArray): String
}
