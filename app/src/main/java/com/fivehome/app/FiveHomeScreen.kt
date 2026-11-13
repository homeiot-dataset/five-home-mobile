package com.fivehome.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val FiveHomeCardShape = RoundedCornerShape(14.dp)
internal val FiveHomeControlShape = RoundedCornerShape(9.dp)
private val StageShape = RoundedCornerShape(18.dp)
private val LightScheme = lightColorScheme(
    background = Color(0xFFE8ECF0),
    surface = Color.White,
    surfaceVariant = Color(0xFFF1F4F7),
    onBackground = Color(0xFF1C2630),
    onSurface = Color(0xFF1C2630),
    onSurfaceVariant = Color(0xFF63707C),
    outline = Color(0xFFD3DAE1),
    primary = Color(0xFF1C2630),
    onPrimary = Color.White,
    secondary = Color(0xFF2F74B5),
    tertiary = Color(0xFFD98A1E),
    error = Color(0xFFC0433A)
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
    titleLarge = TextStyle(fontFamily = PlexSansKr, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
    titleMedium = TextStyle(fontFamily = PlexSansKr, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = PlexSansKr, fontSize = 18.sp, lineHeight = 27.sp),
    bodyMedium = TextStyle(fontFamily = PlexSansKr, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = PlexSansKr, fontSize = 13.sp, lineHeight = 20.sp),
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
            StatusColors(colors.tertiary, if (dark) Color(0xFF3A2F1E) else Color(0xFFFBEFD9))
        "처리 중", "인식 완료" -> StatusColors(colors.secondary, lerp(colors.surface, colors.secondary, 0.12f))
        "적용 완료" -> {
            val green = if (dark) Color(0xFF5BC08A) else Color(0xFF2B8A57)
            StatusColors(green, lerp(colors.surface, green, 0.12f))
        }
        "적용 실패", "인식 실패", "처리 실패", "마이크 권한 필요" ->
            StatusColors(colors.error, if (dark) Color(0xFF3B2220) else Color(0xFFFBE9E7))
        else -> StatusColors(colors.onSurfaceVariant, colors.surfaceVariant)
    }
}

@Composable
internal fun FiveHomeContent(
    status: String,
    query: String,
    response: String,
    busy: Boolean,
    onSpeak: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val state = statusColors(status)
    val accent by animateColorAsState(state.accent, tween(300), label = "상태 색상")
    val tint by animateColorAsState(state.tint, tween(300), label = "상태 배경")

    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier.fillMaxSize().safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            val wide = maxWidth >= 700.dp
            val outerPadding = if (wide) 28.dp else 16.dp
            val robotSize = if (wide) (maxHeight * 0.29f).coerceIn(120.dp, 184.dp) else 124.dp
            val cardHeight = if (wide) (maxHeight * 0.23f).coerceIn(118.dp, 176.dp) else 104.dp
            val stageHeight = if (wide) cardHeight * 2 + 80.dp else 260.dp
            Column(
                modifier = Modifier.widthIn(max = 1440.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(outerPadding),
                verticalArrangement = Arrangement.spacedBy(if (wide) 24.dp else 16.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("FIVE HOME", style = MaterialTheme.typography.headlineSmall)
                    OutlinedButton(
                        onClick = onOpenSettings,
                        enabled = !busy,
                        shape = FiveHomeControlShape,
                        border = BorderStroke(1.dp, colors.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.surfaceVariant,
                            contentColor = colors.onSurface
                        )
                    ) {
                        Icon(painterResource(R.drawable.ic_fivehome_settings), contentDescription = "설정")
                    }
                }

                if (wide) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        VoiceStage(status, busy, accent, tint, robotSize, Modifier.weight(0.40f).heightIn(min = stageHeight))
                        VoiceResults(query, response, busy, accent, cardHeight, onSpeak, Modifier.weight(0.60f))
                    }
                } else {
                    VoiceStage(status, busy, accent, tint, robotSize, Modifier.fillMaxWidth().heightIn(min = stageHeight))
                    VoiceResults(query, response, busy, accent, cardHeight, onSpeak, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun VoiceStage(
    status: String,
    busy: Boolean,
    accent: Color,
    tint: Color,
    robotSize: Dp,
    modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = StageShape,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outline)
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically)
        ) {
            RobotAvatar(robotMoodFor(status), robotSize)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = tint,
                border = BorderStroke(1.dp, lerp(colors.outline, accent, 0.45f))
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = accent, strokeWidth = 2.dp)
                    } else {
                        Box(Modifier.size(8.dp).background(accent, CircleShape))
                    }
                    Text(status, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun VoiceResults(
    query: String,
    response: String,
    busy: Boolean,
    accent: Color,
    cardHeight: Dp,
    onSpeak: () -> Unit,
    modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ResultCard("들은 말", query.ifBlank { "아직 입력된 음성이 없어요." }, cardHeight)
        ResultCard("AI 응답", response, cardHeight, border = lerp(colors.outline, accent, 0.45f))
        Button(
            onClick = onSpeak,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = FiveHomeControlShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
                disabledContainerColor = colors.surfaceVariant,
                disabledContentColor = colors.onSurfaceVariant
            )
        ) {
            Text("말하기", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ResultCard(
    label: String,
    content: String,
    minHeight: Dp,
    border: Color = MaterialTheme.colorScheme.outline
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight),
        shape = FiveHomeCardShape,
        color = colors.surface,
        border = BorderStroke(1.dp, border)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(content, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
