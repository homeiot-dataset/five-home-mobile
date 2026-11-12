package com.fivehome.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext

private val Teal = Color(0xFF00817C)
private val Navy = Color(0xFF12365B)
private val Background = Color(0xFFF5FAFA)
private val Muted = Color(0xFF526D80)
private const val END_MARKER = "<five_end>"

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("backend", MODE_PRIVATE) }
    private var serverUrl by mutableStateOf("")
    private var connectionText by mutableStateOf("백엔드 주소 없음")
    private var webConnected by mutableStateOf<Boolean?>(null)
    private var query by mutableStateOf("아직 입력된 음성이 없어요.")
    private var response by mutableStateOf("말하기를 누르고 음성 명령을 말해 주세요.")
    private var status by mutableStateOf("대기 중")
    private var ttsStatus by mutableStateOf("")
    private var voiceBusy by mutableStateOf(false)
    private var waitingForResult by mutableStateOf(false)
    private var testMode by mutableStateOf(false)
    private lateinit var backend: BoardBackendClient
    private lateinit var speech: BoardSpeechOutput
    private lateinit var model: Deferred<CommandModel>
    private var modelDirectory: File? = null

    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) startVoice() else showStatus("마이크 권한 필요", "마이크 권한을 허용해 주세요.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = BoardBackendClient(
            onConnection = { connected, message ->
                connectionText = if (connected) "백엔드 연결됨" else message
                if (!connected) webConnected = null
            },
            onResult = { _, success, message, error ->
                waitingForResult = false
                val label = when {
                    success -> "적용 완료"
                    error == "NEED_CONFIRMATION" -> "확인 필요"
                    error == "PARTIAL_APPLY" -> "일부 적용"
                    error == "TIMEOUT" || error == "WEB_DISCONNECTED" ||
                        error == "CONNECTION_LOST" -> "적용 여부 미확인"
                    else -> "적용 실패"
                }
                showStatus(label, message)
                speech.speak(message)
            },
            onProgress = { message -> showStatus("처리 중", message.ifBlank { "웹 응답을 기다려요." }) },
            onWebConnection = { webConnected = it }
        )
        speech = BoardSpeechOutput(this) { ttsStatus = it }
        model = lifecycleScope.async(Dispatchers.Default) { createCommandModel() }
        modelDirectory = getExternalFilesDir(null)?.let { File(it, "stt") }
        modelDirectory?.mkdirs()
        serverUrl = preferences.getString("url", null) ?: BuildConfig.BACKEND_URL
        try {
            backend.connect(serverUrl)
        } catch (_: IllegalArgumentException) {
            connectionText = "백엔드 주소 확인 필요"
        }
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Teal, background = Background, surface = Color.White)) {
                FiveHomeScreen()
            }
        }
    }

    private fun startVoice() {
        if (voiceBusy || waitingForResult) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val directory = modelDirectory
        if (directory == null) {
            showStatus("인식 실패", "앱 저장 공간을 열 수 없어요.")
            return
        }
        if (!directory.isDirectory && !directory.mkdirs()) {
            showStatus("인식 실패", "STT 폴더를 만들 수 없어요.")
            return
        }

        val useTestMode = testMode
        speech.stop()
        voiceBusy = true
        query = ""
        showStatus("듣는 중", "마이크를 준비하고 있어요.")
        lifecycleScope.launch {
            try {
                val raw = withContext(Dispatchers.Default) {
                    val worker = coroutineContext
                    BoardSenseVoice.recognize(
                        applicationContext, directory,
                        onRecording = { postStatus("듣는 중", "말씀해 주세요.") },
                        onProcessing = { postStatus("처리 중", "음성을 인식하고 있어요.") },
                        checkActive = { worker.ensureActive() }
                    )
                }
                if (raw.isBlank()) {
                    showStatus("대기 중", "말소리가 없어요.")
                    return@launch
                }

                val requestId = UUID.randomUUID().toString()
                query = raw
                val normalized = KoreanTextNormalizer.normalize(raw)
                if (!backend.connected) {
                    showStatus("인식 완료", "백엔드에 연결해 주세요.")
                    return@launch
                }
                if (!backend.sendSttResult(raw, normalized, requestId)) {
                    Log.w("FiveHome", "STT 결과를 보내지 못했어요.")
                }

                showStatus("처리 중", "명령을 만들고 있어요.")
                val dsl = withContext(Dispatchers.Default) {
                    val output = if (useTestMode) {
                        VoiceTestCommands.toDsl(raw)
                    } else {
                        check(normalized.isNotBlank()) { "모델에 전달할 문장이 없어요." }
                        model.await().infer(normalized)
                    }.trim()
                    val end = output.indexOf(END_MARKER)
                    if (end < 0) output else output.substring(0, end + END_MARKER.length)
                }
                check(dsl.isNotBlank()) { "모델에서 명령을 받지 못했어요." }
                backend.sendCommand(raw, dsl, requestId)
                waitingForResult = true
                showStatus("처리 중", "웹 응답을 기다려요.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showStatus("처리 실패", error.message ?: "다시 시도해 주세요.")
            } catch (_: LinkageError) {
                showStatus("처리 실패", "보드에서 음성 인식 또는 모델 라이브러리를 불러오지 못했어요.")
            } finally {
                voiceBusy = false
            }
        }
    }

    private fun postStatus(label: String, message: String) {
        runOnUiThread { if (!isFinishing && !isDestroyed) showStatus(label, message) }
    }

    private fun showStatus(label: String, message: String) {
        status = label
        response = message
    }

    private fun updateServer(override: String?): String? {
        val address = override ?: BuildConfig.BACKEND_URL
        return try {
            val normalized = address.takeIf { it.isNotBlank() }?.let { BoardBackendClient.normalizeUrl(it) }.orEmpty()
            backend.connect(normalized)
            serverUrl = normalized
            val edit = preferences.edit()
            if (override == null) edit.remove("url") else edit.putString("url", normalized)
            edit.apply()
            null
        } catch (error: Exception) {
            error.message?.takeIf { it.isNotBlank() } ?: "백엔드 주소를 확인해 주세요."
        }
    }

    override fun onDestroy() {
        backend.close()
        speech.close()
        super.onDestroy()
    }

    @Composable
    private fun FiveHomeScreen() {
        var settingsOpen by remember { mutableStateOf(false) }
        val busy = voiceBusy || waitingForResult
        Surface(color = Background, modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
                val robotSize = (maxHeight * 0.46f).coerceIn(80.dp, 220.dp)
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(0.42f).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("FIVE HOME", color = Navy, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(connectionText, color = Muted, fontSize = 14.sp)
                        webConnected?.let { Text(if (it) "웹 연결됨" else "웹 연결 끊김", color = Muted) }
                        Box(
                            Modifier.size(robotSize).background(Color(0xFFE0F5F1), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.robot),
                                contentDescription = "스마트홈 안내 로봇",
                                modifier = Modifier.size(robotSize * 0.86f),
                                contentScale = ContentScale.Fit
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                            Text(status, color = Navy, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(0.58f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                ResultSection("들은 말", query.ifBlank { "아직 입력된 음성이 없어요." })
                                HorizontalDivider()
                                ResultSection("AI 응답", response)
                            }
                        }
                        Button(onClick = ::startVoice, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)) {
                            Text("말하기", fontSize = 20.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { settingsOpen = true }, enabled = !busy) { Text("설정") }
                            if (ttsStatus.isNotBlank()) Text(ttsStatus, color = Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        if (settingsOpen) {
            var input by remember { mutableStateOf(serverUrl) }
            var error by remember { mutableStateOf<String?>(null) }
            var demoBusy by remember { mutableStateOf(false) }
            var demoMessage by remember { mutableStateOf("") }
            val dialogScope = rememberCoroutineScope()
            AlertDialog(
                onDismissRequest = { settingsOpen = false },
                title = { Text("백엔드 설정") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = {
                                input = it
                                error = null
                            },
                            label = { Text("백엔드 주소") },
                            placeholder = { Text("ws://192.168.0.10:8765/board") },
                            singleLine = true,
                            isError = error != null,
                            supportingText = { error?.let { Text(it) } }
                        )
                        if (BuildConfig.DEBUG) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = testMode, onCheckedChange = { testMode = it })
                                Text("웹 제어 테스트")
                            }
                            Text("임시 모델의 기본 명령은 에어컨 25도예요.", color = Muted)
                            TextButton(
                                enabled = !demoBusy,
                                onClick = {
                                    demoBusy = true
                                    demoMessage = "처리 중"
                                    dialogScope.launch {
                                        try {
                                            demoMessage = backend.runServerDemo()
                                        } catch (_: TimeoutCancellationException) {
                                            demoMessage = "서버 테스트 응답 시간 초과"
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (error: Exception) {
                                            demoMessage = error.message ?: "서버 테스트 실패"
                                        } finally {
                                            demoBusy = false
                                        }
                                    }
                                }
                            ) { Text("서버 테스트") }
                            if (demoMessage.isNotBlank()) Text(demoMessage, color = Muted)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        error = updateServer(input)
                        if (error == null) settingsOpen = false
                    }) { Text("연결") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        error = updateServer(null)
                        if (error == null) settingsOpen = false
                    }) { Text("기본값으로") }
                }
            )
        }
    }
}

@Composable
private fun ResultSection(label: String, content: String) {
    Text(label, color = Teal, fontWeight = FontWeight.Bold)
    Text(content, color = Navy, fontSize = 19.sp)
}
