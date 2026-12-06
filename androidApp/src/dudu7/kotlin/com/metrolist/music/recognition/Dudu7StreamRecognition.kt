package com.metrolist.music.recognition

import com.metrolist.shared.recognition.RecognitionAudio
import com.metrolist.shared.recognition.RecognitionResult
import com.metrolist.shared.recognition.ShazamRecognitionClient
import com.metrolist.shared.recognition.ShazamSignatureGenerator
import com.metrolist.music.radio.Dudu7RadioHttp
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.nio.ByteOrder

import android.content.Context
import android.media.AudioFormat
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/** Reuses the legacy silent PCM capture path for MP3/AAC and HLS, never the microphone. */
@OptIn(UnstableApi::class)
internal object Dudu7StreamRecognition {
    private suspend fun decode(
        context: Context,
        streamUrl: String,
        durationMs: Long,
        timeoutMs: Long,
    ): DecodedAudio =
        withContext(Dispatchers.Main.immediate) {
            val capture = PcmCaptureSink(durationMs)
            val tee = TeeAudioProcessor(capture)
            val renderersFactory =
                object : DefaultRenderersFactory(context.applicationContext) {
                    override fun buildAudioSink(
                        context: Context,
                        enableFloatOutput: Boolean,
                        enableAudioOutputPlaybackParams: Boolean,
                    ): AudioSink =
                        DefaultAudioSink.Builder(context)
                            .setEnableFloatOutput(false)
                            .setAudioProcessors(arrayOf<AudioProcessor>(tee))
                            .build()
                }
            val player = ExoPlayer.Builder(context.applicationContext, renderersFactory)
                .setMediaSourceFactory(DefaultMediaSourceFactory(context.applicationContext)
                    .setDataSourceFactory(Dudu7RadioHttp.factory()))
                .build()
            val listener =
                object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        capture.fail(error)
                    }
                }
            player.addListener(listener)
            player.volume = 0f
            player.setAudioAttributes(AudioAttributes.DEFAULT, false)
            player.trackSelectionParameters =
                player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .build()
            player.setMediaItem(
                MediaItem.Builder()
                    .setUri(streamUrl)
                    .apply { if (Dudu7RadioHttp.isHls(streamUrl)) setMimeType(MimeTypes.APPLICATION_M3U8) }
                    .build(),
            )
            try {
                player.prepare()
                player.playWhenReady = true
                withTimeout(timeoutMs) { capture.result.await() }
            } finally {
                player.removeListener(listener)
                player.stop()
                player.release()
            }
        }

    suspend fun recognize(context: Context, streamUrl: String): RecognitionResult {
        val pcm = decode(context, streamUrl, RecognitionAudio.RECORDING_DURATION_MS, 30_000L)
        return withContext(Dispatchers.Default) {
            require(pcm.pcmEncoding == AudioFormat.ENCODING_PCM_16BIT && pcm.sampleRate > 0 && pcm.channelCount > 0)
            val input = ByteBuffer.wrap(pcm.data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val frames = input.remaining() / pcm.channelCount
            val mono = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
            repeat(frames) {
                var sum = 0L
                repeat(pcm.channelCount) { sum += input.get().toLong() }
                mono.putShort((sum / pcm.channelCount).toShort())
            }
            val samples = RecognitionAudio.resample16BitMono(mono.array(), pcm.sampleRate, RecognitionAudio.FINGERPRINT_SAMPLE_RATE)
            require(samples.isNotEmpty())
            ShazamRecognitionClient.recognize(ShazamSignatureGenerator.fromI16(samples),
                (samples.size / 2) * 1000L / RecognitionAudio.FINGERPRINT_SAMPLE_RATE).getOrThrow()
        }
    }

    private data class DecodedAudio(val data: ByteArray, val channelCount: Int, val sampleRate: Int, val pcmEncoding: Int)

    private class PcmCaptureSink(private val durationMs: Long) : TeeAudioProcessor.AudioBufferSink {
        val result = CompletableDeferred<DecodedAudio>()
        private val output = ByteArrayOutputStream()
        private var sampleRate = 0
        private var channelCount = 0
        private var encoding = C.ENCODING_INVALID

        @Synchronized
        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            if (result.isCompleted) return
            this.sampleRate = sampleRateHz
            this.channelCount = channelCount
            this.encoding = encoding
            output.reset()
            if (encoding != C.ENCODING_PCM_16BIT) {
                fail(IllegalStateException("Unsupported HLS PCM format: $encoding"))
            }
        }

        @Synchronized
        override fun handleBuffer(buffer: ByteBuffer) {
            if (result.isCompleted || encoding != C.ENCODING_PCM_16BIT || sampleRate <= 0 || channelCount <= 0) return
            val copy = buffer.duplicate()
            val bytes = ByteArray(copy.remaining())
            copy.get(bytes)
            output.write(bytes)
            val required = (sampleRate.toLong() * channelCount * 2L * durationMs / 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if (output.size() >= required) {
                result.complete(
                    DecodedAudio(
                        data = output.toByteArray().copyOf(required),
                        channelCount = channelCount,
                        sampleRate = sampleRate,
                        pcmEncoding = AudioFormat.ENCODING_PCM_16BIT,
                    ),
                )
            }
        }

        fun fail(error: Throwable) {
            result.completeExceptionally(error)
        }
    }
}
