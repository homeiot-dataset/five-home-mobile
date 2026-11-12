package com.fivehome.qcsboard

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.roundToInt

class VoiceDemoActivity : Activity() {
    private companion object {
        const val REQUEST_RECORD_AUDIO = 1001
        val NAVY = 0xFF12365B.toInt()
        val TEAL = 0xFF00AAA5.toInt()
        val BACKGROUND = 0xFFF5FAFA.toInt()
        val MINT = 0xFFE0F5F1.toInt()
        val MUTED = 0xFF526D80.toInt()
        val DIVIDER = 0xFFE4EEEE.toInt()
    }

    private lateinit var statusText: TextView
    private lateinit var recognizedText: TextView
    private lateinit var guidanceText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var speakButton: Button
    private lateinit var backendStatus: TextView
    private lateinit var speechStatus: TextView
    private lateinit var backendSettings: Button
    private lateinit var voiceTestMode: CheckBox
    private var modelDirectory: File? = null
    private var voiceWorker: Thread? = null
    private lateinit var backend: BoardBackendClient
    private var speech: BoardSpeechOutput? = null
    private val commandModel: CommandModel? by lazy { createCommandModel() }
    private val backendPreferences by lazy { getSharedPreferences("backend", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(createScreen())
        window.statusBarColor = BACKGROUND
        showStatus("대기 중", "‘말하기’를 누르고 녹음 안내가 뜨면 말씀해 주세요.")
        backend = BoardBackendClient(
            onConnection = { _, message ->
                backendStatus.text = message
                updateControls()
            },
            onResult = { _, success, message, errorCode ->
                val status = when {
                    success -> "적용 완료"
                    errorCode == "NEED_CONFIRMATION" -> "확인 필요"
                    errorCode == "PARTIAL_APPLY" -> "일부 적용"
                    errorCode == "TIMEOUT" || errorCode == "WEB_DISCONNECTED" ||
                        errorCode == "CONNECTION_LOST" -> "적용 여부 미확인"
                    else -> "적용 실패"
                }
                showStatus(status, message)
                speech?.speak(message)
                updateControls()
            }
        )
        speech = BoardSpeechOutput(this) { status ->
            speechStatus.text = status
        }
        backendPreferences.getString("url", null)?.takeIf { it.isNotBlank() }?.let { saved ->
            try {
                backend.connect(saved)
            } catch (error: Exception) {
                backendStatus.text = "백엔드 설정에서 주소를 확인해 주세요."
            }
        }

        val directory = getExternalFilesDir(null)?.let { File(it, "stt") }
        if (directory == null || (!directory.isDirectory && !directory.mkdirs())) {
            showStatus("준비 실패", "음성 인식 폴더를 열 수 없어요.")
            updateControls()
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
        updateControls()
    }

    private fun createScreen(): ScrollView {
        val config = resources.configuration
        val compact = config.screenHeightDp < 600
        val portraitSize = if (compact) 148 else 208
        val contentWidth = (config.screenWidthDp - 40).coerceIn(1, 560)
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        screen.addView(label("⌂  FIVE HOME", 25f, bold = true), row(0))
        screen.addView(label("음성 스마트홈 · QCS 보드", 14f, color = MUTED), row(6))

        val portrait = FrameLayout(this).apply {
            background = rounded(MINT, portraitSize / 2)
            val robot = ImageView(this@VoiceDemoActivity).apply {
                setImageResource(R.drawable.five_home_robot)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "스마트홈 안내 로봇"
            }
            val imageSize = dp(portraitSize - 24)
            addView(robot, FrameLayout.LayoutParams(imageSize, imageSize, Gravity.CENTER))
        }
        screen.addView(portrait, row(16, dp(portraitSize), dp(portraitSize)))

        progress = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(TEAL)
            visibility = View.GONE
        }
        statusText = label("", 24f, bold = true).apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(progress, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) })
            addView(statusText, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        screen.addView(statusRow, row(14))

        recognizedText = label("아직 인식된 문장이 없어요.", 20f).apply {
            setTextIsSelectable(true)
        }
        guidanceText = label("", 16f)
        val resultCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.WHITE, 22)
            setPadding(dp(20), dp(16), dp(20), dp(16))
            addView(label("들은 말", 15f, bold = true, color = 0xFF527C9E.toInt()), row(0))
            addView(recognizedText, row(6))
            addView(View(this@VoiceDemoActivity).apply { setBackgroundColor(DIVIDER) }, row(12, height = dp(1)))
            addView(label("안내", 15f, bold = true, color = 0xFF00756F.toInt()), row(10))
            addView(guidanceText, row(6))
        }
        screen.addView(resultCard, row(16, dp(minOf(contentWidth, 520))))

        speakButton = Button(this).apply {
            text = "말하기"
            textSize = 20f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(NAVY)
            setPadding(dp(16), 0, dp(16), 0)
            backgroundTintList = null
            val buttonFill = StateListDrawable().apply {
                addState(intArrayOf(-android.R.attr.state_enabled), rounded(DIVIDER, 29))
                addState(intArrayOf(), rounded(TEAL, 29))
            }
            background = RippleDrawable(ColorStateList.valueOf(0x2812365B), buttonFill, null)
        }
        screen.addView(speakButton, row(16, dp(minOf(contentWidth, 360)), dp(58)))
        voiceTestMode = CheckBox(this).apply {
            text = "웹 제어 테스트 (규칙 기반)"
            setTextColor(NAVY)
        }
        screen.addView(voiceTestMode, row(4, WRAP_CONTENT))
        backendStatus = label("백엔드 연결 안 됨", 14f, color = MUTED).apply {
            gravity = Gravity.CENTER
        }
        speechStatus = label("TTS 초기화 중", 14f, color = MUTED).apply {
            gravity = Gravity.CENTER
        }
        backendSettings = Button(this).apply {
            text = "백엔드 설정"
            setOnClickListener { showBackendSettings() }
        }
        screen.addView(backendStatus, row(12))
        screen.addView(speechStatus, row(6))
        screen.addView(backendSettings, row(6, dp(minOf(contentWidth, 240))))

        val frame = FrameLayout(this).apply {
            val padding = dp(if (compact) 12 else 20)
            setPadding(0, padding, 0, padding)
            addView(screen, FrameLayout.LayoutParams(dp(contentWidth), WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        return ScrollView(this).apply {
            setBackgroundColor(BACKGROUND)
            isFillViewport = true
            addView(frame)
        }
    }

    private fun showBackendSettings() {
        val input = EditText(this).apply {
            hint = "ws://백엔드PC주소:8765/board"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setText(backendPreferences.getString("url", ""))
        }
        val content = FrameLayout(this).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            addView(input, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("백엔드 설정")
            .setView(content)
            .setNegativeButton("취소", null)
            .setPositiveButton("연결", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val address = backend.connect(input.text.toString())
                    backendPreferences.edit().putString("url", address).apply()
                    dialog.dismiss()
                } catch (error: Exception) {
                    input.error = "백엔드 주소를 확인해 주세요. ${error.message.orEmpty()}"
                }
            }
        }
        dialog.show()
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
            showStatus("마이크 권한 필요", "말하기를 사용하려면 마이크 권한을 허용해 주세요.")
        }
    }

    private fun captureVoice(directory: File) {
        if (isBusy() || isFinishing || isDestroyed) return
        val useVoiceTestMode = voiceTestMode.isChecked
        speech?.stop()
        showStatus("마이크 확인 중", "보드에 연결된 USB 마이크를 확인하고 있어요.", busy = true)
        recognizedText.text = "인식 결과를 기다리고 있어요."

        voiceWorker = thread(name = "qcs-voice-demo") {
            try {
                val recording = BoardAudioRecorder.recordUsbMic(this) {
                    updateScreen { showStatus("녹음 중", "지금부터 5초 동안 말씀해 주세요.", busy = true) }
                }
                val audio = File.createTempFile("qcs-voice-", ".wav", cacheDir)
                var transcript = ""
                try {
                    BoardAudioRecorder.writeWav(audio, recording)
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    updateScreen { showStatus("음성 인식 중", "녹음한 음성을 문장으로 바꾸고 있어요.", busy = true) }
                    BoardSenseVoice.recognizeVadSegments(directory, audio) { transcript = it.trim() }
                } finally {
                    audio.delete()
                }
                if (transcript.isEmpty()) {
                    updateScreen {
                        showFailure("음성 인식 실패", "음성을 인식하지 못했어요. 다시 말해 주세요.")
                    }
                } else {
                    handleRecognizedText(transcript, useVoiceTestMode)
                }
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (error: SecurityException) {
                updateScreen { showFailure("마이크 권한 필요", "앱 권한과 보드 설정을 확인해 주세요.") }
            } catch (error: Exception) {
                updateScreen { showFailure("처리 실패", error.message ?: "녹음 또는 음성 인식에 실패했어요.") }
            } catch (error: LinkageError) {
                updateScreen { showFailure("처리 실패", "음성 인식 라이브러리를 불러오지 못했어요.") }
            } finally {
                updateScreen {
                    voiceWorker = null
                    updateControls()
                }
            }
        }
        updateControls()
    }

    private fun handleRecognizedText(text: String, useVoiceTestMode: Boolean) {
        val normalizedText = KoreanTextNormalizer.normalize(text)
        val requestId = UUID.randomUUID().toString()
        updateScreen {
            recognizedText.text = normalizedText.ifBlank { text }
            if (backend.connected) {
                try {
                    if (!backend.sendSttResult(text, normalizedText, requestId)) {
                        Log.w("FiveHomeVoiceDemo", "STT result was not queued")
                    }
                } catch (error: Exception) {
                    Log.w("FiveHomeVoiceDemo", "STT result could not be sent", error)
                }
            }
            showStatus("명령 해석 중", "인식 문장에서 제어 명령을 만들고 있어요.", busy = true)
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        try {
            val dsl = if (useVoiceTestMode) {
                VoiceTestCommands.toDsl(text)
            } else {
                commandModel?.let { model ->
                    check(normalizedText.isNotBlank()) { "전처리 후 모델에 전달할 문장이 없어요." }
                    model.infer(normalizedText).trim()
                }
            }
            if (dsl == null) {
                updateScreen {
                    showStatus("음성 인식 완료", "E7 모델 연결 전에는 ‘웹 제어 테스트’로 웹 적용을 시험할 수 있어요.")
                }
                return
            }
            check(dsl.isNotEmpty()) { "명령 모델이 빈 결과를 반환했어요." }
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            updateScreen { sendCommand(text, dsl, requestId) }
        } catch (error: InterruptedException) {
            throw error
        } catch (error: Exception) {
            updateScreen { showStatus("명령 해석 실패", error.message ?: "명령 모델을 확인해 주세요.") }
        } catch (error: LinkageError) {
            updateScreen { showStatus("명령 해석 실패", "명령 모델의 실행 라이브러리를 불러오지 못했어요.") }
        }
    }

    private fun sendCommand(text: String, dsl: String, requestId: String) {
        if (!backend.connected) {
            showStatus("백엔드 연결 필요", "백엔드 설정에서 서버에 연결한 뒤 다시 말해 주세요.")
            return
        }
        try {
            speech?.stop()
            backend.sendCommand(text, dsl, requestId)
            showStatus("적용 중", "웹 시뮬레이터의 적용 결과를 기다리고 있어요.", busy = true)
        } catch (error: Exception) {
            showStatus("명령 전송 실패", error.message ?: "백엔드 연결을 확인해 주세요.")
        } finally {
            updateControls()
        }
    }

    private fun isBusy() = voiceWorker != null || backend.pendingRequestId != null

    private fun updateControls() {
        val busy = isBusy()
        speakButton.text = if (busy) "처리 중…" else "말하기"
        speakButton.isEnabled = modelDirectory != null && !busy
        backendSettings.isEnabled = !busy
        voiceTestMode.isEnabled = !busy
    }

    private fun showStatus(status: String, guidance: String, busy: Boolean = false) {
        statusText.text = if (busy) "처리 중" else status
        guidanceText.text = if (busy) "$status · $guidance" else guidance
        progress.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun showFailure(status: String, guidance: String) {
        recognizedText.text = "표시할 인식 결과가 없어요."
        showStatus(status, guidance)
    }

    private fun updateScreen(update: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) update()
        }
    }

    private fun label(value: String, size: Float, bold: Boolean = false, color: Int = NAVY): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }

    private fun row(top: Int, width: Int = MATCH_PARENT, height: Int = WRAP_CONTENT) =
        LinearLayout.LayoutParams(width, height).apply { topMargin = dp(top) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    override fun onDestroy() {
        voiceWorker?.interrupt()
        backend.close()
        speech?.close()
        super.onDestroy()
    }
}
