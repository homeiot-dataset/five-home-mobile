package com.fivehome.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.File
import java.util.concurrent.Executors

/** Main-thread entry points for Korean Supertonic 3 synthesis on the board. */
internal class BoardSpeechOutput(context: Context, private val onStatus: (String) -> Unit) {
    private companion object {
        const val TAG = "FiveHomeTTS"
        const val READY = "한국어 TTS 준비됨"
        const val CHANNEL = AudioFormat.CHANNEL_OUT_MONO
        const val PCM_ENCODING = AudioFormat.ENCODING_PCM_FLOAT
        const val AUDIO_POLL_MS = 10L
        const val PLAYBACK_GRACE_MS = 4_000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val modelDirectory = context.getExternalFilesDir(null)?.let { File(it, "tts") }

    // The executor owns the native model and playback. The main thread invalidates stale work.
    private var engine: OfflineTts? = null
    private var loadStatus = "TTS 준비 중"
    @Volatile private var generation = 0L
    @Volatile private var closed = false
    @Volatile var isReady = false
        private set

    init {
        postStatus(loadStatus)
        worker.execute { loadModel() }
    }

    private fun loadModel() {
        if (closed) return
        try {
            val dir = checkNotNull(modelDirectory) { "앱의 TTS 저장 경로를 열 수 없어요." }
            val model = OfflineTtsSupertonicModelConfig(
                durationPredictor = File(dir, "duration_predictor.int8.onnx").absolutePath,
                textEncoder = File(dir, "text_encoder.int8.onnx").absolutePath,
                vectorEstimator = File(dir, "vector_estimator.int8.onnx").absolutePath,
                vocoder = File(dir, "vocoder.int8.onnx").absolutePath,
                ttsJson = File(dir, "tts.json").absolutePath,
                unicodeIndexer = File(dir, "unicode_indexer.bin").absolutePath,
                voiceStyle = File(dir, "voice.bin").absolutePath,
            )
            val missing = listOf(
                model.durationPredictor, model.textEncoder, model.vectorEstimator, model.vocoder,
                model.ttsJson, model.unicodeIndexer, model.voiceStyle,
            ).map(::File).filterNot { it.isFile && it.length() > 0 }
            check(missing.isEmpty()) { "TTS 모델 없음: ${missing.joinToString { it.name }}" }

            val loaded = OfflineTts(config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(supertonic = model, numThreads = 4, provider = "cpu"),
            ))
            if (closed) {
                loaded.release()
                return
            }
            engine = loaded
            loadStatus = READY
            main.post {
                if (!closed) {
                    isReady = true
                    reportStatus(READY)
                }
            }
        } catch (error: Exception) {
            modelFailed(error)
        } catch (error: LinkageError) {
            modelFailed(error)
        }
    }

    private fun modelFailed(error: Throwable) {
        Log.e(TAG, "Supertonic 모델을 열 수 없어요.", error)
        loadStatus = "TTS 준비 실패 · ${error.message ?: "라이브러리를 확인해 주세요."}"
        postStatus(loadStatus)
    }

    fun speak(text: String) {
        if (closed || text.isBlank()) return
        val id = ++generation
        val requestedAt = SystemClock.elapsedRealtime()
        worker.execute {
            if (!isCurrent(id)) return@execute
            val tts = engine
            if (tts == null) {
                postStatus(loadStatus, id)
                return@execute
            }
            try {
                postStatus("음성 안내 합성 중", id)
                val config = GenerationConfig(
                    sid = 0, numSteps = 8, speed = 1.0f, extra = mapOf("lang" to "ko"),
                )
                val audio = tts.generateWithConfigAndCallback(
                    text = text, config = config,
                    callback = { if (isCurrent(id)) 1 else 0 },
                )
                if (isCurrent(id)) play(audio.samples, audio.sampleRate, id, requestedAt)
            } catch (error: Exception) {
                playbackFailed(id, error)
            } catch (error: LinkageError) {
                playbackFailed(id, error)
            }
        }
    }

    private fun play(samples: FloatArray, sampleRate: Int, id: Long, requestedAt: Long) {
        check(samples.isNotEmpty() && sampleRate > 0) { "생성된 음성이 비어 있어요." }
        val minBytes = AudioTrack.getMinBufferSize(sampleRate, CHANNEL, PCM_ENCODING)
        check(minBytes > 0) { "음성 출력 버퍼를 만들 수 없어요. ($minBytes)" }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(PCM_ENCODING)
                .setSampleRate(sampleRate)
                .setChannelMask(CHANNEL)
                .build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBytes)
            .build()
        try {
            check(track.state == AudioTrack.STATE_INITIALIZED) { "음성 출력을 시작할 수 없어요." }
            if (!isCurrent(id)) return
            track.play()

            val deadline = SystemClock.elapsedRealtime() +
                samples.size * 1_000L / sampleRate + PLAYBACK_GRACE_MS
            var written = 0
            while (written < samples.size && isCurrent(id)) {
                check(SystemClock.elapsedRealtime() < deadline) { "음성 출력 시간이 초과됐어요." }
                val count = track.write(samples, written, samples.size - written, AudioTrack.WRITE_NON_BLOCKING)
                check(count >= 0) { "음성 출력 오류 ($count)" }
                if (count > 0 && written == 0) {
                    Log.i(TAG, "첫 오디오 전송까지 ${SystemClock.elapsedRealtime() - requestedAt}ms")
                    postStatus("음성 안내 재생 중", id)
                }
                written += count
                if (count == 0) Thread.sleep(AUDIO_POLL_MS)
            }
            // A successful write queues samples. Wait until the final frame actually plays.
            while (isCurrent(id) && track.playbackHeadPosition < written) {
                check(SystemClock.elapsedRealtime() < deadline) { "음성 재생 시간이 초과됐어요." }
                Thread.sleep(AUDIO_POLL_MS)
            }
            if (isCurrent(id)) postStatus("음성 안내 재생 완료", id)
        } finally {
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                track.flush()
            } catch (error: IllegalStateException) {
                Log.w(TAG, "음성 출력을 정리하지 못했어요.", error)
            } finally {
                track.release()
            }
        }
    }

    private fun playbackFailed(id: Long, error: Throwable) {
        if (!isCurrent(id)) return
        Log.e(TAG, "음성 안내 재생 실패", error)
        postStatus("음성 안내 재생 실패 · ${error.message ?: "음성 출력을 확인해 주세요."}", id)
    }

    fun stop() {
        if (closed) return
        val id = ++generation
        if (isReady) postStatus(READY, id)
    }

    fun close() {
        if (closed) return
        closed = true
        isReady = false
        generation++
        worker.execute {
            engine?.release()
            engine = null
        }
        worker.shutdown()
    }

    private fun isCurrent(id: Long) = !closed && id == generation

    private fun postStatus(message: String, id: Long? = null) {
        main.post {
            if (closed || (id != null && !isCurrent(id))) return@post
            reportStatus(message)
        }
    }

    private fun reportStatus(message: String) {
        Log.i(TAG, message)
        onStatus(message)
    }
}
