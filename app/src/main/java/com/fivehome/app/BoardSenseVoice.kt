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

    // VAD 는 말소리라고 판단하기까지 시간이 걸려 "블라인드", "밖에서", "햇빛"처럼 ㅂ·ㅎ 같은 약한 소리로
    // 시작하면 첫 음절을 잘라 먹는다(11-14 실테스트). 그래서 VAD 가 잡은 구간보다 앞쪽 소리를 조금 더 붙여
    // STT 에 넘긴다(pre-roll). 뒤쪽도 말끝이 잘리지 않게 약간 붙인다.
    private const val PRE_ROLL_SAMPLES = SAMPLE_RATE * 4 / 10   // 0.4초
    private const val POST_ROLL_SAMPLES = SAMPLE_RATE * 2 / 10  // 0.2초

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
            // VAD 에 넣은 소리를 그대로 모아 둔다. 구간의 start 는 이 배열 기준 샘플 위치다. (최대 수십 초, 수 MB)
            var recorded = FloatArray(SAMPLE_RATE * 4)
            var recordedSize = 0
            BoardAudioRecorder.recordUsbMic(
                context,
                onRecording = {
                    noSpeechDeadline = SystemClock.elapsedRealtime() + NO_SPEECH_TIMEOUT_MS
                    onRecording()
                },
                checkActive = checkActive,
                keepListening = { heardSpeech || SystemClock.elapsedRealtime() < noSpeechDeadline }
            ) { window ->
                if (recordedSize + window.size > recorded.size) {
                    recorded = recorded.copyOf(maxOf(recorded.size * 2, recordedSize + window.size))
                }
                window.copyInto(recorded, recordedSize)
                recordedSize += window.size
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
                        val segment = vad.front()
                        val start = segment.start.toInt()
                        val from = (start - PRE_ROLL_SAMPLES).coerceIn(0, recordedSize)
                        val to = (start + segment.samples.size + POST_ROLL_SAMPLES).coerceIn(from, recordedSize)
                        val audio = if (to > from) recorded.copyOfRange(from, to) else segment.samples
                        stream.acceptWaveform(audio, SAMPLE_RATE)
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
