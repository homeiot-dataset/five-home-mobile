package com.fivehome.qcsboard

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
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
    private var modelDirectory: File? = null
    private var voiceWorker: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(createScreen())
        window.statusBarColor = BACKGROUND
        showStatus("대기 중", "‘말하기’를 누르고 녹음 안내가 뜨면 말씀해 주세요.")

        val directory = getExternalFilesDir(null)?.let { File(it, "stt") }
        if (directory == null || (!directory.isDirectory && !directory.mkdirs())) {
            showStatus("준비 실패", "음성 인식 폴더를 열 수 없어요.")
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
        if (voiceWorker != null || isFinishing || isDestroyed) return
        speakButton.isEnabled = false
        speakButton.text = "처리 중…"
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
                updateScreen {
                    if (transcript.isEmpty()) {
                        showFailure("음성 인식 실패", "음성을 인식하지 못했어요. 다시 말해 주세요.")
                    } else {
                        recognizedText.text = transcript
                        showStatus("음성 인식 완료", "다시 녹음하려면 ‘말하기’를 눌러 주세요.")
                    }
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
                    speakButton.text = "말하기"
                    speakButton.isEnabled = true
                }
            }
        }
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
        super.onDestroy()
    }
}
