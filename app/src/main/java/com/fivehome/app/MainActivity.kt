package com.fivehome.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.net.URI

private val Teal = Color(0xFF00AAA5)
private val Navy = Color(0xFF12365B)
private val Background = Color(0xFFF5FAFA)

private const val RESPONSE_TIMEOUT_MS = 20_000L

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Teal,
                    background = Background,
                    surface = Color.White
                )
            ) {
                FiveHomeScreen()
            }
        }
    }
}

@Composable
fun FiveHomeScreen() {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("backend", Context.MODE_PRIVATE)
    }
    var serverUrl by remember { mutableStateOf(preferences.getString("url", "") ?: "") }
    var addressInput by remember { mutableStateOf(serverUrl) }
    var addressError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("대기 중") }
    var query by remember {
        mutableStateOf("아직 입력된 음성이 없습니다.")
    }
    var aiResponse by remember {
        mutableStateOf("서버 연결을 기다리고 있어요.")
    }

    var running by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var boardConnected by remember { mutableStateOf<Boolean?>(null) }
    var webConnected by remember { mutableStateOf<Boolean?>(null) }
    var connectionText by remember {
        mutableStateOf("서버 연결 중")
    }
    var socket by remember { mutableStateOf<WebSocket?>(null) }
    var activeRequestId by remember { mutableStateOf<String?>(null) }
    var reconnectKey by remember { mutableStateOf(0) }

    // 현재 화면은 한 번에 한 요청을 처리합니다.
    // 종료한 요청의 중복·지연 메시지가 다음 요청 화면을 덮지 않게 합니다.
    val finishedRequestIds = remember { linkedSetOf<String>() }

    fun rememberFinishedRequest(requestId: String) {
        finishedRequestIds.add(requestId)
        if (finishedRequestIds.size > 100) {
            finishedRequestIds.remove(finishedRequestIds.first())
        }
    }

    // 버튼 요청과 보드에서 시작한 요청에 같은 대기 제한을 적용합니다.
    LaunchedEffect(activeRequestId, reconnectKey) {
        val requestId = activeRequestId ?: return@LaunchedEffect
        delay(RESPONSE_TIMEOUT_MS)

        if (activeRequestId == requestId && running) {
            rememberFinishedRequest(requestId)
            activeRequestId = null
            running = false
            status = "응답 시간 초과"
            aiResponse = "최종 결과를 기다리는 시간이 초과됐어요. 실제 실행 여부를 확인해 주세요."
        }
    }

    DisposableEffect(serverUrl, reconnectKey) {
        if (serverUrl.isBlank()) {
            connected = false
            connectionText = "서버 주소를 입력해 주세요"
            status = "연결 준비"
            aiResponse = "백엔드를 실행하는 PC 주소를 입력해 주세요."
            return@DisposableEffect onDispose { }
        }
        val mainHandler = Handler(Looper.getMainLooper())
        var disposed = false
        val normalizedByRequest = linkedMapOf<String, String>()

        fun updateUi(action: () -> Unit) {
            mainHandler.post {
                if (!disposed) action()
            }
        }

        fun connectionLost(message: String) {
            connected = false
            boardConnected = null
            webConnected = null
            connectionText = "서버 연결 끊김"
            status = "연결 확인 필요"
            aiResponse = message
            activeRequestId?.let { rememberFinishedRequest(it) }
            running = false
            activeRequestId = null
        }

        connected = false
        boardConnected = null
        webConnected = null
        activeRequestId?.let { rememberFinishedRequest(it) }
        connectionText = "서버 연결 중"
        status = "연결 중"
        running = false
        activeRequestId = null

        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()

        val listener = object : WebSocketListener() {
            override fun onOpen(
                webSocket: WebSocket,
                response: Response
            ) {
                updateUi {
                    connected = true
                    connectionText = "서버 연결됨"
                    status = "대기 중"
                    aiResponse = "보드 명령을 기다리고 있어요. 테스트 요청도 보낼 수 있어요."
                }
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String
            ) {
                try {
                    val data = JSONObject(text)

                    // 연결 상태에는 request_id가 없으므로 먼저 처리합니다.
                    when (data.optString("type")) {
                        "connection_update" -> {
                            val board = data.opt("board_connected") as? Boolean
                            val web = data.opt("web_connected") as? Boolean
                            updateUi {
                                if (board != null) boardConnected = board
                                if (web != null) webConnected = web
                            }
                            return
                        }
                        "stt_result" -> {
                            val requestId = (data.opt("request_id") as? String).orEmpty()
                            val normalizedText = (data.opt("normalized_text") as? String)
                                ?.takeIf { it.isNotBlank() }
                            val displayText = normalizedText ?: (data.opt("recognized_text") as? String)
                            if (!displayText.isNullOrBlank()) {
                                updateUi {
                                    if (requestId in finishedRequestIds) return@updateUi
                                    if (requestId.isNotBlank() && normalizedText != null) {
                                        normalizedByRequest[requestId] = normalizedText
                                        if (normalizedByRequest.size > 100) {
                                            normalizedByRequest.remove(normalizedByRequest.keys.first())
                                        }
                                    }
                                    if (activeRequestId == null || activeRequestId == requestId) {
                                        query = displayText
                                    }
                                }
                            }
                            return
                        }
                        "command_update" -> Unit
                        else -> return
                    }

                    val requestId = data.getString("request_id")
                    if (requestId.isBlank()) return
                    val serverStatus = data.getString("status")
                    val recognizedText = data.optString("recognized_text", "")
                    val message = data.optString("message", "")

                    val statusLabel = when (serverStatus) {
                        "listening" -> "듣는 중"
                        "analyzing" -> "분석 중"
                        "applying" -> "적용 중"
                        "completed" -> "실행 완료"
                        "failed" -> "실행 실패"
                        else -> return
                    }
                    val terminal = serverStatus == "completed" || serverStatus == "failed"

                    updateUi {
                        if (requestId in finishedRequestIds) return@updateUi

                        // 처리 중인 요청이 있다면 해당 요청의 응답만 반영합니다.
                        if (activeRequestId != null && activeRequestId != requestId) {
                            return@updateUi
                        }

                        val newRequest = activeRequestId == null
                        if (newRequest) {
                            activeRequestId = requestId
                        }

                        status = statusLabel
                        // 보드의 전처리 문장은 같은 요청의 진행·완료 메시지에서도 유지합니다.
                        val displayText = normalizedByRequest[requestId] ?: recognizedText
                        if (displayText.isNotBlank()) {
                            query = displayText
                        } else if (newRequest) {
                            query = "인식된 문장을 기다리고 있어요."
                        }
                        aiResponse = message.ifBlank { statusLabel }
                        running = !terminal

                        if (terminal) {
                            normalizedByRequest.remove(requestId)
                            rememberFinishedRequest(requestId)
                            activeRequestId = null
                        }
                    }
                } catch (_: Exception) {
                    updateUi {
                        // 잘못된 메시지 하나가 현재 요청을 종료시키지 않게 합니다.
                        if (!running) status = "데이터 확인 필요"
                        aiResponse = "서버에서 받은 JSON 형식을 확인해 주세요."
                    }
                }
            }

            override fun onClosing(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                webSocket.close(code, reason)

                updateUi {
                    connectionLost("서버 연결이 종료됐어요. 다시 연결해 주세요.")
                }
            }

            override fun onClosed(
                webSocket: WebSocket,
                code: Int,
                reason: String
            ) {
                updateUi {
                    connectionLost("서버 연결이 종료됐어요. 다시 연결해 주세요.")
                }
            }

            override fun onFailure(
                webSocket: WebSocket,
                t: Throwable,
                response: Response?
            ) {
                updateUi {
                    connectionLost(
                        "서버 실행·IP·Wi-Fi를 확인해 주세요.\n" +
                                (t.message ?: "연결 오류")
                    )
                }
            }
        }

        val ws = client.newWebSocket(
            Request.Builder()
                .url(serverUrl)
                .build(),
            listener
        )

        socket = ws

        onDispose {
            disposed = true
            socket = null
            ws.cancel()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "⌂  FIVE HOME",
                modifier = Modifier.fillMaxWidth(),
                color = Navy,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "음성 스마트홈 모니터링",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                color = Color(0xFF6B8295),
                fontSize = 14.sp
            )

            Spacer(modifier = Modifier.height(28.dp))

            OutlinedTextField(
                value = addressInput,
                onValueChange = { addressInput = it; addressError = null },
                label = { Text("백엔드 서버 주소") },
                placeholder = { Text("ws://192.168.0.10:8765/") },
                singleLine = true,
                isError = addressError != null,
                enabled = !running,
                modifier = Modifier.fillMaxWidth()
            )
            addressError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TextButton(
                enabled = !running,
                onClick = {
                    try {
                        val normalized = normalizeAppServerUrl(addressInput)
                        preferences.edit().putString("url", normalized).apply()
                        addressInput = normalized
                        serverUrl = normalized
                        reconnectKey++
                        addressError = null
                    } catch (_: Exception) {
                        addressError = "ws://백엔드PC주소:8765/ 형식으로 입력해 주세요."
                    }
                }
            ) { Text("서버 연결 / 변경") }

            Text(
                text = connectionText,
                color = if (connected) Teal else Color(0xFF9A5A36),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "보드: ${deviceConnectionLabel(connected, boardConnected)}  |  " +
                        "웹: ${deviceConnectionLabel(connected, webConnected)}",
                modifier = Modifier.padding(top = 8.dp),
                color = Color(0xFF6B8295),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(20.dp))

            Box(
                modifier = Modifier
                    .size(220.dp)
                    .background(
                        color = Color(0xFFE0F5F1),
                        shape = RoundedCornerShape(110.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.robot),
                    contentDescription = "스마트홈 안내 로봇",
                    modifier = Modifier.size(190.dp),
                    contentScale = ContentScale.Fit
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = Teal,
                    strokeWidth = 3.dp
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            Text(
                text = status,
                color = Navy,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(28.dp))

            Card(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Color.White
                )
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    ResultSection(
                        label = "들은 말",
                        content = query,
                        labelColor = Color(0xFF527C9E)
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 18.dp),
                        color = Color(0xFFE4EEEE)
                    )

                    ResultSection(
                        label = "AI 응답",
                        content = aiResponse,
                        labelColor = Teal
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            Button(
                onClick = {
                    val requestId = UUID.randomUUID().toString()

                    val request = JSONObject()
                        .put("type", "demo_start")
                        .put("request_id", requestId)
                        .toString()

                    activeRequestId = requestId
                    running = true
                    status = "요청 중"
                    query = "테스트 응답을 기다리고 있어요."
                    aiResponse = "서버에 테스트를 요청하고 있어요."

                    val sent = socket?.send(request) == true

                    if (!sent) {
                        rememberFinishedRequest(requestId)
                        boardConnected = null
                        webConnected = null
                        activeRequestId = null
                        running = false
                        connected = false
                        connectionText = "재연결 필요"
                        status = "전송 실패"
                        aiResponse = "서버를 다시 연결해 주세요."
                    }
                },
                enabled = connected && !running,
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .height(58.dp),
                shape = RoundedCornerShape(29.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Teal
                )
            ) {
                Text(
                    text = if (running) "처리 중…" else "테스트 명령 보내기",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (!connected && serverUrl.isNotBlank()) {
                TextButton(
                    onClick = { reconnectKey++ }
                ) {
                    Text("서버 다시 연결")
                }
            }

            Text(
                text = "보드 명령은 서버에서 수신하면 자동으로 표시됩니다.\n버튼은 서버에 테스트 요청을 보냅니다.",
                modifier = Modifier.padding(top = 12.dp),
                color = Color(0xFF6B8295),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun normalizeAppServerUrl(value: String): String {
    val uri = URI(value.trim())
    require(uri.scheme == "ws" || uri.scheme == "wss")
    require(!uri.host.isNullOrBlank() && uri.rawUserInfo == null)
    require(uri.rawQuery == null && uri.rawFragment == null)
    require(uri.path.isNullOrEmpty() || uri.path == "/" || uri.path == "/app")
    require(uri.port == -1 || uri.port in 1..65535)
    return URI(uri.scheme, null, uri.host, if (uri.port == -1) 8765 else uri.port, "/", null, null).toASCIIString()
}

@Composable
private fun ResultSection(
    label: String,
    content: String,
    labelColor: Color
) {
    Column {
        Text(
            text = label,
            color = labelColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = content,
            modifier = Modifier.padding(top = 9.dp),
            color = Navy,
            fontSize = 18.sp
        )
    }
}

private fun deviceConnectionLabel(serverConnected: Boolean, deviceConnected: Boolean?): String {
    if (!serverConnected) return "확인 불가"
    return when (deviceConnected) {
        true -> "연결됨"
        false -> "연결 끊김"
        null -> "확인 중"
    }
}

