package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.LocalMomoAccent
import com.example.ui.theme.LocalSaarthiExtras
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class MomoExpression(val badgeLabel: String) {
    IDLE("Ready"),
    THINKING("Thinking…"),
    LISTENING("Listening…"),
    SPEAKING("Speaking…"),
    WORKING("Working…"),
    CELEBRATE("Done!"),
    ERROR("Oops!"),
}

/**
 * Pure priority resolver mapping real live app state to Momo's expression.
 */
fun resolveMomoExpression(
    isWorking: Boolean = false,
    isThinking: Boolean = false,
    isListening: Boolean = false,
    isSpeaking: Boolean = false,
    hasError: Boolean = false,
    justCompleted: Boolean = false,
): MomoExpression = when {
    hasError -> MomoExpression.ERROR
    isWorking -> MomoExpression.WORKING
    isListening -> MomoExpression.LISTENING
    isSpeaking -> MomoExpression.SPEAKING
    isThinking -> MomoExpression.THINKING
    justCompleted -> MomoExpression.CELEBRATE
    else -> MomoExpression.IDLE
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MomoMascot(
    gender: String = "boy",
    style: String = "3d",
    activityLevel: String = "normal",
    size: Dp = 128.dp,
    moodText: String? = null,
    showBubbles: Boolean = true,
    funLinesEnabled: Boolean = true,
    expression: MomoExpression = MomoExpression.IDLE,
    interactive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val drawableRes = remember(gender, style) {
        when {
            style == "3d" -> R.drawable.img_momo_3d_porcelain
            gender == "girl" -> R.drawable.img_momo_girl_2d
            else -> R.drawable.img_momo_boy_2d
        }
    }

    val previewPainter = if (LocalInspectionMode.current) painterResource(drawableRes) else null
    val infinite = rememberInfiniteTransition(label = "momo_motion")

    val breathTarget = when (expression) {
        MomoExpression.LISTENING -> 1.07f
        MomoExpression.SPEAKING -> 1.08f
        MomoExpression.WORKING -> 1.06f
        MomoExpression.CELEBRATE -> 1.11f
        MomoExpression.THINKING -> 1.03f
        MomoExpression.ERROR -> 0.98f
        MomoExpression.IDLE -> when (activityLevel) {
            "calm" -> 1f
            "playful" -> 1.06f
            else -> 1.03f
        }
    }
    val breathDuration = when (expression) {
        MomoExpression.SPEAKING -> 420
        MomoExpression.LISTENING -> 720
        MomoExpression.WORKING -> 640
        MomoExpression.CELEBRATE -> 480
        MomoExpression.ERROR -> 320
        MomoExpression.THINKING -> 1200
        MomoExpression.IDLE -> if (activityLevel == "playful") 1100 else 1900
    }
    val breathing by infinite.animateFloat(
        initialValue = if (expression == MomoExpression.SPEAKING) 0.96f else 1f,
        targetValue = breathTarget,
        animationSpec = infiniteRepeatable(
            animation = tween(breathDuration, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )

    val tiltDeg by infinite.animateFloat(
        initialValue = when (expression) {
            MomoExpression.THINKING -> -7f
            MomoExpression.ERROR -> -5f
            MomoExpression.CELEBRATE -> -6f
            MomoExpression.WORKING -> -3f
            MomoExpression.IDLE -> when (activityLevel) {
                "playful" -> -4f
                "normal" -> -1.5f
                else -> 0f
            }
            else -> -1.5f
        },
        targetValue = when (expression) {
            MomoExpression.THINKING -> 4f
            MomoExpression.ERROR -> 5f
            MomoExpression.CELEBRATE -> 6f
            MomoExpression.WORKING -> 3f
            MomoExpression.IDLE -> when (activityLevel) {
                "playful" -> 4f
                "normal" -> 1.5f
                else -> 0f
            }
            else -> 1.5f
        },
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (expression) {
                    MomoExpression.ERROR -> 220
                    MomoExpression.CELEBRATE -> 360
                    MomoExpression.THINKING -> 1700
                    else -> if (activityLevel == "playful") 1400 else 2800
                },
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "tilt",
    )

    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (expression == MomoExpression.WORKING) 1400 else 2800,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbit",
    )

    val rippleProgress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ripple",
    )

    val hopOffset by infinite.animateFloat(
        initialValue = 0f,
        targetValue = if (expression == MomoExpression.CELEBRATE) -8f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hop",
    )

    // Natural gentle blink every ~3.4s while IDLE
    var isBlinking by remember { mutableStateOf(false) }
    LaunchedEffect(expression) {
        isBlinking = false
        if (expression == MomoExpression.IDLE) {
            while (true) {
                delay(3_200L)
                isBlinking = true
                delay(150L)
                isBlinking = false
            }
        }
    }

    var tapCount by remember { mutableIntStateOf(0) }
    var petCount by remember { mutableIntStateOf(0) }
    var reactionText by remember { mutableStateOf<String?>(null) }
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(tapCount) {
        if (tapCount > 0) {
            reactionText = when {
                tapCount % 5 == 0 -> "Whoa, I'm dizzy!"
                tapCount % 3 == 0 -> "That tickles!"
                tapCount % 2 == 0 -> "Ready to help!"
                else -> "Hehe!"
            }
            delay(1700)
            reactionText = null
        }
    }

    LaunchedEffect(petCount) {
        if (petCount > 0) {
            reactionText = if (petCount % 2 == 0) "Aww, purr… so cozy!" else "Thanks for the pet!"
            delay(1900)
            reactionText = null
        }
    }

    val momoAccent = LocalMomoAccent.current
    val goldAccent = momoAccent.ringColor
    val goldBright = momoAccent.glowColor
    val micTerracotta = Color(0xFFD95B38)
    val errorCoral = Color(0xFFFF9285)
    val ringColor = when (expression) {
        MomoExpression.LISTENING -> micTerracotta
        MomoExpression.SPEAKING -> goldBright
        MomoExpression.WORKING -> goldAccent
        MomoExpression.THINKING -> goldAccent.copy(alpha = 0.85f)
        MomoExpression.CELEBRATE -> Color(0xFFFFD166)
        MomoExpression.ERROR -> errorCoral
        MomoExpression.IDLE -> LocalSaarthiExtras.current.accent.copy(alpha = 0.65f)
    }

    val displayBubble = if (showBubbles) {
        reactionText ?: moodText?.takeIf { funLinesEnabled || reactionText != null }
            ?: if (expression != MomoExpression.IDLE) expression.badgeLabel else null
    } else null

    val outerSize = size + if (size >= 80.dp) 18.dp else 8.dp
    val clickModifier = if (interactive) {
        Modifier.combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                tapCount++
            },
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                petCount++
            },
        )
    } else Modifier

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = !displayBubble.isNullOrBlank(),
            enter = fadeIn() + scaleIn(spring(dampingRatio = 0.65f)),
            exit = fadeOut(),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .padding(bottom = 8.dp)
                    .border(1.dp, ringColor.copy(alpha = 0.55f), RoundedCornerShape(16.dp)),
            ) {
                Text(
                    text = displayBubble.orEmpty(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(outerSize)
                .then(clickModifier)
                .testTag("momo_mascot"),
            contentAlignment = Alignment.Center,
        ) {
            // Animated expression aura / ripples / orbiting sparkles
            Canvas(modifier = Modifier.size(outerSize)) {
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                val baseR = this.size.minDimension / 2f - 4f

                when (expression) {
                    MomoExpression.LISTENING -> {
                        val r1 = baseR * (0.82f + 0.24f * rippleProgress)
                        val r2 = baseR * (0.82f + 0.24f * ((rippleProgress + 0.5f) % 1f))
                        drawCircle(
                            color = micTerracotta.copy(alpha = (1f - rippleProgress) * 0.65f),
                            radius = r1,
                            center = Offset(cx, cy),
                            style = Stroke(width = (3.dp).toPx()),
                        )
                        drawCircle(
                            color = goldBright.copy(alpha = (1f - ((rippleProgress + 0.5f) % 1f)) * 0.45f),
                            radius = r2,
                            center = Offset(cx, cy),
                            style = Stroke(width = (2.dp).toPx()),
                        )
                    }

                    MomoExpression.SPEAKING -> {
                        val pulseR = baseR * (0.90f + 0.12f * (breathing - 0.96f) / 0.12f)
                        drawCircle(
                            color = goldBright.copy(alpha = 0.55f),
                            radius = pulseR,
                            center = Offset(cx, cy),
                            style = Stroke(width = (3.dp).toPx()),
                        )
                    }

                    MomoExpression.WORKING -> {
                        val strokeW = (3.dp).toPx()
                        drawArc(
                            color = goldBright,
                            startAngle = orbitAngle,
                            sweepAngle = 110f,
                            useCenter = false,
                            topLeft = Offset(cx - baseR, cy - baseR),
                            size = Size(baseR * 2, baseR * 2),
                            style = Stroke(width = strokeW, cap = StrokeCap.Round),
                        )
                        val rad = orbitAngle * PI / 180.0
                        drawCircle(
                            color = goldBright,
                            radius = (3.5.dp).toPx(),
                            center = Offset(cx + baseR * cos(rad).toFloat(), cy + baseR * sin(rad).toFloat()),
                        )
                    }

                    MomoExpression.THINKING -> {
                        for (i in 0 until 3) {
                            val ang = (orbitAngle + i * 120f) * PI / 180.0
                            val dotR = if (i == 0) (3.5.dp).toPx() else (2.4.dp).toPx()
                            drawCircle(
                                color = goldBright.copy(alpha = 0.45f + (if (i == 0) 0.5f else 0.15f)),
                                radius = dotR,
                                center = Offset(cx + baseR * cos(ang).toFloat(), cy + baseR * sin(ang).toFloat()),
                            )
                        }
                    }

                    MomoExpression.CELEBRATE -> {
                        for (i in 0 until 6) {
                            val ang = (orbitAngle * 0.5f + i * 60f) * PI / 180.0
                            val dist = baseR * (0.86f + 0.14f * rippleProgress)
                            drawCircle(
                                color = if (i % 2 == 0) Color(0xFFFFD166) else goldBright,
                                radius = ((1f - rippleProgress * 0.5f) * 3.5f).dp.toPx(),
                                center = Offset(cx + dist * cos(ang).toFloat(), cy + dist * sin(ang).toFloat()),
                            )
                        }
                    }

                    MomoExpression.ERROR -> {
                        drawCircle(
                            color = errorCoral.copy(alpha = 0.65f),
                            radius = baseR * 0.96f,
                            center = Offset(cx, cy),
                            style = Stroke(width = (3.dp).toPx()),
                        )
                    }

                    MomoExpression.IDLE -> Unit
                }
            }

            // Sculpted glossy 3D porcelain-and-gold Momo portrait
            Box(
                modifier = Modifier
                    .size(size)
                    .graphicsLayer {
                        scaleX = breathing
                        scaleY = breathing
                        rotationZ = tiltDeg
                        translationY = hopOffset.dp.toPx()
                    }
                    .clip(CircleShape)
                    .background(Color(0xFF131406))
                    .border(
                        width = if (size >= 64.dp) 2.dp else 1.5.dp,
                        color = ringColor,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = drawableRes,
                    contentDescription = "Momo 3D companion (${expression.badgeLabel})",
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(size)
                        .clip(CircleShape),
                )

                // Soft porcelain blink sheen during IDLE blink pulse
                if (isBlinking && style == "3d") {
                    Canvas(modifier = Modifier.size(size)) {
                        val w = this.size.width
                        val h = this.size.height
                        drawOval(
                            color = Color(0xFFF9EFE4).copy(alpha = 0.90f),
                            topLeft = Offset(w * 0.31f, h * 0.45f),
                            size = Size(w * 0.14f, h * 0.08f),
                        )
                        drawOval(
                            color = Color(0xFFF9EFE4).copy(alpha = 0.90f),
                            topLeft = Offset(w * 0.55f, h * 0.45f),
                            size = Size(w * 0.14f, h * 0.08f),
                        )
                    }
                }
            }
        }
        if (moodText == null && funLinesEnabled && tapCount == 0 && size >= 80.dp) {
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
