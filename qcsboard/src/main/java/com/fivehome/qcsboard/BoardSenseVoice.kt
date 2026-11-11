package com.fivehome.qcsboard

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object BoardSenseVoice {
    fun recognize(directory: File, onRecognized: (String) -> Unit = {}): String {
        val model = File(directory, "model.int8.onnx")
        val tokens = File(directory, "tokens.txt")
        val audio48 = File(directory, "test48k.wav")
        val audio = if (audio48.isFile) audio48 else File(directory, "test.wav")

        require(model.isFile && model.length() > 1_000_000L) {
            "SenseVoice 모델이 없습니다: ${model.absolutePath}"
        }
        require(tokens.isFile && tokens.length() > 0L) {
            "tokens.txt가 없습니다: ${tokens.absolutePath}"
        }
        require(audio.isFile && audio.length() > 44L) {
            "음성 WAV 파일이 없습니다: ${audio.absolutePath}"
        }

        val (sampleRate, samples) = readWav(audio)
        val config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = model.absolutePath,
                    language = "ko",
                    useInverseTextNormalization = true
                ),
                tokens = tokens.absolutePath,
                numThreads = 2
            )
        )

        val recognizer = OfflineRecognizer(config = config)
        try {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, sampleRate)
                recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                onRecognized(result.text)
                return "인식 결과: ${result.text}\n언어: ${result.lang}\n입력 파일: ${audio.name}\n음성: ${samples.size}샘플 / ${sampleRate}Hz"
            } finally {
                stream.release()
            }
        } finally {
            recognizer.release()
        }
    }

    fun detectSpeech(directory: File): String {
        val audio = testAudioFile(directory)
        val (sampleRate, samples) = readWav(audio)
        val segments = findSpeechSegments(directory, sampleRate, samples)

        return buildString {
            appendLine("Silero VAD 검사 완료")
            appendLine("파일: ${audio.name}")
            appendLine("입력: ${samples.size}샘플 / ${sampleRate}Hz")
            appendLine("음성 구간: ${segments.size}개")
            appendLine("총 음성 길이: %.2f초".format(segments.sumOf { it.second.size }.toDouble() / sampleRate))
            segments.forEachIndexed { index, segment ->
                val startSec = segment.first.toDouble() / sampleRate
                val endSec = (segment.first + segment.second.size).toDouble() / sampleRate
                appendLine("${index + 1}번 구간: %.2f ~ %.2f초".format(startSec, endSec))
            }
        }
    }

    fun recognizeVadSegments(directory: File, onRecognized: (String) -> Unit = {}): String =
        recognizeVadSegments(directory, testAudioFile(directory), onRecognized)

    fun recognizeVadSegments(
        directory: File,
        audio: File,
        onRecognized: (String) -> Unit = {}
    ): String {
        val model = File(directory, "model.int8.onnx")
        val tokens = File(directory, "tokens.txt")
        require(model.isFile && model.length() > 1_000_000L) { "SenseVoice 모델이 없습니다." }
        require(tokens.isFile && tokens.length() > 0L) { "SenseVoice 토큰 파일이 없습니다." }

        val (sampleRate, samples) = readWav(audio)
        val segments = findSpeechSegments(directory, sampleRate, samples)
        if (segments.isEmpty()) {
            onRecognized("")
            return "VAD → STT 완료\n음성 구간이 감지되지 않았습니다."
        }

        val recognizer = OfflineRecognizer(
            config = OfflineRecognizerConfig(
                modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = model.absolutePath,
                        language = "ko",
                        useInverseTextNormalization = true
                    ),
                    tokens = tokens.absolutePath,
                    numThreads = 2
                )
            )
        )

        try {
            val recognizedParts = mutableListOf<String>()
            val report = buildString {
                appendLine("QCS 보드 VAD → STT 완료")
                appendLine("파일: ${audio.name}")
                appendLine("감지된 음성 구간: ${segments.size}개")
                segments.forEachIndexed { index, (start, segmentSamples) ->
                    val stream = recognizer.createStream()
                    try {
                        stream.acceptWaveform(segmentSamples, sampleRate)
                        recognizer.decode(stream)
                        val result = recognizer.getResult(stream)
                        if (result.text.isNotBlank()) recognizedParts.add(result.text.trim())
                        val startSec = start.toDouble() / sampleRate
                        val endSec = (start + segmentSamples.size).toDouble() / sampleRate
                        appendLine("${index + 1}번 (%.2f~%.2f초): ".format(startSec, endSec) + result.text)
                    } finally {
                        stream.release()
                    }
                }
            }
            onRecognized(recognizedParts.joinToString(" "))
            return report
        } finally {
            recognizer.release()
        }
    }

    private fun testAudioFile(directory: File): File {
        val audio48 = File(directory, "test48k.wav")
        val audio = if (audio48.isFile) audio48 else File(directory, "test.wav")
        require(audio.isFile && audio.length() > 44L) {
            "테스트 음성 파일이 없습니다: ${audio.absolutePath}"
        }
        return audio
    }

    private fun findSpeechSegments(
        directory: File,
        sampleRate: Int,
        samples: FloatArray
    ): List<Pair<Int, FloatArray>> {
        val model = File(directory, "silero_vad.onnx")
        require(model.isFile && model.length() > 100_000L) {
            "Silero VAD 모델이 없습니다: ${model.absolutePath}"
        }
        val config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = model.absolutePath,
                threshold = 0.5f,
                minSilenceDuration = 0.4f,
                minSpeechDuration = 0.25f,
                windowSize = 512
            ),
            sampleRate = sampleRate,
            numThreads = 1,
            provider = "cpu"
        )

        val vad = Vad(config = config)
        try {
            val window = 512
            for (offset in samples.indices step window) {
                val end = minOf(offset + window, samples.size)
                val part = FloatArray(window)
                samples.copyInto(part, destinationOffset = 0, startIndex = offset, endIndex = end)
                vad.acceptWaveform(part)
            }
            vad.flush()

            val segments = mutableListOf<Pair<Int, FloatArray>>()
            while (!vad.empty()) {
                val segment = vad.front()
                segments.add(segment.start.toInt() to segment.samples.copyOf())
                vad.pop()
            }
            return segments
        } finally {
            vad.release()
        }
    }

    private fun readWav(file: File): Pair<Int, FloatArray> {
        val bytes = file.readBytes()
        require(bytes.size >= 44) { "WAV 파일이 너무 작습니다." }

        fun chunkName(offset: Int): String =
            String(bytes, offset, 4, Charsets.US_ASCII)

        require(chunkName(0) == "RIFF" && chunkName(8) == "WAVE") {
            "RIFF/WAVE 파일이 아닙니다."
        }

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var sampleRate = 0
        var channels = 0
        var format = 0
        var bits = 0
        var dataOffset = -1
        var dataBytes = 0
        var offset = 12

        while (offset + 8 <= bytes.size) {
            val name = chunkName(offset)
            val length = buffer.getInt(offset + 4)
            val start = offset + 8
            require(length >= 0 && length <= bytes.size - start) {
                "WAV chunk 길이가 올바르지 않습니다."
            }

            if (name == "fmt ") {
                require(length >= 16) { "WAV fmt 정보가 잘못되었습니다." }
                format = buffer.getShort(start).toInt() and 0xffff
                channels = buffer.getShort(start + 2).toInt() and 0xffff
                sampleRate = buffer.getInt(start + 4)
                bits = buffer.getShort(start + 14).toInt() and 0xffff
            }
            if (name == "data") {
                dataOffset = start
                dataBytes = length
                break
            }
            offset = start + length + (length % 2)
        }

        require(format == 1 && channels == 1 && bits == 16 && (sampleRate == 16000 || sampleRate == 48000)) {
            "16/48kHz mono PCM16 WAV만 지원합니다. format=$format channels=$channels bits=$bits rate=$sampleRate"
        }
        require(dataOffset >= 0 && dataBytes > 0 && dataBytes % 2 == 0) {
            "WAV 음성 데이터가 없습니다."
        }

        val samples = FloatArray(dataBytes / 2) { index ->
            buffer.getShort(dataOffset + index * 2) / 32768.0f
        }
        return 16000 to if (sampleRate == 48000) downsample48kTo16k(samples) else samples
    }

    // 48kHz -> 16kHz: anti-alias low-pass filter before 3:1 decimation.
    private fun downsample48kTo16k(input: FloatArray): FloatArray {
        val taps = 97
        val half = taps / 2
        val cutoff = 0.30
        val kernel = DoubleArray(taps) { i ->
            val n = i - half
            val sinc = if (n == 0) 1.0 else sin(PI * cutoff * n) / (PI * cutoff * n)
            val window = 0.42 - 0.5 * cos(2.0 * PI * i / (taps - 1)) +
                0.08 * cos(4.0 * PI * i / (taps - 1))
            cutoff * sinc * window
        }
        val sum = kernel.sum()
        for (i in kernel.indices) kernel[i] /= sum

        return FloatArray((input.size + 2) / 3) { outputIndex ->
            val center = outputIndex * 3
            var sample = 0.0
            for (tap in kernel.indices) {
                val pos = center + tap - half
                if (pos in input.indices) sample += input[pos] * kernel[tap]
            }
            sample.toFloat()
        }
    }
}

