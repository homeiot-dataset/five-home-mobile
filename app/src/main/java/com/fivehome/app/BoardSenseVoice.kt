package com.fivehome.app

import android.content.Context
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

internal object BoardSenseVoice {
    private const val SAMPLE_RATE = 16_000
    private const val NO_SPEECH_TIMEOUT_MS = 3_000L

    fun recognize(
        context: Context,
        directory: File,
        onRecording: () -> Unit,
        onProcessing: () -> Unit,
        checkActive: () -> Unit
    ): String {
        val model = File(directory, "model.int8.onnx")
        val tokens = File(directory, "tokens.txt")
        val vadModel = File(directory, "silero_vad.onnx")
        require(model.isFile && model.length() > 1_000_000L) { "SenseVoice 모델이 없어요." }
        require(tokens.isFile && tokens.length() > 0L) { "SenseVoice 토큰 파일이 없어요." }
        require(vadModel.isFile && vadModel.length() > 100_000L) { "Silero VAD 모델이 없어요." }

        val vad = Vad(config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = vadModel.absolutePath,
                minSilenceDuration = 0.8f,
                minSpeechDuration = 0.25f,
                windowSize = 512,
                maxSpeechDuration = 8f
            ),
            sampleRate = SAMPLE_RATE,
            numThreads = 1,
            provider = "cpu"
        ))
        try {
            var heardSpeech = false
            var noSpeechDeadline = 0L
            BoardAudioRecorder.recordUsbMic(
                context,
                onRecording = {
                    noSpeechDeadline = SystemClock.elapsedRealtime() + NO_SPEECH_TIMEOUT_MS
                    onRecording()
                },
                checkActive = checkActive,
                keepListening = { heardSpeech || SystemClock.elapsedRealtime() < noSpeechDeadline }
            ) { window ->
                vad.acceptWaveform(window)
                val finished = !vad.empty()
                heardSpeech = heardSpeech || vad.isSpeechDetected() || finished
                !finished
            }
            checkActive()
            vad.flush()
            if (vad.empty()) return ""

            onProcessing()
            val recognizer = OfflineRecognizer(config = OfflineRecognizerConfig(
                modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = model.absolutePath,
                        language = "ko",
                        useInverseTextNormalization = true
                    ),
                    tokens = tokens.absolutePath,
                    numThreads = 2
                )
            ))
            try {
                val parts = mutableListOf<String>()
                while (!vad.empty()) {
                    checkActive()
                    val stream = recognizer.createStream()
                    try {
                        stream.acceptWaveform(vad.front().samples, SAMPLE_RATE)
                        recognizer.decode(stream)
                        val text = recognizer.getResult(stream).text.trim()
                        if (text.isNotBlank()) parts.add(text)
                    } finally {
                        stream.release()
                    }
                    vad.pop()
                }
                return parts.joinToString(" ")
            } finally {
                recognizer.release()
            }
        } finally {
            vad.release()
        }
    }
}
