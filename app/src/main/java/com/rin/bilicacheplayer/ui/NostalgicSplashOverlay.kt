package com.rin.bilicacheplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rin.bilicacheplayer.R
import kotlinx.coroutines.launch

@Composable
fun NostalgicSplashOverlay(visible: Boolean) {
    val artScale = remember { Animatable(0.97f) }
    val artAlpha = remember { Animatable(0.88f) }

    LaunchedEffect(Unit) {
        launch {
            artScale.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
            )
        }
        launch {
            artAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
            )
        }
    }

    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(animationSpec = tween(durationMillis = 360))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
                .pointerInput(Unit) {
                    // Consume touches while visible so taps don't leak to library underneath
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent()
                        }
                    }
                }
        ) {
            Image(
                painter = painterResource(id = R.drawable.splash_2233_cheers),
                contentDescription = "2233",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 72.dp)
                    .fillMaxWidth(0.74f)
                    .widthIn(max = 310.dp)
                    .graphicsLayer {
                        val s = artScale.value
                        scaleX = s
                        scaleY = s
                        alpha = artAlpha.value
                    }
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 34.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MiniBiliPinkTvIcon(
                        modifier = Modifier.size(width = 30.dp, height = 26.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Danmaku All Clear",
                        color = Color(0xFFFB7299),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Bili Nostalgic Offline Cache Player",
                    color = Color(0xFF9EA3AD),
                    fontSize = 11.sp,
                    letterSpacing = 1.0.sp
                )
            }
        }
    }
}

@Composable
private fun MiniBiliPinkTvIcon(modifier: Modifier = Modifier) {
    val pink = Color(0xFFFB7299)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f

        // Twin antennae
        drawLine(
            color = pink,
            start = Offset(w * 0.37f, h * 0.27f),
            end = Offset(w * 0.24f, h * 0.07f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = pink,
            start = Offset(w * 0.63f, h * 0.27f),
            end = Offset(w * 0.76f, h * 0.07f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )

        // Rounded TV frame
        val boxTop = h * 0.26f
        val boxH = h * 0.65f
        val boxLeft = w * 0.07f
        val boxW = w * 0.86f
        drawRoundRect(
            color = pink,
            topLeft = Offset(boxLeft, boxTop),
            size = Size(boxW, boxH),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = Stroke(width = strokeW, join = StrokeJoin.Round)
        )

        // Left & right droopy brows
        drawLine(
            color = pink,
            start = Offset(w * 0.27f, h * 0.56f),
            end = Offset(w * 0.40f, h * 0.48f),
            strokeWidth = strokeW * 0.85f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = pink,
            start = Offset(w * 0.60f, h * 0.48f),
            end = Offset(w * 0.73f, h * 0.56f),
            strokeWidth = strokeW * 0.85f,
            cap = StrokeCap.Round
        )

        // Small w mouth
        val mouthPath = Path().apply {
            moveTo(w * 0.37f, h * 0.63f)
            cubicTo(
                w * 0.37f, h * 0.78f,
                w * 0.49f, h * 0.78f,
                w * 0.50f, h * 0.66f
            )
            cubicTo(
                w * 0.51f, h * 0.78f,
                w * 0.63f, h * 0.78f,
                w * 0.63f, h * 0.63f
            )
        }
        drawPath(
            path = mouthPath,
            color = pink,
            style = Stroke(
                width = strokeW * 0.82f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}
