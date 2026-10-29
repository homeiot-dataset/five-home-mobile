package com.fivehome.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

private val Teal = Color(0xFF00AAA5)
private val Navy = Color(0xFF12365B)
private val Background = Color(0xFFF5FAFA)

private const val SERVER_URL = "ws://192.168.45.214:8765"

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
    var status by remember { mutableStateOf("대기 중") }
    var query by remember {
        mutableStateOf("아직 입력된 음성이 없습니다.")
    }
    var aiResponse by remember {
        mutableStateOf("서버 연결을 기다리고 있어요.")
    }

    var running by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var connectionText by remember {
        mutableStateOf("서버 연결 중")
    }
    var socket by remember { mutableStateOf<WebSocket?>(null) }
    var activeRequestId by remember { mutableStateOf<String?>(null) }
    var reconnectKey by remember { mutableStateOf(0) }

    val scope = rememberCoroutineScope()

    DisposableEffect(reconnectKey) {
        val mainHandler = Handler(Looper.getMainLooper())
        var disposed = false

        fun updateUi(action: () -> Unit) {
            mainHandler.post {
                if (!disposed) action()
            }
        }

        fun connectionLost(message: String) {
            connected = false
            connectionText = "서버 연결 끊김"
            status = "연결 확인 필요"
            aiResponse = message
            running = false
            activeRequestId = null
        }

        connected = false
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
                    connectionText = "테스트 서버 연결됨"
                    status = "대기 중"
                    aiResponse = "서버 테스트 시작을 눌러주세요."
                }
            }

            override fun onMessage(
                webSocket: WebSocket,
                text: String
            ) {
                try {
                    val data = JSONObject(text)

                    if (data.optString("type") != "command_update") {
                        return
                    }

                    val requestId = data.getString("request_id")
                    val serverStatus = data.getString("status")
                    val recognizedText = data.getString("recognized_text")
                    val message = data.getString("message")

                    val statusLabel = when (serverStatus) {
                        "listening" -> "듣는 중"
                        "analyzing" -> "분석 중"
                        "applying" -> "적용 중"
                        "completed" -> "실행 완료"
                        "failed" -> "실행 실패"
                        else -> return
                    }

                    updateUi {
                        if (requestId == activeRequestId) {
                            status = statusLabel
                            query = recognizedText.ifBlank {
                                "음성을 기다리고 있어요."
                            }
                            aiResponse = message

                            if (
                                serverStatus == "completed" ||
                                serverStatus == "failed"
                            ) {
                                running = false
                                activeRequestId = null
                            }
                        }
                    }
                } catch (_: Exception) {
                    updateUi {
                        status = "데이터 확인 필요"
                        aiResponse = "서버에서 받은 JSON 형식을 확인해 주세요."
                        running = false
                        activeRequestId = null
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
                .url(SERVER_URL)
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

            Text(
                text = connectionText,
                color = if (connected) Teal else Color(0xFF9A5A36),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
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
                        activeRequestId = null
                        running = false
                        connected = false
                        connectionText = "재연결 필요"
                        status = "전송 실패"
                        aiResponse = "서버를 다시 연결해 주세요."
                    } else {
                        scope.launch {
                            delay(20_000)

                            if (
                                activeRequestId == requestId &&
                                running
                            ) {
                                activeRequestId = null
                                running = false
                                status = "응답 시간 초과"
                                aiResponse = "서버 응답을 받지 못했어요."
                            }
                        }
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
                    text = if (running) "처리 중…" else "서버 테스트 시작",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (!connected) {
                TextButton(
                    onClick = { reconnectKey++ }
                ) {
                    Text("서버 다시 연결")
                }
            }

            Text(
                text = "서버 테스트 데이터입니다.\n실제 녹음·기기 제어는 수행하지 않습니다.",
                modifier = Modifier.padding(top = 12.dp),
                color = Color(0xFF6B8295),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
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