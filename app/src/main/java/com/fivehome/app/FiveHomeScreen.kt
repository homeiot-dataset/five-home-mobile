package com.fivehome.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * 웹 시뮬레이터(five-home-web/fivehome-web-simulator/styles/main.css)와 같은 디자인을 쓴다.
 * - 색: :root 토큰(--bg, --surface, --sunk, --ink, --muted, --line, --lamp, --cool, --ok, --bad)
 * - 모양: 무대 18dp, 블록 14dp, 버튼 9dp, 자막 12dp, 연결 표시는 알약
 * - 왼쪽 "무대"(웹의 3D 화면 자리)는 위쪽 어두운 그라데이션 + 브랜드·제목·연결 알약, 왼쪽 아래 상태 자막
 * - 오른쪽은 웹 패널처럼 흰 블록과 진한 단색 버튼
 */

internal val FiveHomeCardShape = RoundedCornerShape(14.dp)    // .block
internal val FiveHomeControlShape = RoundedCornerShape(9.dp)  // button
private val StageShape = RoundedCornerShape(18.dp)            // .stage
private val CaptionShape = RoundedCornerShape(12.dp)          // .caption
private val PillShape = RoundedCornerShape(50)                // .conn

// 무대 위 색은 웹도 테마와 상관없이 고정값을 쓴다.
private val StageBackground = Color(0xFFE4E4E2)
private val StageShade = Color(0xB810151C)      // rgba(16,21,28,.72)
private val StageInk = Color(0xFFF3EFE8)
private val StageMuted = Color(0xFFB9C3CF)
private val PillBackground = Color(0x7310151A)  // rgba(16,21,26,.45)
private val PillBorder = Color(0x2EFFFFFF)      // rgba(255,255,255,.18)
private val PillInk = Color(0xFFE5EAEF)
private val CaptionBackground = Color(0xC7121820) // rgba(18,24,32,.78)
private val CaptionBad = Color(0xD978201A)        // rgba(120,32,26,.85)
private val CaptionInk = Color(0xFFF5F1EA)
private val CaptionMuted = Color(0xFFAEB8C4)
private val DotOn = Color(0xFF5BC08A)
private val DotOff = Color(0xFF8A949E)

private val LightScheme = lightColorScheme(
    background = Color(0xFFE8ECF0),      // --bg
    surface = Color.White,               // --surface
    surfaceVariant = Color(0xFFF1F4F7),  // --sunk
    onBackground = Color(0xFF1C2630),    // --ink
    onSurface = Color(0xFF1C2630),
    onSurfaceVariant = Color(0xFF63707C),// --muted
    outline = Color(0xFFD3DAE1),         // --line
    primary = Color(0xFF1C2630),         // button.solid
    onPrimary = Color.White,
    secondary = Color(0xFF2F74B5),       // --cool
    tertiary = Color(0xFFD98A1E),        // --lamp
    error = Color(0xFFC0433A)            // --bad
)
private val DarkScheme = darkColorScheme(
    background = Color(0xFF10151A),
    surface = Color(0xFF182029),
    surfaceVariant = Color(0xFF1F2832),
    onBackground = Color(0xFFE5EAEF),
    onSurface = Color(0xFFE5EAEF),
    onSurfaceVariant = Color(0xFF93A0AC),
    outline = Color(0xFF2B3641),
    primary = Color(0xFFE5EAEF),
    onPrimary = Color(0xFF182029),
    secondary = Color(0xFF6AA9E4),
    tertiary = Color(0xFFF0AE48),
    error = Color(0xFFEE7C71)
)

private val PlexSansKr = FontFamily(
    Font(R.font.ibm_plex_sans_kr_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_kr_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_kr_semibold, FontWeight.SemiBold)
)

private val WebTypography = Typography(
    headlineSmall = TextStyle(fontFamily = PlexSansKr, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = PlexSansKr, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = PlexSansKr, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = PlexSansKr, fontSize = 18.sp, lineHeight = 27.sp),
    bodyMedium = TextStyle(fontFamily = PlexSansKr, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = PlexSansKr, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = PlexSansKr, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = PlexSansKr, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 19.sp),
    labelSmall = TextStyle(fontFamily = PlexSansKr, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp)
)

@Composable
internal fun FiveHomeWebTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = WebTypography,
        content = content
    )
}

@Immutable
private data class StatusColors(val accent: Color, val tint: Color)

@Composable
private fun statusColors(status: String): StatusColors {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background == DarkScheme.background
    return when (status) {
        "듣는 중", "확인 필요", "일부 적용", "적용 여부 미확인" ->
            StatusColors(colors.tertiary, if (dark) Color(0xFF3A2F1E) else Color(0xFFFBEFD9))   // --lamp / --lamp-soft
        "처리 중", "인식 완료" -> StatusColors(colors.secondary, lerp(colors.surface, colors.secondary, 0.10f)) // --cool
        "적용 완료" -> {
            val green = if (dark) Color(0xFF5BC08A) else Color(0xFF2B8A57)                       // --ok
            StatusColors(green, lerp(colors.surface, green, 0.10f))
        }
        "적용 실패", "인식 실패", "처리 실패", "마이크 권한 필요" ->
            StatusColors(colors.error, if (dark) Color(0xFF3B2220) else Color(0xFFFBE9E7))       // --bad / --bad-soft
        else -> StatusColors(colors.onSurfaceVariant, colors.surface)
    }
}

private fun isFailure(status: String) =
    status in setOf("적용 실패", "인식 실패", "처리 실패", "마이크 권한 필요")

@Composable
internal fun FiveHomeContent(
    status: String,
    query: String,
    response: String,
    busy: Boolean,
    backendConnected: Boolean,
    webConnected: Boolean?,
    ttsStatus: String,
    onSpeak: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val state = statusColors(status)
    val accent by animateColorAsState(state.accent, tween(300), label = "상태 색상")
    val tint by animateColorAsState(state.tint, tween(300), label = "상태 배경")

    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            val wide = maxWidth >= 700.dp
            val robotSize = if (wide) (maxHeight * 0.42f).coerceIn(140.dp, 240.dp) else 150.dp
            if (wide) {
                // 웹 .app: 왼쪽 무대(남는 폭 전부) + 오른쪽 패널(고정 폭)
                val asideWidth = (maxWidth * 0.38f).coerceIn(340.dp, 460.dp)
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    VoiceStage(
                        status, busy, accent, robotSize, backendConnected, webConnected, onOpenSettings,
                        Modifier.weight(1f).fillMaxHeight()
                    )
                    VoicePanel(
                        query, response, busy, accent, tint, ttsStatus, onSpeak, fill = true,
                        modifier = Modifier.width(asideWidth).fillMaxHeight()
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxSize().widthIn(max = 720.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    VoiceStage(
                        status, busy, accent, robotSize, backendConnected, webConnected, onOpenSettings,
                        Modifier.fillMaxWidth().height(320.dp)
                    )
                    VoicePanel(
                        query, response, busy, accent, tint, ttsStatus, onSpeak, fill = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** 웹의 3D 무대 자리. 위쪽 그라데이션 위에 브랜드·제목·연결 알약, 가운데 로봇, 왼쪽 아래 상태 자막. */
@Composable
private fun VoiceStage(
    status: String,
    busy: Boolean,
    accent: Color,
    robotSize: Dp,
    backendConnected: Boolean,
    webConnected: Boolean?,
    onOpenSettings: () -> Unit,
    modifier: Modifier
) {
    Box(modifier.clip(StageShape).background(StageBackground)) {
        Box(
            Modifier.fillMaxWidth().height(110.dp)
                .background(Brush.verticalGradient(listOf(StageShade, StageShade.copy(alpha = 0f))))
        )
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column {
                Text(
                    "FIVE HOME",
                    color = StageMuted,
                    style = MaterialTheme.typography.bodySmall.copy(letterSpacing = 0.04.em)
                )
                Text("김서연의 원룸", color = StageInk, style = MaterialTheme.typography.titleLarge)
            }
            ConnectionPill(backendConnected, webConnected, enabled = !busy, onClick = onOpenSettings)
        }

        Box(Modifier.align(Alignment.Center).padding(top = 24.dp)) {
            RobotAvatar(robotMoodFor(status), robotSize)
        }

        StatusCaption(status, busy, accent, Modifier.align(Alignment.BottomStart).padding(18.dp))
    }
}

/** 웹 .stage-meta .conn: 누르면 백엔드 주소를 바꾸는 창이 열린다. */
@Composable
private fun ConnectionPill(backendConnected: Boolean, webConnected: Boolean?, enabled: Boolean, onClick: () -> Unit) {
    val label = when {
        !backendConnected -> "백엔드 연결 안 됨"
        webConnected == true -> "백엔드 연결됨 · 웹 연결됨"
        webConnected == false -> "백엔드 연결됨 · 웹 연결 끊김"
        else -> "백엔드 연결됨"
    }
    val ready = backendConnected && webConnected != false
    Row(
        Modifier
            .clip(PillShape)
            .background(PillBackground)
            .border(1.dp, PillBorder, PillShape)
            .clickable(enabled = enabled, onClickLabel = "백엔드 설정 열기", onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.size(8.dp).background(if (ready) DotOn else DotOff, CircleShape)
        )
        Text(label, color = PillInk, style = MaterialTheme.typography.bodySmall)
        Icon(
            painterResource(R.drawable.ic_fivehome_settings),
            contentDescription = "설정",
            tint = PillInk,
            modifier = Modifier.size(16.dp)
        )
    }
}

/** 웹 .caption: 어두운 반투명 상자. 실패면 붉은 상자(.caption.bad). */
@Composable
private fun StatusCaption(status: String, busy: Boolean, accent: Color, modifier: Modifier) {
    Row(
        modifier
            .clip(CaptionShape)
            .background(if (isFailure(status)) CaptionBad else CaptionBackground)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(14.dp), color = CaptionInk, strokeWidth = 2.dp)
        } else {
            Box(Modifier.size(8.dp).background(lerp(accent, CaptionInk, 0.25f), CircleShape))
        }
        Column {
            Text("상태", color = CaptionMuted, style = MaterialTheme.typography.bodySmall)
            Text(status, color = CaptionInk, style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp))
        }
    }
}

/** 웹 aside: 흰 블록 두 개 + 진한 단색 버튼 + 작은 안내 글. */
@Composable
private fun VoicePanel(
    query: String,
    response: String,
    busy: Boolean,
    accent: Color,
    tint: Color,
    ttsStatus: String,
    onSpeak: () -> Unit,
    fill: Boolean,
    modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val blockModifier = if (fill) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().heightIn(min = 120.dp)
        Block("들은 말", query.ifBlank { "아직 입력된 음성이 없어요." }, blockModifier)
        Block(
            "AI 응답", response, blockModifier,
            border = lerp(colors.outline, accent, 0.45f),
            background = tint
        )
        Button(
            onClick = onSpeak,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            shape = FiveHomeControlShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
                disabledContainerColor = colors.surfaceVariant,
                disabledContentColor = colors.onSurfaceVariant
            )
        ) {
            Text(if (busy) "처리 중" else "말하기", style = MaterialTheme.typography.labelLarge.copy(fontSize = 17.sp))
        }
        if (ttsStatus.isNotBlank()) {
            Text(ttsStatus, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** 웹 .block: 흰 바탕, 1dp 테두리, 14dp 모서리, 15sp 제목. */
@Composable
private fun Block(
    title: String,
    content: String,
    modifier: Modifier,
    border: Color = MaterialTheme.colorScheme.outline,
    background: Color = MaterialTheme.colorScheme.surface
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = FiveHomeCardShape,
        color = background,
        border = BorderStroke(1.dp, border)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
            Text(content, style = MaterialTheme.typography.bodyLarge, overflow = TextOverflow.Ellipsis)
        }
    }
}
