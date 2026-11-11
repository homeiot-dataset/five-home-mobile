package com.fivehome.qcsboard

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.sqrt

class MainActivity : Activity() {
    companion object {
        private const val REQUEST_RECORD_AUDIO = 1001
    }

    private lateinit var statusText: TextView
    private lateinit var recordButton: Button
    private lateinit var sttButton: Button
    private lateinit var vadButton: Button
    private lateinit var vadSttButton: Button
    private lateinit var helperButton: Button
    private lateinit var backendPanel: BoardBackendPanel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 72, 48, 48)
        }

        statusText = TextView(this).apply {
            textSize = 18f
            text = "QCS6490 USB 마이크 녹음 테스트\n준비됨"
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
        backendPanel = BoardBackendPanel(this, root)
        setContentView(ScrollView(this).apply { addView(root) })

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

        setAudioButtonsEnabled(false)
        statusText.text = "USB 마이크 확인 중…"

        thread {
            val message = try {
                val recording = BoardAudioRecorder.recordUsbMic(this) {
                    runOnUiThread { statusText.text = "USB 마이크 녹음 중…" }
                }
                val directory = checkNotNull(getExternalFilesDir(null)) { "녹음 파일을 저장할 수 없습니다." }
                val wavFile = File(directory, "qcs_mic_${recording.sampleRate / 1_000}k.wav")
                BoardAudioRecorder.writeWav(wavFile, recording)

                val peak = recording.samples.maxOf { kotlin.math.abs(it.toInt()) }
                val squareSum = recording.samples.sumOf { it.toDouble() * it }
                val rms = sqrt(squareSum / recording.samples.size)
                val seconds = recording.samples.size.toDouble() / recording.sampleRate
                buildString {
                    appendLine("녹음 완료")
                    appendLine("USB 장치: ${recording.deviceName}")
                    appendLine("빈 읽기 횟수: ${recording.emptyReads}")
                    appendLine("샘플레이트: ${recording.sampleRate}Hz")
                    appendLine("채널: Mono / PCM: 16bit")
                    appendLine("읽은 샘플: ${recording.samples.size}")
                    appendLine("길이: %.3f초".format(seconds))
                    appendLine("Peak: $peak")
                    appendLine("RMS: %.2f".format(rms))
                    appendLine("파일: ${wavFile.absolutePath}")
                }
            } catch (error: Exception) {
                "녹음 실패\n${error.message}"
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    statusText.text = message
                    setAudioButtonsEnabled(true)
                }
            }
        }
    }

    private fun runHelperRecording() {
        backendPanel.setRecognizedText("")
        val directory = File(getExternalFilesDir(null), "stt")
        directory.mkdirs()
        val request = File(directory, "record.request")
        val done = File(directory, "record.done")
        val error = File(directory, "record.error")
        val busy = File(directory, "record.busy")

        setAudioButtonsEnabled(false)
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
                        val message = BoardSenseVoice.recognizeVadSegments(directory, backendPanel::setRecognizedText)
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
                setAudioButtonsEnabled(true)
            }
        }
    }

    private fun runVadStt() {
        backendPanel.setRecognizedText("")
        setAudioButtonsEnabled(false)
        statusText.text = "QCS 보드에서 VAD → STT 통합 실행 중..."

        thread {
            val message = try {
                BoardSenseVoice.recognizeVadSegments(File(getExternalFilesDir(null), "stt"), backendPanel::setRecognizedText)
            } catch (error: Throwable) {
                "VAD → STT 실행 실패: ${error.javaClass.simpleName}\n${error.message}"
            }
            runOnUiThread {
                statusText.text = message
                setAudioButtonsEnabled(true)
            }
        }
    }

    private fun runBoardVad() {
        setAudioButtonsEnabled(false)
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
                setAudioButtonsEnabled(true)
            }
        }
    }

    private fun runBoardStt() {
        backendPanel.setRecognizedText("")
        setAudioButtonsEnabled(false)
        statusText.text = "QCS 보드에서 SenseVoice 실행 중...\n녹음한 WAV 파일을 분석합니다."

        thread {
            val message = try {
                val directory = File(getExternalFilesDir(null), "stt")
                BoardSenseVoice.recognize(directory, backendPanel::setRecognizedText)
            } catch (error: Throwable) {
                "보드 STT 실행 실패: ${error.javaClass.simpleName}\n${error.message}"
            }
            runOnUiThread {
                statusText.text = message
                setAudioButtonsEnabled(true)
            }
        }
    }

    private fun setAudioButtonsEnabled(enabled: Boolean) {
        listOf(recordButton, sttButton, vadButton, vadSttButton, helperButton).forEach {
            it.isEnabled = enabled
        }
    }

    override fun onDestroy() {
        backendPanel.close()
        super.onDestroy()
    }
}

