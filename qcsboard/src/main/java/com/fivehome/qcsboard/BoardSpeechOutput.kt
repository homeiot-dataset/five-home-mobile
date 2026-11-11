package com.fivehome.qcsboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Main-thread API for the board's installed offline Korean TTS voice. */
internal class BoardSpeechOutput(context: Context, private val onStatus: (String) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var closed = false
    private var activeUtterance: String? = null
    private var sequence = 0L
    var isReady = false
        private set

    private val engine = TextToSpeech(context.applicationContext) { result ->
        handler.post {
            if (!closed) initialize(result)
        }
    }

    private fun initialize(result: Int) {
        if (result != TextToSpeech.SUCCESS) {
            onStatus("TTS 초기화 실패 · 보드에 음성 합성 엔진을 설치해 주세요.")
            return
        }
        val voice = engine.voices.orEmpty().firstOrNull {
            it.locale.language == Locale.KOREAN.language &&
                !it.isNetworkConnectionRequired &&
                it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
        }
        if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS) {
            onStatus("오프라인 한국어 음성 없음 · 보드 TTS 설정에서 음성을 설치해 주세요.")
            return
        }
        val listenerResult = engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) =
                reportProgress(utteranceId, "음성 안내 재생 중")

            override fun onDone(utteranceId: String) =
                reportProgress(utteranceId, "음성 안내 재생 완료", finished = true)

            @Deprecated("TTS engines may use the legacy error callback")
            override fun onError(utteranceId: String) =
                reportProgress(utteranceId, "음성 안내 재생 실패", finished = true)

            override fun onError(utteranceId: String, errorCode: Int) =
                reportProgress(utteranceId, "음성 안내 재생 실패 (오류 $errorCode)", finished = true)
        })
        if (listenerResult != TextToSpeech.SUCCESS) {
            onStatus("TTS 재생 상태를 확인할 수 없어요.")
            return
        }
        isReady = true
        onStatus("오프라인 한국어 TTS 준비됨")
    }

    fun speak(text: String) {
        if (!isReady || closed || text.isBlank()) return
        val id = "qcs-voice-${++sequence}"
        activeUtterance = id
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS) {
            onStatus("음성 안내 준비 중")
        } else {
            activeUtterance = null
            onStatus("음성 안내 요청 실패")
        }
    }

    private fun reportProgress(id: String, status: String, finished: Boolean = false) {
        handler.post {
            if (closed || id != activeUtterance) return@post
            if (finished) activeUtterance = null
            onStatus(status)
        }
    }

    fun stop() {
        if (closed || activeUtterance == null) return
        activeUtterance = null
        engine.stop()
        onStatus("오프라인 한국어 TTS 준비됨")
    }

    fun close() {
        if (closed) return
        closed = true
        isReady = false
        activeUtterance = null
        engine.stop()
        engine.shutdown()
    }
}
