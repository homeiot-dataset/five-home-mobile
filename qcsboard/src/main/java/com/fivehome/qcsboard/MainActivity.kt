package com.fivehome.qcsboard

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.sqrt

class MainActivity : Activity() {
    companion object {
        private const val REQUEST_RECORD_AUDIO = 1001
        private const val SAMPLE_RATE = 44100
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val RECORD_SECONDS = 5
        private const val CHUNK_SAMPLES = 960
        private const val TIMEOUT_MS = 8000L
    }

    private lateinit var statusText: TextView
    private lateinit var recordButton: Button
    private lateinit var sttButton: Button
    private lateinit var vadButton: Button
    private lateinit var vadSttButton: Button
    private lateinit var helperButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 72, 48, 48)
        }

        statusText = TextView(this).apply {
            textSize = 18f
            text = "QCS6490 USB 마이크 48kHz 녹음 테스트\n준비됨"
        }

        recordButton = Button(this).apply {
            text = "5초 녹음 시작"
            setOnClickListener { startRecordingTest() }
        }

        sttButton = Button(this).apply {
            text = "보드 SenseVoice STT 실행"
            setOnClickListener { runBoardStt() }
        }

        vadButton = Button(this).apply {
            text = "보드 SILERO VAD 검사"
            setOnClickListener { runBoardVad() }
        }

        root.addView(statusText)
        root.addView(recordButton)
        root.addView(sttButton)
        root.addView(vadButton)
        vadSttButton = Button(this).apply {
            text = "보드 VAD → STT 통합 테스트"
            setOnClickListener { runVadStt() }
        }
        root.addView(vadSttButton)
        helperButton = Button(this).apply {
            text = "마이크 녹음 → VAD → STT (보조 프로그램)"
            setOnClickListener { runHelperRecording() }
        }
        root.addView(helperButton)
        setContentView(root)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_RECORD_AUDIO
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_RECORD_AUDIO) {
            statusText.text = if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                "마이크 권한 허용됨\n5초 녹음 시작을 눌러주세요."
            } else {
                "마이크 권한이 필요합니다."
            }
        }
    }

    private fun startRecordingTest() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_RECORD_AUDIO
            )
            return
        }

        val manager = getSystemService(AudioManager::class.java)
        val usb = manager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        }
        if (usb == null) {
            statusText.text = "USB 입력 장치를 찾을 수 없습니다."
            return
        }

        recordButton.isEnabled = false
        statusText.text = "USB 마이크: ${usb.productName}\n48kHz 녹음 중..."

        thread {
            val minBufferBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT
            )

            if (minBufferBytes <= 0) {
                runOnUiThread {
                    statusText.text = "AudioRecord 최소 버퍼 크기 확인 실패: $minBufferBytes"
                    recordButton.isEnabled = true
                }
                return@thread
            }

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                minBufferBytes * 2
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                runOnUiThread {
                    statusText.text = "AudioRecord 초기화 실패"
                    recordButton.isEnabled = true
                }
                return@thread
            }

            val routed = recorder.setPreferredDevice(usb)
            val targetSamples = SAMPLE_RATE * RECORD_SECONDS
            val samples = ShortArray(targetSamples)
            val chunk = ShortArray(CHUNK_SAMPLES)
            var offset = 0
            var emptyReads = 0

            try {
                recorder.startRecording()
                val deadline = System.currentTimeMillis() + TIMEOUT_MS

                while (offset < targetSamples && System.currentTimeMillis() < deadline) {
                    val read = recorder.read(
                        chunk,
                        0,
                        minOf(CHUNK_SAMPLES, targetSamples - offset),
                        AudioRecord.READ_NON_BLOCKING
                    )

                    if (read > 0) {
                        chunk.copyInto(samples, offset, 0, read)
                        offset += read
                    } else if (read == 0) {
                        emptyReads++
                        Thread.sleep(5)
                    } else {
                        throw IllegalStateException("AudioRecord.read 실패: $read")
                    }
                }
            } catch (e: Exception) {
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                recorder.release()

                runOnUiThread {
                    statusText.text = "녹음 실패\n${e.message}"
                    recordButton.isEnabled = true
                }
                return@thread
            }

            recorder.stop()
            recorder.release()

            val wavFile = File(getExternalFilesDir(null), "qcs_mic_48k.wav")
            writeWavFile(wavFile, samples, offset, SAMPLE_RATE)

            var peak = 0
            var squareSum = 0.0
            for (i in 0 until offset) {
                val value = kotlin.math.abs(samples[i].toInt())
                if (value > peak) peak = value
                squareSum += samples[i].toDouble() * samples[i].toDouble()
            }
            val rms = if (offset > 0) sqrt(squareSum / offset) else 0.0
            val seconds = offset.toDouble() / SAMPLE_RATE

            runOnUiThread {
                statusText.text = buildString {
                    appendLine(if (offset == targetSamples) "녹음 완료" else "시간 초과: 부분 녹음")
                    appendLine("USB 장치: ${usb.productName}")
                    appendLine("USB 선택: $routed")
                    appendLine("빈 읽기 횟수: $emptyReads")
                    appendLine("샘플레이트: ${SAMPLE_RATE}Hz")
                    appendLine("채널: Mono")
                    appendLine("PCM: 16bit")
                    appendLine("읽은 샘플: $offset")
                    appendLine("길이: %.3f초".format(seconds))
                    appendLine("Peak: $peak")
                    appendLine("RMS: %.2f".format(rms))
                    appendLine("파일: ${wavFile.absolutePath}")
                }
                recordButton.isEnabled = true
            }
        }
    }

    private fun runHelperRecording() {
        val directory = File(getExternalFilesDir(null), "stt")
        directory.mkdirs()
        val request = File(directory, "record.request")
        val done = File(directory, "record.done")
        val error = File(directory, "record.error")
        val busy = File(directory, "record.busy")

        recordButton.isEnabled = false
        sttButton.isEnabled = false
        vadButton.isEnabled = false
        vadSttButton.isEnabled = false
        helperButton.isEnabled = false
        statusText.text = "USB 녹음 요청 중...\n5초 동안 마이크에 말해주세요."

        thread {
            val result = try {
                done.delete()
                error.delete()
                busy.delete()
                request.writeText("record\n")
                val deadline = System.currentTimeMillis() + 20000L
                while (!done.exists() && !error.exists() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(200L)
                }
                when {
                    error.exists() -> "녹음 보조 프로그램 오류: ${error.readText()}"
                    done.exists() -> {
                        val message = BoardSenseVoice.recognizeVadSegments(directory)
                        "실제 녹음 완료\n$message"
                    }
                    else -> "녹음 요청 시간 초과. 빌드 작업 창에서 root 보조 프로그램 실행 여부를 확인해줘."
                }
            } catch (error: Throwable) {
                "녹음 → STT 실패: ${error.javaClass.simpleName}\n${error.message}"
            } finally {
                request.delete()
            }
            runOnUiThread {
                statusText.text = result
                recordButton.isEnabled = true
                sttButton.isEnabled = true
                vadButton.isEnabled = true
                vadSttButton.isEnabled = true
                helperButton.isEnabled = true
            }
        }
    }

    private fun runVadStt() {
        recordButton.isEnabled = false
        sttButton.isEnabled = false
        vadButton.isEnabled = false
        vadSttButton.isEnabled = false
        statusText.text = "QCS 보드에서 VAD → STT 통합 실행 중..."

        thread {
            val message = try {
                BoardSenseVoice.recognizeVadSegments(File(getExternalFilesDir(null), "stt"))
            } catch (error: Throwable) {
                "VAD → STT 실행 실패: ${error.javaClass.simpleName}\n${error.message}"
            }
            runOnUiThread {
                statusText.text = message
                recordButton.isEnabled = true
                sttButton.isEnabled = true
                vadButton.isEnabled = true
                vadSttButton.isEnabled = true
            }
        }
    }

    private fun runBoardVad() {
        recordButton.isEnabled = false
        sttButton.isEnabled = false
        vadButton.isEnabled = false
        statusText.text = "QCS 보드에서 Silero VAD 검사 중..."

        thread {
            val message = try {
                val directory = File(getExternalFilesDir(null), "stt")
                BoardSenseVoice.detectSpeech(directory)
            } catch (error: Throwable) {
                "VAD 검사 실패: ${error.javaClass.simpleName}\n${error.message}"
            }
            runOnUiThread {
                statusText.text = message
                recordButton.isEnabled = true
                sttButton.isEnabled = true
                vadButton.isEnabled = true
            }
        }
    }

    private fun runBoardStt() {
        recordButton.isEnabled = false
        sttButton.isEnabled = false
        statusText.text = "QCS 보드에서 SenseVoice 실행 중...\n녹음한 WAV 파일을 분석합니다."

        thread {
            val message = try {
                val directory = File(getExternalFilesDir(null), "stt")
                BoardSenseVoice.recognize(directory)
            } catch (error: Throwable) {
                "보드 STT 실행 실패: ${error.javaClass.simpleName}\n${error.message}"
            }
            runOnUiThread {
                statusText.text = message
                recordButton.isEnabled = true
                sttButton.isEnabled = true
            }
        }
    }

    private fun writeWavFile(file: File, samples: ShortArray, sampleCount: Int, sampleRate: Int) {
        val dataSize = sampleCount * 2
        val byteRate = sampleRate * 2

        FileOutputStream(file).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)
            header.putShort(1)
            header.putInt(sampleRate)
            header.putInt(byteRate)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataSize)
            out.write(header.array())

            val pcm = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until sampleCount) {
                pcm.putShort(samples[i])
            }
            out.write(pcm.array())
        }
    }
}
