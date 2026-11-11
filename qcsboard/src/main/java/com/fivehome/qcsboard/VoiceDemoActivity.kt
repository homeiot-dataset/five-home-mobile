package com.fivehome.qcsboard

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.roundToInt

class VoiceDemoActivity : Activity() {
    private companion object {
        const val REQUEST_RECORD_AUDIO = 1001
    }

    private lateinit var statusText: TextView
    private lateinit var recognizedText: TextView
    private lateinit var speakButton: Button
    private var modelDirectory: File? = null
    private var voiceWorker: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(32), dp(32), dp(32))
            setBackgroundColor(Color.rgb(246, 249, 251))
        }
        screen.addView(label("FIVE HOME", 32f, bold = true))
        screen.addView(label("말하기를 누르고 5초 동안 마이크에 말해 주세요.", 18f), row(8))
        speakButton = Button(this).apply {
            text = "말하기"
            textSize = 20f
            minHeight = dp(56)
        }
        screen.addView(speakButton, row(24))

        statusText = label("준비됨", 18f, bold = true)
        screen.addView(statusText, row(16))
        screen.addView(label("들은 말", 18f, bold = true), row(28))
        recognizedText = label("아직 인식된 문장이 없어요.", 26f).apply {
            setBackgroundColor(Color.WHITE)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setTextIsSelectable(true)
        }
        screen.addView(recognizedText, row(8))
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(screen)
        })

        val directory = getExternalFilesDir(null)?.let { File(it, "stt") }
        if (directory == null || (!directory.isDirectory && !directory.mkdirs())) {
            statusText.text = "음성 인식 폴더를 열 수 없어요."
            speakButton.isEnabled = false
            return
        }
        modelDirectory = directory
        speakButton.setOnClickListener {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                captureVoice(directory)
            } else {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_RECORD_AUDIO)
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_RECORD_AUDIO) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            modelDirectory?.let(::captureVoice)
        } else {
            statusText.text = "말하기를 사용하려면 마이크 권한을 허용해 주세요."
        }
    }

    private fun captureVoice(directory: File) {
        if (voiceWorker != null || isFinishing || isDestroyed) return
        speakButton.isEnabled = false
        statusText.text = "USB 마이크 확인 중…"
        recognizedText.text = ""

        voiceWorker = thread(name = "qcs-voice-demo") {
            try {
                val recording = BoardAudioRecorder.recordUsbMic(this) {
                    updateScreen { statusText.text = "녹음 중… 말씀해 주세요." }
                }
                val audio = File.createTempFile("qcs-voice-", ".wav", cacheDir)
                var transcript = ""
                try {
                    BoardAudioRecorder.writeWav(audio, recording)
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    updateScreen { statusText.text = "음성 인식 중…" }
                    BoardSenseVoice.recognizeVadSegments(directory, audio) { transcript = it.trim() }
                } finally {
                    audio.delete()
                }
                updateScreen {
                    if (transcript.isEmpty()) {
                        statusText.text = "음성을 인식하지 못했어요. 다시 말해 주세요."
                    } else {
                        recognizedText.text = transcript
                        statusText.text = "음성 인식 완료"
                    }
                }
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (error: SecurityException) {
                updateScreen { statusText.text = "마이크 접근이 거부됐어요. 앱 권한과 보드 설정을 확인해 주세요." }
            } catch (error: Exception) {
                updateScreen { statusText.text = error.message ?: "녹음 또는 음성 인식에 실패했어요." }
            } catch (error: LinkageError) {
                updateScreen { statusText.text = "음성 인식 라이브러리를 불러오지 못했어요." }
            } finally {
                updateScreen {
                    voiceWorker = null
                    speakButton.isEnabled = true
                }
            }
        }
    }

    private fun updateScreen(update: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) update()
        }
    }

    private fun label(value: String, size: Float, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(Color.rgb(22, 51, 77))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun row(top: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        topMargin = dp(top)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    override fun onDestroy() {
        voiceWorker?.interrupt()
        super.onDestroy()
    }
}
