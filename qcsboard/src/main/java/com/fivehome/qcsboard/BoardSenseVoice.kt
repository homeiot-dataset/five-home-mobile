package com.fivehome.qcsboard

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

object BoardSenseVoice {
    fun recognize(directory: File): String {
        val model = File(directory, "model.int8.onnx")
        val tokens = File(directory, "tokens.txt")
        val audio = File(directory, "test.wav")

        require(model.isFile && model.length() > 1_000_000L) {
            "SenseVoice 모델이 없습니다: ${model.absolutePath}"
        }
        require(tokens.isFile && tokens.length() > 0L) {
            "tokens.txt가 없습니다: ${tokens.absolutePath}"
        }
        require(audio.isFile && audio.length() > 44L) {
            "test.wav가 없습니다: ${audio.absolutePath}"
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
                return "인식 결과: ${result.text}\n언어: ${result.lang}\n음성: ${samples.size}샘플 / ${sampleRate}Hz"
            } finally {
                stream.release()
            }
        } finally {
            recognizer.release()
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

        require(format == 1 && channels == 1 && bits == 16 && sampleRate == 16000) {
            "16kHz/mono/PCM16 WAV만 지원합니다. format=$format channels=$channels bits=$bits rate=$sampleRate"
        }
        require(dataOffset >= 0 && dataBytes > 0 && dataBytes % 2 == 0) {
            "WAV 음성 데이터가 없습니다."
        }

        val samples = FloatArray(dataBytes / 2) { index ->
            buffer.getShort(dataOffset + index * 2) / 32768.0f
        }
        return sampleRate to samples
    }
}
