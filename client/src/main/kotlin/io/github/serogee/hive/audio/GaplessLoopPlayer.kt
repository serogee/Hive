package io.github.serogee.hive.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Decoded 16-bit PCM audio ready for sample-exact gapless looping. */
internal class DecodedPcm(
    val bytes: ByteArray,
    val sampleRate: Int,
    val channelCount: Int,
) {
    val frameSize: Int = channelCount.coerceAtLeast(1) * BYTES_PER_SAMPLE
    val alignedLength: Int = bytes.size - (bytes.size % frameSize)

    companion object {
        const val BYTES_PER_SAMPLE = 2
    }
}

/**
 * Circular PCM byte cursor that wraps seamlessly from the end of [pcm] back to byte 0 on
 * exact frame boundaries without silence or codec resets.
 */
internal class PcmLoopCursor(
    private val pcm: ByteArray,
    private val frameSize: Int,
) {
    private val alignedLength = pcm.size - (pcm.size % frameSize)
    var byteOffset: Int = 0
        private set

    /**
     * Fills [destination] (truncated to a multiple of [frameSize]) from the looping PCM buffer.
     * Returns the number of bytes written, or 0 if [pcm] contains no complete frames.
     */
    fun fillChunk(destination: ByteArray): Int {
        if (alignedLength <= 0 || frameSize <= 0) return 0
        val target = destination.size - (destination.size % frameSize)
        if (target <= 0) return 0

        var written = 0
        while (written < target) {
            val remainingInLoop = alignedLength - byteOffset
            val toCopy = minOf(target - written, remainingInLoop)
            System.arraycopy(pcm, byteOffset, destination, written, toCopy)
            written += toCopy
            byteOffset += toCopy
            if (byteOffset >= alignedLength) byteOffset = 0
        }
        return written
    }
}

/**
 * Decodes a raw OGG Vorbis (or other MediaCodec-supported) resource into 16-bit PCM.
 * Runs synchronously and should be called on a background dispatcher.
 */
internal fun decodeRawPcm(context: Context, rawResId: Int): DecodedPcm {
    val afd = context.resources.openRawResourceFd(rawResId)
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        var trackIndex = -1
        var inputFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) {
                trackIndex = i
                inputFormat = format
                break
            }
        }
        check(trackIndex >= 0 && inputFormat != null) { "No audio track found in raw resource." }
        extractor.selectTrack(trackIndex)

        var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val mime = checkNotNull(inputFormat.getString(MediaFormat.KEY_MIME))

        val decoder = MediaCodec.createDecoderByType(mime)
        codec = decoder
        decoder.configure(inputFormat, null, null, 0)
        decoder.start()

        val output = ByteArrayOutputStream(INITIAL_PCM_BUFFER_BYTES)
        val bufferInfo = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false

        while (!outputDone) {
            if (!inputDone) {
                val inputIndex = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                if (inputIndex >= 0) {
                    val inputBuffer = decoder.getInputBuffer(inputIndex)
                    if (inputBuffer != null) {
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
            }

            val outputIndex = decoder.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
            when {
                outputIndex >= 0 -> {
                    val outBuffer = decoder.getOutputBuffer(outputIndex)
                    if (outBuffer != null && bufferInfo.size > 0) {
                        val chunk = ByteArray(bufferInfo.size)
                        outBuffer.position(bufferInfo.offset)
                        outBuffer.get(chunk)
                        output.write(chunk)
                    }
                    decoder.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val outFormat = decoder.outputFormat
                    if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }
        }

        return DecodedPcm(output.toByteArray(), sampleRate, channelCount)
    } finally {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor.release() }
        runCatching { afd.close() }
    }
}

/**
 * Streams a [DecodedPcm] buffer through [AudioTrack] in `MODE_STREAM` so loops wrap cleanly
 * at sample 0 without `MediaPlayer.setLooping(true)`'s seek gap.
 */
internal class GaplessLoopPlayer(
    pcm: DecodedPcm,
    attributes: AudioAttributes,
    initialVolume: Float,
    scope: CoroutineScope,
) {
    private val running = AtomicBoolean(true)
    private val paused = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val cursor = PcmLoopCursor(pcm.bytes, pcm.frameSize)
    private val chunkSize = CHUNK_FRAMES * pcm.frameSize
    private val audioTrack: AudioTrack
    private val writerJob: Job

    val isPaused: Boolean get() = paused.get()

    init {
        require(pcm.alignedLength > 0) { "Decoded PCM buffer has no complete frames." }
        val channelMask = if (pcm.channelCount == 1) {
            AudioFormat.CHANNEL_OUT_MONO
        } else {
            AudioFormat.CHANNEL_OUT_STEREO
        }
        val minBuffer = AudioTrack.getMinBufferSize(pcm.sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        val bufferSize = maxOf(minBuffer * 4, chunkSize * 2)

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(pcm.sampleRate)
                    .setChannelMask(channelMask)
                    .build(),
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { audioTrack.release() }
            error("AudioTrack failed to initialize.")
        }

        audioTrack.setVolume(initialVolume)
        audioTrack.play()

        writerJob = scope.launch(Dispatchers.IO) {
            val chunk = ByteArray(chunkSize)
            try {
                while (running.get() && isActive) {
                    if (paused.get()) {
                        delay(PAUSE_POLL_MILLIS)
                        continue
                    }
                    val count = cursor.fillChunk(chunk)
                    if (count <= 0) break
                    val result = audioTrack.write(chunk, 0, count, AudioTrack.WRITE_BLOCKING)
                    if (result < 0) break
                }
            } finally {
                runCatching { audioTrack.stop() }
                if (released.compareAndSet(false, true)) runCatching { audioTrack.release() }
            }
        }
        writerJob.invokeOnCompletion {
            if (released.compareAndSet(false, true)) runCatching { audioTrack.release() }
        }
    }

    fun setVolume(volume: Float) {
        if (!running.get()) return
        runCatching { audioTrack.setVolume(volume) }
    }

    fun pause() {
        if (!running.get()) return
        paused.set(true)
        runCatching { audioTrack.pause() }
    }

    fun resume() {
        if (!running.get()) return
        paused.set(false)
        runCatching { audioTrack.play() }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        paused.set(false)
        runCatching {
            audioTrack.pause()
            audioTrack.flush()
            audioTrack.stop()
        }
        writerJob.cancel()
    }

    private companion object {
        const val CHUNK_FRAMES = 4096
        const val PAUSE_POLL_MILLIS = 20L
    }
}

private const val CODEC_TIMEOUT_US = 10_000L
private const val INITIAL_PCM_BUFFER_BYTES = 1024 * 1024
