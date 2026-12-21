package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.isReducedMotionEnabled
import com.example.ui.theme.DeepObsidianForest
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.LuminousEmerald
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.MidnightEmerald
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class OrbitParticle(
    val theta: Float,
    val phi: Float,
    val radius: Float,
    val speed: Float,
    val sizeDp: Float,
    val trailSpan: Float,
    val alpha: Float,
    val tint: Float,
)

/**
 * Next-Generation Cinematic 3D Holographic & Liquid-Metal Brand Opening (~4.6s finite timeline)
 * Act 1 (0.00–0.28): Black Universe — pitch black, pulsing emerald singularity, orbiting 3D particles with trails
 * Act 2 (0.20–0.56): Liquid Metal Logo Transformation — emerald sphere morphs via flowing chrome fluid into logo
 * Act 3 (0.48–0.76): Holographic Brand Reveal — 3D depth-of-field emergence of SRI KUMARAN / AGRO SERVICE
 * Act 4 (0.70–1.00): Immersive Energy Portal — rotating tilted portal ring opens with particle stream into landing
 */
@Composable
fun BrandOpeningScreen(
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = remember { isReducedMotionEnabled(context) }

    // Pre-allocated 3D orbital particle pool (optimized for 60 FPS on Android phones)
    val particles = remember {
        val rng = Random(202609)
        List(140) {
            OrbitParticle(
                theta = rng.nextFloat() * (2f * PI.toFloat()),
                phi = (rng.nextFloat() - 0.5f) * 1.15f,
                radius = 0.20f + rng.nextFloat() * 0.72f,
                speed = 0.65f + rng.nextFloat() * 1.35f,
                sizeDp = 0.9f + rng.nextFloat() * 2.4f,
                trailSpan = 0.08f + rng.nextFloat() * 0.16f,
                alpha = 0.28f + rng.nextFloat() * 0.68f,
                tint = rng.nextFloat(),
            )
        }
    }

    val timeline = remember { Animatable(if (reducedMotion) 0.72f else 0f) }
    val portalDissolve = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        if (reducedMotion) {
            delay(420L)
            onFinished()
            return@LaunchedEffect
        }
        launch {
            timeline.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 4200, easing = LinearEasing),
            )
        }
        delay(4100L)
        portalDissolve.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        )
        onFinished()
    }

    val t = timeline.value
    fun seg(start: Float, end: Float): Float = ((t - start) / (end - start)).coerceIn(0f, 1f)
    fun easeOutCubic(x: Float): Float = 1f - (1f - x) * (1f - x) * (1f - x)
    fun easeInOutCubic(x: Float): Float =
        if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

    // Act 1: Black Universe & Holographic Energy Field
    val singularityPulse = easeOutCubic(seg(0.00f, 0.16f))
    val fieldOpen = easeOutCubic(seg(0.06f, 0.30f))
    val bgGlow = easeInOutCubic(seg(0.18f, 0.88f))

    // Act 2: Liquid Metal Sphere -> Real Brand Logo
    val sphereGrow = easeOutCubic(seg(0.16f, 0.34f))
    val morphToLogo = easeInOutCubic(seg(0.32f, 0.54f))
    val liquidAlpha = sphereGrow * (1f - easeOutCubic(seg(0.46f, 0.58f)))
    val logoAlpha = easeOutCubic(seg(0.42f, 0.58f))
    val logoScale = 0.78f + 0.22f * easeOutCubic(seg(0.40f, 0.62f))
    val logoTiltY = (1f - easeOutCubic(seg(0.40f, 0.64f))) * -24f
    val logoTiltX = (1f - easeOutCubic(seg(0.40f, 0.64f))) * 10f
    val holoStreak = -0.6f + 2.4f * seg(0.46f, 0.68f)

    // Act 3: Holographic Brand Typography Reveal (subtle depth-of-field convergence)
    val brandAlpha = easeOutCubic(seg(0.54f, 0.72f))
    val brandRise = (1f - easeOutCubic(seg(0.54f, 0.74f))) * 28f
    val dofOffset = (1f - easeOutCubic(seg(0.54f, 0.76f))) * 10f
    val brandSheen = -0.4f + 2.0f * seg(0.60f, 0.84f)
    val brandPerspectiveX = (1f - easeOutCubic(seg(0.54f, 0.76f))) * 18f

    // Act 4: Immersive Rotating Energy Portal & Stream
    val portalOpen = easeInOutCubic(seg(0.68f, 0.98f))
    val portalCameraScale = 1f + 0.22f * easeInOutCubic(seg(0.76f, 1.00f))

    // Pure pitch black transitioning gently into deep emerald universe
    val centerHue = Color(
        red = DeepObsidianForest.red * bgGlow * 0.65f,
        green = DeepObsidianForest.green * bgGlow * 0.92f,
        blue = DeepObsidianForest.blue * bgGlow * 0.78f,
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = portalDissolve.value
                scaleX = portalCameraScale
                scaleY = portalCameraScale
            }
            .background(Color.Black),
    ) {
        // 3D Holographic Universe + Liquid Metal Sphere + Energy Portal Canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.43f
            val minDim = size.minDimension
            val maxR = minDim * 0.58f

            // Deep atmospheric emerald radial wash rising out of pure black
            if (bgGlow > 0.01f) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            centerHue.copy(alpha = 0.78f),
                            MidnightEmerald.copy(alpha = 0.85f * bgGlow),
                            Color.Black,
                        ),
                        center = Offset(cx, cy),
                        radius = size.maxDimension * 0.72f,
                    ),
                )
            }

            // Tiny emerald singularity light pulsing in pitch black
            val pulseWave = 1f + sin(t * 20f).toFloat() * 0.14f
            val coreR = minDim * (0.012f + 0.22f * singularityPulse) * pulseWave
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LuminousEmerald.copy(alpha = 0.85f * singularityPulse * (1f - 0.55f * logoAlpha)),
                        EmeraldBright.copy(alpha = 0.36f * singularityPulse),
                        EmeraldAccent.copy(alpha = 0.12f * fieldOpen),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = coreR.coerceAtLeast(8f),
                ),
                center = Offset(cx, cy),
                radius = coreR.coerceAtLeast(8f),
            )

            // Circular 3D holographic energy field rings
            if (fieldOpen > 0.01f) {
                val baseFieldR = minDim * (0.14f + 0.28f * fieldOpen)
                for (i in 0..2) {
                    val scaleY = 0.34f + i * 0.26f
                    val ringRadius = baseFieldR * (0.72f + i * 0.22f)
                    val angleDeg = (t * (140f - i * 42f)) + i * 48f
                    withTransform({
                        rotate(degrees = angleDeg * 0.18f, pivot = Offset(cx, cy))
                        scale(scaleX = 1f, scaleY = scaleY, pivot = Offset(cx, cy))
                    }) {
                        drawCircle(
                            color = EmeraldGlow.copy(alpha = (0.18f + i * 0.08f) * fieldOpen * (1f - 0.35f * portalOpen)),
                            radius = ringRadius,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.6f + i * 0.4f),
                        )
                        drawArc(
                            color = LuminousEmerald.copy(alpha = 0.62f * fieldOpen * (1f - 0.3f * portalOpen)),
                            startAngle = angleDeg,
                            sweepAngle = 72f + i * 18f,
                            useCenter = false,
                            topLeft = Offset(cx - ringRadius, cy - ringRadius),
                            size = Size(ringRadius * 2f, ringRadius * 2f),
                            style = Stroke(width = 2.4f, cap = StrokeCap.Round),
                        )
                    }
                }
            }

            // Act 2: Flowing Liquid-Metal Emerald Sphere morphing into logo silhouette
            if (liquidAlpha > 0.01f) {
                val baseR = minDim * 0.145f * (0.45f + 0.55f * sphereGrow)
                val morphSettle = 1f - morphToLogo
                val lobes = 44
                val liquidPath = Path()
                for (i in 0..lobes) {
                    val ang = (i.toFloat() / lobes) * 2f * PI.toFloat()
                    val wave1 = sin(ang * 3f + t * 18f) * 14f * morphSettle
                    val wave2 = cos(ang * 5f - t * 14f) * 8f * morphSettle
                    val sqBias = if (morphToLogo > 0f) {
                        // Gently pull circle into rounded-square silhouette matching the brand emblem
                        val c = kotlin.math.abs(cos(ang))
                        val s = kotlin.math.abs(sin(ang))
                        val superEllipse = 1f / (Math.pow((Math.pow(c.toDouble(), 4.2) + Math.pow(s.toDouble(), 4.2)), 1.0 / 4.2)).toFloat()
                        1f + (superEllipse - 1f) * morphToLogo * 0.90f
                    } else 1f
                    val r = (baseR + wave1 + wave2) * sqBias
                    val x = cx + cos(ang) * r
                    val y = cy + sin(ang) * r
                    if (i == 0) liquidPath.moveTo(x, y) else liquidPath.lineTo(x, y)
                }
                liquidPath.close()

                // Dark metallic core with emerald chrome sweep reflection
                drawPath(
                    path = liquidPath,
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            ForestGreenDark,
                            EmeraldBright,
                            MetallicSilver.copy(alpha = 0.92f),
                            EmeraldAccent,
                            DeepObsidianForest,
                            LuminousEmerald,
                            ForestGreenDark,
                        ),
                        center = Offset(cx, cy),
                    ),
                    alpha = liquidAlpha,
                )
                drawPath(
                    path = liquidPath,
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.70f * morphSettle + 0.25f),
                            LuminousEmerald.copy(alpha = 0.42f),
                            Color.Transparent,
                        ),
                        center = Offset(cx - baseR * 0.28f, cy - baseR * 0.30f),
                        radius = baseR * 1.15f,
                    ),
                    alpha = liquidAlpha,
                )
                drawPath(
                    path = liquidPath,
                    color = LuminousEmerald.copy(alpha = 0.85f * liquidAlpha),
                    style = Stroke(width = 2.6f),
                )
            }

            // Act 4: Large Immersive Rotating Energy Portal behind brand
            if (portalOpen > 0.01f) {
                val portalR = minDim * (0.28f + 0.36f * portalOpen)
                // Soft portal lumen halo
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            EmeraldBright.copy(alpha = 0.16f * portalOpen),
                            LuminousEmerald.copy(alpha = 0.28f * portalOpen),
                            Color.Transparent,
                        ),
                        center = Offset(cx, cy),
                        radius = portalR * 1.24f,
                    ),
                    center = Offset(cx, cy),
                    radius = portalR * 1.24f,
                )
                rotate(degrees = portalOpen * 165f, pivot = Offset(cx, cy)) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                EmeraldGlow.copy(alpha = 0.15f * portalOpen),
                                LuminousEmerald.copy(alpha = 0.85f * portalOpen),
                                MetallicSilver.copy(alpha = 0.55f * portalOpen),
                                EmeraldAccent.copy(alpha = 0.22f * portalOpen),
                                EmeraldGlow.copy(alpha = 0.15f * portalOpen),
                            ),
                            center = Offset(cx, cy),
                        ),
                        radius = portalR,
                        center = Offset(cx, cy),
                        style = Stroke(width = 3.2f + portalOpen * 2.5f),
                    )
                }
                rotate(degrees = -portalOpen * 120f, pivot = Offset(cx, cy)) {
                    drawArc(
                        color = LuminousEmerald.copy(alpha = 0.65f * portalOpen),
                        startAngle = 20f,
                        sweepAngle = 115f,
                        useCenter = false,
                        topLeft = Offset(cx - portalR - 14f, cy - portalR - 14f),
                        size = Size((portalR + 14f) * 2f, (portalR + 14f) * 2f),
                        style = Stroke(width = 2f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = MetallicSilver.copy(alpha = 0.48f * portalOpen),
                        startAngle = 205f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(cx - portalR - 14f, cy - portalR - 14f),
                        size = Size((portalR + 14f) * 2f, (portalR + 14f) * 2f),
                        style = Stroke(width = 1.6f, cap = StrokeCap.Round),
                    )
                }
            }

            // Orbiting 3D particles with luminous emerald trails -> converging -> flowing through portal
            for (p in particles) {
                val angularPos = p.theta + t * p.speed * 3.8f
                val prevAngle = angularPos - p.trailSpan

                val converge = easeInOutCubic(seg(0.26f, 0.50f))
                val portalStream = easeInOutCubic(seg(0.68f, 1.00f))

                val baseDist = maxR * p.radius
                val dist = if (t < 0.68f) {
                    baseDist * (1f - 0.72f * converge) + minDim * 0.08f * converge
                } else {
                    (baseDist * 0.36f) + (portalStream * maxR * (0.95f + p.radius * 0.85f))
                }

                val yDepth = 0.52f + 0.34f * sin(p.phi + t * 2.2f)
                val x = cx + cos(angularPos) * dist
                val y = cy + sin(angularPos) * dist * yDepth

                val prevDist = (dist - if (t >= 0.68f) 18f * portalStream else 0f).coerceAtLeast(4f)
                val tx = cx + cos(prevAngle) * prevDist
                val ty = cy + sin(prevAngle) * prevDist * yDepth

                val particleColor = when {
                    p.tint > 0.72f -> MetallicSilver
                    p.tint > 0.35f -> LuminousEmerald
                    else -> EmeraldGlow
                }
                val visibility = (0.35f + 0.65f * fieldOpen) * p.alpha * (1f - portalStream * 0.25f)

                drawLine(
                    color = particleColor.copy(alpha = (visibility * 0.42f).coerceIn(0f, 1f)),
                    start = Offset(tx, ty),
                    end = Offset(x, y),
                    strokeWidth = p.sizeDp.dp.toPx() * 0.9f,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = particleColor.copy(alpha = visibility.coerceIn(0f, 1f)),
                    radius = p.sizeDp.dp.toPx() * (0.85f + 0.5f * portalStream),
                    center = Offset(x, y),
                )
            }
        }

        // Sharp Real Brand Logo & Floating 3D Holographic Typography
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 28.dp),
        ) {
            // Sharp Brand Emblem emerging from liquid-metal transformation
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.graphicsLayer {
                    alpha = logoAlpha
                    scaleX = logoScale
                    scaleY = logoScale
                    rotationY = logoTiltY
                    rotationX = logoTiltX
                    cameraDistance = 14f * density
                },
            ) {
                Box(
                    modifier = Modifier
                        .size(168.dp)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    LuminousEmerald.copy(alpha = 0.42f * logoAlpha),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = ForestGreenDark,
                    border = BorderStroke(1.8.dp, LuminousEmerald.copy(alpha = 0.72f)),
                    shadowElevation = 24.dp,
                    modifier = Modifier
                        .size(114.dp)
                        .drawWithContent {
                            drawContent()
                            if (holoStreak in -0.55f..1.75f) {
                                val sx = size.width * holoStreak
                                drawRect(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color.White.copy(alpha = 0.46f),
                                            LuminousEmerald.copy(alpha = 0.28f),
                                            Color.Transparent,
                                        ),
                                        start = Offset(sx - size.width * 0.28f, 0f),
                                        end = Offset(sx + size.width * 0.28f, size.height),
                                    ),
                                )
                            }
                        },
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_skas_emblem),
                        contentDescription = "Sri Kumaran Agro Service Logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(30.dp)),
                    )
                }
            }

            Spacer(modifier = Modifier.height(34.dp))

            // Act 3: Holographic Projected Typography with subtle depth-of-field settle
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.graphicsLayer {
                    alpha = brandAlpha
                    translationY = brandRise
                    rotationX = brandPerspectiveX
                    cameraDistance = 12f * density
                },
            ) {
                // Soft emerald chromatic ghost converging into crisp typography (DOF effect)
                if (dofOffset > 0.4f) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .alpha(0.32f * (dofOffset / 10f))
                            .graphicsLayer { translationX = dofOffset },
                    ) {
                        Text(
                            text = "SRI KUMARAN",
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 4.6.sp,
                            color = LuminousEmerald,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.drawWithContent {
                        drawContent()
                        if (brandSheen in -0.4f..1.5f && brandAlpha > 0.3f) {
                            val sx = size.width * brandSheen
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = 0.20f),
                                        LuminousEmerald.copy(alpha = 0.14f),
                                        Color.Transparent,
                                    ),
                                    start = Offset(sx - size.width * 0.2f, 0f),
                                    end = Offset(sx + size.width * 0.2f, size.height),
                                ),
                            )
                        }
                    },
                ) {
                    Text(
                        text = "SRI KUMARAN",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 4.6.sp,
                        color = MetallicSilver,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "AGRO SERVICE",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 6.8.sp,
                        color = EmeraldGlow,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Holographic projection baseline
            Canvas(
                modifier = Modifier
                    .fillMaxWidth(0.62f)
                    .height(3.dp)
                    .alpha(brandAlpha),
            ) {
                val half = (size.width * 0.5f) * brandAlpha
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, EmeraldGlow, MetallicSilver, EmeraldGlow, Color.Transparent),
                    ),
                    start = Offset(size.width * 0.5f - half, size.height * 0.5f),
                    end = Offset(size.width * 0.5f + half, size.height * 0.5f),
                    strokeWidth = 2.6f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
