package com.fivehome.qcsboard

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Main-thread API. Only send a command after the command model has returned its DSL. */
class BoardBackendClient(
    private val onConnection: (Boolean, String) -> Unit,
    private val onResult: (String, Boolean, String, String?) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()
    private var socket: WebSocket? = null
    private var generation = 0
    private var destroyed = false
    private var timeout: Runnable? = null
    var connected = false
        private set
    var pendingRequestId: String? = null
        private set

    fun connect(address: String): String {
        checkMainThread()
        check(!destroyed) { "종료된 연결입니다." }
        check(pendingRequestId == null) { "처리 결과를 기다리는 중입니다." }
        val normalized = normalizeUrl(address)
        generation++
        val currentGeneration = generation
        socket?.cancel()
        connected = false
        onConnection(false, "백엔드 연결 중")

        fun deliver(action: () -> Unit) {
            handler.post {
                if (!destroyed && generation == currentGeneration) action()
            }
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = deliver {
                connected = true
                onConnection(true, "백엔드 연결됨: $normalized")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val data = try { JSONObject(text) } catch (_: Exception) { return }
                if (data.optString("type") != "speak_result" ||
                    data.optString("schema_version") != "1.0") return
                val requestId = data.optString("request_id")
                val success = data.opt("success") as? Boolean ?: return
                val message = data.opt("message") as? String ?: return
                val errorCode = data.opt("error_code") as? String
                deliver {
                    if (requestId == pendingRequestId) finish(requestId, success, message, errorCode)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
                deliver { connectionLost("서버 연결이 종료됐습니다.") }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = deliver {
                connectionLost("서버 연결이 종료됐습니다.")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = deliver {
                connectionLost("연결 실패: ${t.message ?: "IP·Wi-Fi·서버 실행 상태를 확인하세요."}")
            }
        }
        socket = client.newWebSocket(Request.Builder().url(normalized).build(), listener)
        return normalized
    }

    /** Send the actual STT text without LLM or device control. */
    fun sendSttResult(
        recognizedText: String,
        normalizedText: String,
        requestId: String = UUID.randomUUID().toString()
    ): Boolean {
        checkMainThread()
        check(connected && !destroyed) { "먼저 백엔드에 연결하세요." }
        require(recognizedText.isNotBlank()) { "인식 문장이 비어 있습니다." }

        val request = JSONObject()
            .put("type", "stt_result")
            .put("schema_version", "1.0")
            .put("request_id", requestId)
            .put("recognized_text", recognizedText)
            .put("normalized_text", normalizedText)

        return socket?.send(request.toString()) == true
    }

    /** Does not invent a command from STT text, retry, or report execution before the web ACK. */
    fun sendCommand(
        recognizedText: String,
        dsl: String,
        requestId: String = UUID.randomUUID().toString()
    ): String {
        checkMainThread()
        check(connected && !destroyed) { "먼저 백엔드에 연결하세요." }
        check(pendingRequestId == null) { "앞선 명령의 처리 결과를 기다리는 중입니다." }
        require(recognizedText.isNotBlank()) { "인식 문장이 비어 있습니다." }
        require(dsl.isNotBlank()) { "명령 모델의 DSL 출력이 필요합니다." }
        val request = JSONObject()
            .put("type", "command_request")
            .put("schema_version", "1.0")
            .put("request_id", requestId)
            .put("recognized_text", recognizedText.trim())
            .put("dsl", dsl.trim())
        pendingRequestId = requestId
        if (socket?.send(request.toString()) != true) {
            pendingRequestId = null
            connected = false
            socket?.cancel()
            onConnection(false, "전송하지 못했습니다. 서버에 다시 연결하세요.")
            error("명령 전송 실패. 서버 연결을 확인하세요.")
        }
        timeout = Runnable {
            if (pendingRequestId == requestId) {
                finish(
                    requestId, false,
                    "응답 시간 초과. 실제 적용 여부를 확인하세요. 자동 재전송하지 않습니다.",
                    "TIMEOUT"
                )
            }
        }.also { handler.postDelayed(it, 15_000L) }
        return requestId
    }

    private fun finish(requestId: String, success: Boolean, message: String, errorCode: String?) {
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        pendingRequestId = null
        onResult(requestId, success, message, errorCode)
    }

    private fun connectionLost(message: String) {
        connected = false
        socket = null
        onConnection(false, message)
        pendingRequestId?.let {
            finish(
                it, false,
                "연결이 끊겨 적용 여부를 확인하지 못했습니다. 자동 재전송하지 않습니다.",
                "CONNECTION_LOST"
            )
        }
    }

    fun close() {
        checkMainThread()
        destroyed = true
        generation++
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        pendingRequestId = null
        connected = false
        socket?.cancel()
        socket = null
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "메인 스레드에서 호출하세요." }
    }

    companion object {
        fun normalizeUrl(value: String): String {
            val uri = URI(value.trim())
            require(uri.scheme == "ws" || uri.scheme == "wss") { "ws:// 또는 wss:// 주소가 필요합니다." }
            require(!uri.host.isNullOrBlank() && uri.rawUserInfo == null)
            require(uri.rawQuery == null && uri.rawFragment == null)
            require(uri.path.isNullOrEmpty() || uri.path == "/" || uri.path == "/board") {
                "보드의 접속 경로는 /board입니다."
            }
            require(uri.port == -1 || uri.port in 1..65535)
            return URI(uri.scheme, null, uri.host, if (uri.port == -1) 8765 else uri.port,
                "/board", null, null).toASCIIString()
        }
    }
}
