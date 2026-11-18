package com.fivehome.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal enum class RobotMood { IDLE, LISTENING, PROCESSING, DONE, ERROR }

/** 화면 상태 문구를 로봇 동작으로 바꾼다. 문구가 바뀌면 여기만 고치면 된다. */
internal fun robotMoodFor(status: String): RobotMood = when (status) {
    "듣는 중" -> RobotMood.LISTENING
    "처리 중" -> RobotMood.PROCESSING
    "적용 완료", "일부 적용" -> RobotMood.DONE
    "확인 필요", "적용 실패", "처리 실패", "인식 실패", "적용 여부 미확인", "마이크 권한 필요" -> RobotMood.ERROR
    else -> RobotMood.IDLE   // 대기 중, 인식 완료 등
}

// 웹 시뮬레이터 색 토큰: --cool(처리·듣기), 흰 바탕 원, --ok(완료), --lamp(확인·실패)
private val RobotTeal = Color(0xFF2F74B5)
private val RobotMint = Color(0xF2FFFFFF)
private val RobotGreen = Color(0xFF2B8A57)
private val RobotAmber = Color(0xFFD98A1E)

@Composable
internal fun RobotAvatar(mood: RobotMood, size: Dp) {
    val loop = rememberInfiniteTransition(label = "robot")
    // 대기: 위아래로 둥실
    val float by loop.animateFloat(
        -1f, 1f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "float"
    )
    // 듣는 중: 바깥으로 퍼지는 파동 (0→1 반복)
    val ripple by loop.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "ripple"
    )
    // 처리 중: 테두리 회전 + 고개 갸웃
    val spin by loop.animateFloat(
        0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "spin"
    )
    val tilt by loop.animateFloat(
        -1f, 1f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "tilt"
    )

    // 완료: 한 번 튀어 오르기 / 실패: 한 번 좌우로 흔들기. 2.5초 뒤에는 대기 동작으로 돌아간다.
    val pop = remember { Animatable(1f) }
    val shake = remember { Animatable(0f) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(mood) {
        settled = false
        when (mood) {
            RobotMood.DONE -> {
                pop.snapTo(0.85f)
                pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMediumLow))
            }
            RobotMood.ERROR -> {
                for (x in listOf(10f, -10f, 7f, -7f, 3f, 0f)) shake.animateTo(x, tween(60))
            }
            else -> Unit
        }
        if (mood == RobotMood.DONE || mood == RobotMood.ERROR) {
            delay(2500)
            settled = true
        }
    }
    val active = if (settled) RobotMood.IDLE else mood

    val bob = when (active) {
        RobotMood.IDLE -> float * 5f
        RobotMood.PROCESSING -> float * 2f
        else -> 0f
    }
    val scale = when (active) {
        RobotMood.LISTENING -> 1f + 0.035f * (1f - ripple)
        RobotMood.DONE -> pop.value
        else -> 1f
    }
    val rotation = if (active == RobotMood.PROCESSING) tilt * 5f else 0f

    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            when (active) {
                RobotMood.LISTENING -> for (k in 0..1) {
                    val t = (ripple + k * 0.5f) % 1f
                    drawCircle(RobotTeal.copy(alpha = 0.35f * (1f - t)), radius = r * (0.82f + 0.18f * t), style = Stroke(width = r * 0.05f))
                }
                RobotMood.PROCESSING -> {
                    val stroke = r * 0.06f
                    drawArc(
                        RobotTeal, startAngle = spin, sweepAngle = 100f, useCenter = false,
                        topLeft = Offset(stroke / 2, stroke / 2), size = Size(r * 2 - stroke, r * 2 - stroke),
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
                RobotMood.DONE -> drawCircle(RobotGreen.copy(alpha = 0.55f), radius = r * 0.97f, style = Stroke(width = r * 0.05f))
                RobotMood.ERROR -> drawCircle(RobotAmber.copy(alpha = 0.6f), radius = r * 0.97f, style = Stroke(width = r * 0.05f))
                RobotMood.IDLE -> Unit
            }
        }
        Box(
            Modifier.size(size * 0.86f).background(RobotMint, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.robot),
                contentDescription = "스마트홈 안내 로봇",
                modifier = Modifier
                    .size(size * 0.74f)
                    .graphicsLayer {
                        translationY = bob * density
                        translationX = shake.value * density
                        scaleX = scale
                        scaleY = scale
                        rotationZ = rotation
                    },
                contentScale = ContentScale.Fit
            )
        }
        if (active == RobotMood.DONE) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(size * 0.24f).background(RobotGreen, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("✓", color = Color.White, fontSize = (size.value * 0.13f).sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
