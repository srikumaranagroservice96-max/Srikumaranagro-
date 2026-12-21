package com.example.ui.screens

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.model.AppLanguage
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.isReducedMotionEnabled
import com.example.ui.theme.DeepObsidianForest
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.LuminousEmerald
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.MidnightEmerald
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class AmbientOrb(
    val xFrac: Float,
    val yFrac: Float,
    val rDp: Float,
    val alpha: Float,
    val phase: Float,
    val depth: Float,
)

/**
 * Next-Generation Holographic Landing Page
 * - Rotating holographic orbital halo behind the brand emblem
 * - Deep emerald gradient, midnight black accents, flowing energy waves, floating 3D particles
 * - Optional subtle device-tilt parallax (lifecycle-safe, disabled when reduced motion enabled)
 * - Liquid-glass FARMER LOGIN & ADMIN LOGIN buttons with emerald edge lighting & energy ripple
 * - Coordinated emerald particle dissolve transition into the login panel
 */
@Composable
fun LandingScreen(
    language: AppLanguage,
    onToggleLanguage: () -> Unit,
    onFarmerLogin: () -> Unit,
    onAdminLogin: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val reducedMotion = remember { isReducedMotionEnabled(context) }
    val scope = rememberCoroutineScope()

    val orbs = remember {
        val rng = Random(9620)
        List(44) {
            AmbientOrb(
                xFrac = rng.nextFloat(),
                yFrac = rng.nextFloat(),
                rDp = 1.2f + rng.nextFloat() * 3.8f,
                alpha = 0.16f + rng.nextFloat() * 0.42f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                depth = 0.4f + rng.nextFloat() * 0.9f,
            )
        }
    }

    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }
    var isTransitioning by remember { mutableStateOf(false) }

    DisposableEffect(context, lifecycleOwner, reducedMotion) {
        if (reducedMotion) return@DisposableEffect onDispose {}
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null) return
                tiltX = (tiltX * 0.88f) + ((event.values[0] / 9.8f).coerceIn(-0.6f, 0.6f) * 0.12f)
                tiltY = (tiltY * 0.88f) + (((event.values[1] - 4f) / 9.8f).coerceIn(-0.6f, 0.6f) * 0.12f)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && accel != null) {
                try { sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI) } catch (_: Exception) {}
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                try { sm?.unregisterListener(listener) } catch (_: Exception) {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        if (accel != null && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            try { sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI) } catch (_: Exception) {}
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            try { sm?.unregisterListener(listener) } catch (_: Exception) {}
        }
    }

    // Coordinated entrance & emerald-particle login dissolve driver
    val heroAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val heroY = remember { Animatable(if (reducedMotion) 0f else 28f) }
    val actionsAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val actionsY = remember { Animatable(if (reducedMotion) 0f else 36f) }
    val exitDissolve = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        if (reducedMotion) return@LaunchedEffect
        launch { heroAlpha.animateTo(1f, tween(620, easing = FastOutSlowInEasing)) }
        launch { heroY.animateTo(0f, tween(620, easing = FastOutSlowInEasing)) }
        launch { actionsAlpha.animateTo(1f, tween(660, delayMillis = 140, easing = FastOutSlowInEasing)) }
        launch { actionsY.animateTo(0f, tween(660, delayMillis = 140, easing = FastOutSlowInEasing)) }
    }

    fun triggerLoginTransition(destination: () -> Unit) {
        if (isTransitioning) return
        if (reducedMotion) {
            destination()
            return
        }
        isTransitioning = true
        scope.launch {
            exitDissolve.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
            destination()
        }
    }

    val drift = if (reducedMotion) {
        0f
    } else {
        val inf = rememberInfiniteTransition(label = "landing_hologram")
        val value by inf.animateFloat(
            initialValue = 0f,
            targetValue = 2f * PI.toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 16000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "landing_drift",
        )
        value
    }

    val ex = exitDissolve.value

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Black, MidnightEmerald, DeepObsidianForest, ForestGreenDark),
                ),
            ),
    ) {
        // Living emerald energy waves, ambient spotlight & particles converging on login tap
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pxShift = -tiltX * 28f
            val pyShift = tiltY * 22f
            val cx = size.width * 0.5f
            val cy = size.height * 0.48f

            val glow1 = Offset(size.width * 0.25f + pxShift, size.height * 0.20f + pyShift)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(EmeraldBright.copy(alpha = 0.24f + 0.16f * ex), Color.Transparent),
                    center = glow1,
                    radius = size.minDimension * 0.88f,
                ),
                center = glow1,
                radius = size.minDimension * 0.88f,
            )
            val glow2 = Offset(size.width * 0.82f - pxShift * 0.7f, size.height * 0.74f - pyShift * 0.7f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(EmeraldAccent.copy(alpha = 0.20f), Color.Transparent),
                    center = glow2,
                    radius = size.minDimension * 0.78f,
                ),
                center = glow2,
                radius = size.minDimension * 0.78f,
            )

            // Elegant flowing energy contour waves
            val waveStroke = Stroke(width = 1.6f, cap = StrokeCap.Round)
            for (i in 0..4) {
                val yBase = size.height * (0.48f + i * 0.095f) + pyShift * 0.35f
                val phase = drift + i * 0.92f
                val wavePath = Path().apply {
                    moveTo(-30f, yBase + sin(phase) * 24f)
                    cubicTo(
                        size.width * 0.32f, yBase - 42f + cos(phase) * 20f,
                        size.width * 0.68f, yBase + 46f + sin(phase * 1.1f) * 22f,
                        size.width + 30f, yBase - cos(phase) * 18f,
                    )
                }
                drawPath(
                    path = wavePath,
                    color = EmeraldGlow.copy(alpha = (0.08f + i * 0.014f) * (1f - ex * 0.5f)),
                    style = waveStroke,
                )
            }

            // Floating 3D-depth particles converging smoothly toward the login panel center on tap
            for (orb in orbs) {
                val baseOx = (orb.xFrac * size.width) + cos(drift + orb.phase) * 14f + pxShift * orb.depth
                val baseOy = (orb.yFrac * size.height) + sin(drift + orb.phase) * 18f + pyShift * orb.depth
                val ox = baseOx + (cx - baseOx) * ex * 0.78f
                val oy = baseOy + (cy - baseOy) * ex * 0.78f
                val glowR = orb.rDp.dp.toPx() * (1f + ex * 0.65f)
                drawCircle(
                    color = (if (orb.depth > 0.95f) MetallicSilver else LuminousEmerald)
                        .copy(alpha = (orb.alpha + ex * 0.35f).coerceIn(0f, 1f)),
                    radius = glowR,
                    center = Offset(ox, oy),
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .graphicsLayer {
                    alpha = 1f - ex
                    scaleX = 1f - ex * 0.06f
                    scaleY = 1f - ex * 0.06f
                },
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
            ) {
                Text(
                    text = "NEXT-GEN AGRO",
                    fontSize = 11.sp,
                    letterSpacing = 2.6.sp,
                    color = LuminousEmerald.copy(alpha = 0.9f),
                    fontWeight = FontWeight.SemiBold,
                )
                LanguageTogglePill(
                    language = language,
                    onToggle = onToggleLanguage,
                    onDarkBackground = true,
                )
            }

            Spacer(modifier = Modifier.weight(1f, fill = true).height(42.dp))

            // Holographic Animated Brand Centerpiece with 3D Tilt Depth
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .graphicsLayer {
                        alpha = heroAlpha.value
                        translationY = heroY.value
                        rotationY = -tiltX * 9f
                        rotationX = tiltY * 7f
                        cameraDistance = 12f * density
                    },
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(168.dp)) {
                    // Rotating holographic ring centerpiece behind brand emblem
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val outerR = size.minDimension * 0.45f

                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(EmeraldGlow.copy(alpha = 0.34f), Color.Transparent),
                                center = Offset(cx, cy),
                                radius = size.minDimension * 0.5f,
                            ),
                            center = Offset(cx, cy),
                            radius = size.minDimension * 0.5f,
                        )
                        val deg = (drift / (2f * PI.toFloat())) * 360f
                        rotate(degrees = deg, pivot = Offset(cx, cy)) {
                            drawCircle(
                                color = LuminousEmerald.copy(alpha = 0.25f),
                                radius = outerR,
                                center = Offset(cx, cy),
                                style = Stroke(width = 1.4f),
                            )
                            drawArc(
                                color = LuminousEmerald.copy(alpha = 0.85f),
                                startAngle = 0f,
                                sweepAngle = 82f,
                                useCenter = false,
                                topLeft = Offset(cx - outerR, cy - outerR),
                                size = Size(outerR * 2f, outerR * 2f),
                                style = Stroke(width = 2.6f, cap = StrokeCap.Round),
                            )
                            drawArc(
                                color = MetallicSilver.copy(alpha = 0.65f),
                                startAngle = 190f,
                                sweepAngle = 60f,
                                useCenter = false,
                                topLeft = Offset(cx - outerR, cy - outerR),
                                size = Size(outerR * 2f, outerR * 2f),
                                style = Stroke(width = 2.0f, cap = StrokeCap.Round),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = ForestGreenDark,
                        border = BorderStroke(1.6.dp, LuminousEmerald.copy(alpha = 0.68f)),
                        shadowElevation = 22.dp,
                        modifier = Modifier.size(100.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_skas_emblem),
                            contentDescription = "Sri Kumaran Agro Service Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = "SRI KUMARAN\nAGRO SERVICE",
                    fontSize = 31.sp,
                    lineHeight = 38.sp,
                    letterSpacing = 2.8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MetallicSilver,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "SMART AGRICULTURE.\nTRUSTED SERVICE.\nBETTER FARMING.",
                    fontSize = 13.sp,
                    lineHeight = 22.sp,
                    letterSpacing = 2.6.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LuminousEmerald,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.weight(1f, fill = true).height(40.dp))

            // Holographic Liquid-Glass Action Dock
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color.White.copy(alpha = 0.06f),
                border = BorderStroke(1.dp, LuminousEmerald.copy(alpha = 0.30f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .graphicsLayer {
                        alpha = actionsAlpha.value
                        translationY = actionsY.value
                    },
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(20.dp),
                ) {
                    LiquidGlassButton(
                        text = "FARMER LOGIN",
                        leadingIcon = Icons.Rounded.PhoneAndroid,
                        primary = true,
                        onClick = { triggerLoginTransition(onFarmerLogin) },
                        modifier = Modifier.fillMaxWidth().testTag("landing_farmer_login_btn"),
                    )
                    LiquidGlassButton(
                        text = "ADMIN LOGIN",
                        leadingIcon = Icons.Rounded.AdminPanelSettings,
                        primary = false,
                        onClick = { triggerLoginTransition(onAdminLogin) },
                        modifier = Modifier.fillMaxWidth().testTag("landing_admin_login_btn"),
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Secured by Supabase PostgreSQL",
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                color = Color.White.copy(alpha = 0.58f),
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * Liquid-glass button with luminous emerald edge lighting, energy ripple, and tactile press depth.
 */
@Composable
private fun LiquidGlassButton(
    text: String,
    leadingIcon: ImageVector,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.968f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "liquid_glass_scale",
    )
    val shape = RoundedCornerShape(18.dp)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (primary) 14.dp else 4.dp,
                shape = shape,
                ambientColor = EmeraldAccent.copy(alpha = if (primary) 0.45f else 0.16f),
                spotColor = LuminousEmerald.copy(alpha = if (primary) 0.52f else 0.22f),
            )
            .clip(shape)
            .background(
                if (primary) {
                    Brush.horizontalGradient(listOf(ForestGreen, EmeraldAccent, EmeraldBright))
                } else {
                    Brush.horizontalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.12f),
                            EmeraldBright.copy(alpha = 0.14f),
                            Color.White.copy(alpha = 0.08f),
                        ),
                    )
                },
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = LuminousEmerald.copy(alpha = 0.36f)),
                onClick = onClick,
            ),
    ) {
        Surface(
            shape = shape,
            color = Color.Transparent,
            border = BorderStroke(
                width = 1.2.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        LuminousEmerald.copy(alpha = if (primary) 0.78f else 0.42f),
                        Color.White.copy(alpha = if (primary) 0.46f else 0.26f),
                        LuminousEmerald.copy(alpha = if (primary) 0.72f else 0.38f),
                    ),
                ),
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (primary) Color.White else LuminousEmerald,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = text,
                    fontSize = 14.sp,
                    letterSpacing = 1.8.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (primary) Color.White else MetallicSilver,
                    maxLines = 1,
                )
            }
        }
    }
}
