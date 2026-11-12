package com.fivehome.qcsboard

import android.app.Activity
import android.content.Context
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Developer controls for transport testing and connecting the team's command model. */
class BoardBackendPanel(private val activity: Activity, parent: LinearLayout) {
    private val preferences = activity.getSharedPreferences("backend", Context.MODE_PRIVATE)
    private val connectionText = TextView(activity).apply { text = "백엔드: 연결 안 됨" }
    private val resultText = TextView(activity)
    private val address = EditText(activity).apply {
        hint = "ws://백엔드PC주소:8765/board"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setSingleLine(true)
        setText(preferences.getString("url", "") ?: "")
    }
    private val recognizedText = EditText(activity).apply {
        hint = "STT 인식 문장 (STT 실행 시 자동 반영)"
        minLines = 2
    }
    private val normalizedPreview = TextView(activity).apply {
        text = "LLM 입력용 변환: (음성 인식 전)"
    }
    private val dslText = EditText(activity).apply {
        hint = "명령 모델 출력(DSL)을 붙여넣으세요"
        minLines = 2
    }
    private val connectButton = Button(activity).apply { text = "백엔드 연결 / 변경" }
    private val testButton = Button(activity).apply { text = "연결 테스트: 에어컨 23도 (STT·모델 생략)" }
    private val sendButton = Button(activity).apply { text = "인식 문장 + 모델 DSL 전송" }
    private var closed = false

    val client = BoardBackendClient(
        onConnection = { _, message -> connectionText.text = message; updateButtons() },
        onResult = { _, success, message, _ ->
            resultText.text = "${if (success) "실행 완료" else "실행 실패 / 확인 필요"}\n$message"
            updateButtons()
        }
    )

    init {
        parent.addView(TextView(activity).apply {
            text = "백엔드 연동 테스트\nSTT 문장 → 명령 모델 → DSL → 백엔드 순서입니다."
            textSize = 18f
            setPadding(0, 32, 0, 8)
        })
        listOf(address, connectButton, connectionText, testButton, recognizedText, normalizedPreview,
            dslText, sendButton, resultText).forEach { parent.addView(it) }
        connectButton.setOnClickListener {
            try {
                val normalized = client.connect(address.text.toString())
                address.setText(normalized)
                preferences.edit().putString("url", normalized).apply()
            } catch (error: Exception) {
                connectionText.text = "주소를 확인하세요: ${error.message}"
            }
            updateButtons()
        }
        testButton.setOnClickListener {
            sendGeneratedCommand("[연결 테스트] 에어컨 23도로 해줘",
                "<five_1>(object=2, type=1, value=23)<five_end>")
        }
        sendButton.setOnClickListener {
            sendGeneratedCommand(recognizedText.text.toString(), dslText.text.toString())
        }
        updateButtons()
    }

    /** Call on the main thread after the command model returns its output. */
    fun sendGeneratedCommand(text: String, dsl: String) {
        if (closed) return
        try {
            val requestId = client.sendCommand(text, dsl)
            resultText.text = "서버 처리 결과 대기 중\n요청: $requestId"
        } catch (error: Exception) {
            resultText.text = "전송하지 못했습니다: ${error.message}"
        }
        updateButtons()
    }

    fun setRecognizedText(text: String) {
        activity.runOnUiThread {
            if (!closed) {
                val displayText = KoreanTextNormalizer.forDisplay(text)
                val normalizedText = KoreanTextNormalizer.normalize(text)
                recognizedText.setText(displayText)
                normalizedPreview.text = if (text.isBlank()) {
                    "LLM 입력용 변환: (인식 결과 없음)"
                } else {
                    "LLM 입력용 변환: $normalizedText"
                }
                // Never pair an earlier model output with a newly recognized sentence.
                dslText.setText("")
                if (displayText.isNotBlank()) {
                    resultText.text = if (!client.connected) {
                        "STT 인식 완료. 백엔드 미연결: 전송하지 않았습니다."
                    } else {
                        try {
                            if (client.sendSttResult(displayText, normalizedText)) {
                                "STT 문장 전송 요청 완료: $displayText"
                            } else {
                                "STT 전송 실패: 백엔드 연결을 확인하세요."
                            }
                        } catch (error: Exception) {
                            "STT 전송 실패: ${error.message}"
                        }
                    }
                }
            }
        }
    }

    private fun updateButtons() {
        val waiting = client.pendingRequestId != null
        connectButton.isEnabled = !waiting
        address.isEnabled = !waiting
        testButton.isEnabled = client.connected && !waiting
        sendButton.isEnabled = client.connected && !waiting
    }

    fun close() {
        closed = true
        client.close()
    }
}
