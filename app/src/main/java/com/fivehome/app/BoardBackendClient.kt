package com.fivehome.app

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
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
internal class BoardBackendClient(
    private val onConnection: (Boolean, String) -> Unit,
    private val onResult: (String, Boolean, String, String?) -> Unit,
    private val onProgress: (String) -> Unit,
    private val onWebConnection: (Boolean) -> Unit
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
    private var serverUrl: String? = null
    private val reconnect = Runnable { serverUrl?.let(::open) }
    var connected = false
        private set
    var pendingRequestId: String? = null
        private set

    fun connect(address: String) {
        checkMainThread()
        check(!destroyed) { "종료된 연결입니다." }
        check(pendingRequestId == null) { "처리 결과를 기다리는 중입니다." }
        val normalized = address.takeIf { it.isNotBlank() }?.let(::normalizeUrl)
        serverUrl = normalized
        handler.removeCallbacks(reconnect)
        if (normalized != null) {
            open(normalized)
        } else {
            generation++
            socket?.cancel()
            socket = null
            connected = false
            onConnection(false, "백엔드 주소 없음")
        }
    }

    private fun open(normalized: String) {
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
                val requestId = data.optString("request_id")
                when (data.optString("type")) {
                    "speak_result" -> {
                        if (data.optString("schema_version") != "1.0") return
                        val success = data.opt("success") as? Boolean ?: return
                        val message = data.opt("message") as? String ?: return
                        val errorCode = data.opt("error_code") as? String
                        deliver {
                            if (requestId == pendingRequestId) finish(requestId, success, message, errorCode)
                        }
                    }
                    "command_update" -> {
                        val status = data.optString("status")
                        if (status != "analyzing" && status != "applying") return
                        val message = data.optString("message")
                        deliver { if (requestId == pendingRequestId) onProgress(message) }
                    }
                    "connection_update" -> {
                        val web = data.opt("web_connected") as? Boolean ?: return
                        deliver { onWebConnection(web) }
                    }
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
            connectionLost("명령 전송 실패 · 재연결 중")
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

    // The backend's canned demo is available on / and uses its own temporary socket.
    suspend fun runServerDemo(): String = withTimeout(15_000L) {
        checkMainThread()
        check(connected && !destroyed) { "먼저 백엔드에 연결해 주세요." }
        val url = URI.create(checkNotNull(serverUrl)).resolve("/").toString()
        val id = UUID.randomUUID().toString()
        val result = CompletableDeferred<String>()
        val demo = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val sent = webSocket.send(JSONObject()
                    .put("type", "demo_start")
                    .put("schema_version", "1.0")
                    .put("request_id", id)
                    .toString())
                if (!sent) result.completeExceptionally(IllegalStateException("서버 테스트 전송 실패"))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val data = try { JSONObject(text) } catch (_: Exception) { return }
                if (data.optString("type") != "command_update" || data.optString("request_id") != id) return
                when (data.optString("status")) {
                    "completed" -> result.complete(data.optString("message", "서버 테스트 완료"))
                    "failed" -> result.completeExceptionally(IllegalStateException(data.optString("message")))
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                result.completeExceptionally(t)
            }
        })
        try {
            result.await()
        } finally {
            demo.cancel()
        }
    }

    private fun finish(requestId: String, success: Boolean, message: String, errorCode: String?) {
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        pendingRequestId = null
        onResult(requestId, success, message, errorCode)
    }

    private fun connectionLost(message: String) {
        generation++
        socket?.cancel()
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
        if (serverUrl != null) {
            handler.removeCallbacks(reconnect)
            handler.postDelayed(reconnect, 12_000L)
        }
    }

    fun close() {
        checkMainThread()
        destroyed = true
        handler.removeCallbacks(reconnect)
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
            val uri = URI.create(value.trim())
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
