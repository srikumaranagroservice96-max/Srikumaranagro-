package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.localization.stringsFor
import com.example.data.model.AppLanguage
import com.example.ui.components.BackendStatusBanner
import com.example.ui.components.EmeraldPrimaryButton
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.OutlinedBrandButton
import com.example.ui.components.isReducedMotionEnabled
import com.example.ui.theme.CardBorder
import com.example.ui.theme.DeepObsidianForest
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.LightInputBorder
import com.example.ui.theme.LuminousEmerald
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.MidnightEmerald
import com.example.ui.theme.PrimaryInk
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SageSurface
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.agroLightFieldColors
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.ui.viewmodel.MainUiState
import kotlinx.coroutines.launch

/**
 * Next-Generation Floating Frosted-Glass Farmer Login Card
 * - Farmer OTP Login only (Admin portal lives on the separate Admin Website)
 * - Progressive 6-box luminous emerald OTP indicator (backed by real accessible text field)
 * - Gentle motion for errors (no harsh flashing)
 * - Uses existing real backend OTP & MiniMoth verification (zero mock login)
 */
@Composable
fun AuthScreen(
    uiState: MainUiState,
    onToggleLanguage: () -> Unit,
    onBackToLanding: () -> Unit,
    onSendOtp: (String) -> Unit,
    onVerifyOtp: (String) -> Unit,
    onResetOtp: () -> Unit,
    onCheckOtpStatus: () -> Unit = {},
    onRequestRegistration: (name: String, mobile: String, village: String, district: String) -> Unit,
    onClearMessages: () -> Unit = {},
    onRetryBackendHealth: () -> Unit = {},
) {
    BackHandler(onBack = onBackToLanding)

    val s = stringsFor(uiState.language)
    val context = LocalContext.current
    val reducedMotion = remember { isReducedMotionEnabled(context) }

    var mobile by remember { mutableStateOf(uiState.otpMobile) }
    var otpCode by remember { mutableStateOf("") }
    var showRegDialog by remember { mutableStateOf(false) }
    var regInitialMobile by remember { mutableStateOf("") }

    // Holographic glass-card entrance & finite incoming particle stream (stops cleanly after arrival)
    val logoAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val cardAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val cardScale = remember { Animatable(if (reducedMotion) 1f else 0.90f) }
    val cardOffsetY = remember { Animatable(if (reducedMotion) 0f else 64f) }
    val cardTiltX = remember { Animatable(if (reducedMotion) 0f else 9f) }
    val arrivalStream = remember { Animatable(if (reducedMotion) 1f else 0f) }

    val arrivalParticles = remember {
        val rng = kotlin.random.Random(409)
        List(32) {
            Triple(
                rng.nextFloat() * (2f * kotlin.math.PI.toFloat()),
                0.35f + rng.nextFloat() * 0.55f,
                1.4f + rng.nextFloat() * 2.6f,
            )
        }
    }

    LaunchedEffect(Unit) {
        if (reducedMotion) return@LaunchedEffect
        launch { arrivalStream.animateTo(1f, tween(760, easing = FastOutSlowInEasing)) }
        launch { logoAlpha.animateTo(1f, tween(460, delayMillis = 60, easing = FastOutSlowInEasing)) }
        launch { cardAlpha.animateTo(1f, tween(540, delayMillis = 120, easing = FastOutSlowInEasing)) }
        launch { cardScale.animateTo(1f, tween(600, delayMillis = 120, easing = FastOutSlowInEasing)) }
        launch { cardOffsetY.animateTo(0f, tween(600, delayMillis = 120, easing = FastOutSlowInEasing)) }
        launch { cardTiltX.animateTo(0f, tween(620, delayMillis = 120, easing = FastOutSlowInEasing)) }
    }

    val floatOffsetY = if (reducedMotion) {
        0f
    } else {
        val floatAnim = androidx.compose.animation.core.rememberInfiniteTransition(label = "glass_card_float")
        val v by floatAnim.animateFloat(
            initialValue = -3f,
            targetValue = 3f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = tween(durationMillis = 3800, easing = FastOutSlowInEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "glass_card_bob",
        )
        v
    }

    val fieldColors = agroLightFieldColors()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Black, MidnightEmerald, ForestGreenDark, SageSurface),
                ),
            ),
    ) {
        // Volumetric emerald portal backlight & finite incoming particle stream (zero idle GPU drain)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.24f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(EmeraldBright.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = size.minDimension * 0.90f,
                ),
                center = Offset(cx, cy),
                radius = size.minDimension * 0.90f,
            )
            val stream = arrivalStream.value
            if (stream < 0.99f) {
                val maxR = size.minDimension * 0.72f
                val fade = (1f - stream).coerceIn(0f, 1f)
                for ((angle, radFactor, sz) in arrivalParticles) {
                    val dist = maxR * radFactor * (1f - stream * 0.72f)
                    val px = cx + kotlin.math.cos(angle + stream * 1.4f) * dist
                    val py = (size.height * 0.52f) + kotlin.math.sin(angle + stream * 1.4f) * dist * 0.85f
                    drawCircle(
                        color = LuminousEmerald.copy(alpha = 0.65f * fade),
                        radius = sz.dp.toPx(),
                        center = Offset(px, py),
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            // Top controls
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
            ) {
                IconButton(
                    onClick = onBackToLanding,
                    modifier = Modifier.testTag("auth_back_to_landing_btn"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = PureWhite,
                    )
                }
                LanguageTogglePill(
                    language = uiState.language,
                    onToggle = onToggleLanguage,
                    onDarkBackground = true,
                )
            }

            // Logo & Heading
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer { alpha = logoAlpha.value },
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = ForestGreenDark,
                    border = BorderStroke(1.5.dp, LuminousEmerald.copy(alpha = 0.58f)),
                    shadowElevation = 14.dp,
                    modifier = Modifier.size(72.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_skas_emblem),
                        contentDescription = "Sri Kumaran Agro Service Logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)),
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "WELCOME BACK",
                    fontSize = 11.sp,
                    letterSpacing = 2.8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LuminousEmerald,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "SRI KUMARAN AGRO SERVICE",
                    style = MaterialTheme.typography.titleLarge,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold,
                    color = PureWhite,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Your trusted agriculture business platform.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PureWhite.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Solid high-contrast white login card (always readable in light & dark mode)
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = PureWhite,
                contentColor = PrimaryInk,
                border = BorderStroke(1.5.dp, LuminousEmerald.copy(alpha = 0.72f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .graphicsLayer {
                        alpha = cardAlpha.value
                        scaleX = cardScale.value
                        scaleY = cardScale.value
                        translationY = cardOffsetY.value + floatOffsetY
                        rotationX = cardTiltX.value
                        cameraDistance = 14f * density
                    }
                    .shadow(
                        elevation = 22.dp,
                        shape = RoundedCornerShape(28.dp),
                        ambientColor = DeepObsidianForest.copy(alpha = 0.28f),
                        spotColor = EmeraldBright.copy(alpha = 0.26f),
                    ),
            ) {
                Column(modifier = Modifier.padding(22.dp)) {
                    // Subtle specular top accent bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.32f)
                            .height(3.dp)
                            .align(Alignment.CenterHorizontally)
                            .clip(RoundedCornerShape(99.dp))
                            .background(
                                Brush.horizontalGradient(listOf(ForestGreen, EmeraldBright, LuminousEmerald)),
                            ),
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    // Farmer Login only (Admin Portal is hosted separately on the Admin Website)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ForestGreen,
                        contentColor = PureWhite,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("farmer_login_header_pill"),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
                        ) {
                            Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = "Farmer Login",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    val health = uiState.backendHealth
                    val showHealthBanner = !health.isConnected ||
                        health.miniMothConfigured == false ||
                        health.miniMothAvailable == false
                    if (showHealthBanner) {
                        val isChecking = health.status == com.example.data.network.BackendHealthStatus.CHECKING
                        val isErr = health.status == com.example.data.network.BackendHealthStatus.AUTHENTICATION_FAILED ||
                            health.status == com.example.data.network.BackendHealthStatus.NETWORK_ERROR ||
                            health.status == com.example.data.network.BackendHealthStatus.FUNCTION_NOT_DEPLOYED
                        val statusMatrix = if (isChecking) {
                            null
                        } else {
                            fun flag(v: Boolean?, ok: String = "OK", bad: String = "DOWN"): String =
                                when (v) {
                                    true -> ok
                                    false -> bad
                                    null -> "—"
                                }
                            listOf(
                                "Auth: ${flag(health.authHealthy)}",
                                "GraphQL: ${flag(health.graphqlHealthy)}",
                                "DB: ${flag(health.databaseHealthy)}",
                                "Functions: ${flag(health.functionsHealthy, bad = "NOT DEPLOYED")}",
                                "MiniMoth: ${flag(health.miniMothConfigured, ok = "SET", bad = "UNSET")}",
                                "OTP: ${flag(health.miniMothAvailable, ok = "READY", bad = "UNAVAILABLE")}",
                            ).joinToString(" · ")
                        }
                        val bannerTitle = if (health.isConnected && health.miniMothConfigured == false) {
                            if (uiState.language == AppLanguage.TAMIL) "OTP சேவை அமைக்கப்படவில்லை" else "OTP PROVIDER NOT CONFIGURED"
                        } else if (health.isConnected && health.miniMothAvailable == false) {
                            if (uiState.language == AppLanguage.TAMIL) "OTP சேவை கிடைக்கவில்லை" else "OTP PROVIDER UNAVAILABLE"
                        } else {
                            health.title
                        }
                        val bannerBody = when {
                            health.status == com.example.data.network.BackendHealthStatus.CONFIGURATION_MISSING &&
                                uiState.language == AppLanguage.TAMIL &&
                                health.missingSettings.isNotEmpty() ->
                                "அமைப்புகள் தேவை: ${health.missingSettings.joinToString(", ")}"
                            health.isConnected && health.miniMothConfigured == false ->
                                if (uiState.language == AppLanguage.TAMIL) {
                                    "Nhost இணைக்கப்பட்டுள்ளது, ஆனால் MiniMoth API key இன்னும் அமைக்கப்படவில்லை."
                                } else {
                                    "Nhost is online, but MINIMOTH_API_KEY is not configured in Nhost Dashboard Secrets."
                                }
                            health.isConnected && health.miniMothAvailable == false ->
                                if (uiState.language == AppLanguage.TAMIL) {
                                    "Nhost இணைக்கப்பட்டுள்ளது, ஆனால் MiniMoth OTP சேவை தற்போது பதிலளிக்கவில்லை."
                                } else {
                                    "Nhost is online, but the MiniMoth OTP provider is currently unreachable."
                                }
                            else -> health.detail
                        }
                        BackendStatusBanner(
                            title = bannerTitle,
                            body = bannerBody,
                            isChecking = isChecking,
                            isError = isErr,
                            statusDetail = statusMatrix,
                            onRetry = onRetryBackendHealth,
                            retryLabel = if (uiState.language == AppLanguage.TAMIL) "மீண்டும் முயற்சி" else "Retry Check",
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Gentle error & status surfaces (no flashing)
                    AnimatedVisibility(
                        visible = !uiState.errorMessage.isNullOrBlank(),
                        enter = fadeIn(tween(240)) + slideInVertically(tween(240)) { -12 },
                        exit = fadeOut(tween(180)),
                    ) {
                        val rawError = uiState.errorMessage.orEmpty()
                        val displayError = localizeOtpMessage(rawError, uiState.language)
                        val isUnregisteredError = isUnregisteredMobileError(rawError)
                        val isTamilErr = uiState.language == AppLanguage.TAMIL
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StatusDueBg,
                            border = BorderStroke(1.dp, StatusDueText.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = displayError,
                                    color = StatusDueText,
                                    fontWeight = FontWeight.Medium,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (isUnregisteredError) {
                                    TextButton(
                                        onClick = {
                                            regInitialMobile = mobile
                                            onClearMessages()
                                            showRegDialog = true
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .padding(top = 4.dp)
                                            .testTag("error_request_registration_button"),
                                    ) {
                                        Text(
                                            text = if (isTamilErr) "புதிய விவசாயி பதிவு கோரிக்கை அனுப்பவும்" else "Request New Farmer Approval",
                                            color = ForestGreenDark,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = !uiState.statusMessage.isNullOrBlank(),
                        enter = fadeIn(tween(240)),
                        exit = fadeOut(tween(180)),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SoftMintContainer,
                            border = BorderStroke(1.dp, ForestGreen.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        ) {
                            Text(
                                text = uiState.statusMessage.orEmpty(),
                                color = ForestGreenDark,
                                fontWeight = FontWeight.Medium,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    Column {
                                OutlinedTextField(
                                    value = mobile,
                                    onValueChange = {
                                        val next = it.filter { c -> c.isDigit() }.take(10)
                                        if (next != mobile && !uiState.errorMessage.isNullOrBlank()) onClearMessages()
                                        mobile = next
                                    },
                                    label = { Text(s.mobileNumber) },
                                    placeholder = { Text(s.mobileHint) },
                                    leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, null, tint = ForestGreen) },
                                    prefix = { Text("+91 ") },
                                    enabled = !uiState.otpSent && !uiState.isLoading,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth().testTag("mobile_input"),
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                if (!uiState.otpSent) {
                                    EmeraldPrimaryButton(
                                        text = s.sendOtp,
                                        isLoading = uiState.isLoading,
                                        enabled = mobile.length == 10,
                                        showSheen = mobile.length == 10,
                                        onClick = { onSendOtp(mobile) },
                                        modifier = Modifier.fillMaxWidth().testTag("send_otp_button"),
                                    )
                                } else {
                                    val isTamil = uiState.language == AppLanguage.TAMIL
                                    Text(
                                        text = if (isTamil) "6 இலக்க OTP குறியீட்டை உள்ளிடவும்" else "Enter 6-Digit OTP",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ForestGreenDark,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LuminousOtpBoxes(
                                        value = otpCode,
                                        onValueChange = {
                                            val next = it.filter { c -> c.isDigit() }.take(6)
                                            if (next != otpCode && !uiState.errorMessage.isNullOrBlank()) onClearMessages()
                                            otpCode = next
                                        },
                                        modifier = Modifier.fillMaxWidth().testTag("otp_input"),
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    val channelLabel = when (uiState.otpChannel?.lowercase()) {
                                        "whatsapp" -> "WhatsApp"
                                        "sms" -> "SMS"
                                        else -> "WhatsApp / SMS"
                                    }
                                    val deliveryLabel = uiState.otpDeliveryStatus
                                        ?.takeIf { it.isNotBlank() }
                                        ?.replace('_', ' ')
                                        ?.replaceFirstChar { it.uppercase() }
                                    Text(
                                        text = when {
                                            deliveryLabel != null && isTamil ->
                                                "சேனல்: $channelLabel • நிலை: $deliveryLabel • 5 நிமிடம் செல்லுபடியாகும்"
                                            deliveryLabel != null ->
                                                "Channel: $channelLabel • Status: $deliveryLabel • Valid 5 min"
                                            isTamil ->
                                                "$channelLabel வழியாக அனுப்பப்பட்டது • 5 நிமிடம் செல்லுபடியாகும்"
                                            else ->
                                                "Code sent via $channelLabel • Valid for 5 minutes"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SecondaryInk,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("otp_delivery_status_text"),
                                    )
                                    if (!uiState.otpId.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            TextButton(
                                                onClick = onCheckOtpStatus,
                                                enabled = !uiState.isCheckingOtpStatus && !uiState.isLoading,
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("check_otp_status_button"),
                                            ) {
                                                Text(
                                                    text = when {
                                                        uiState.isCheckingOtpStatus && isTamil -> "விநியோக நிலையைச் சரிபார்க்கிறது…"
                                                        uiState.isCheckingOtpStatus -> "Checking Delivery Status…"
                                                        isTamil -> "விநியோக நிலையைப் பார்க்க"
                                                        else -> "Check Delivery Status"
                                                    },
                                                    color = if (uiState.isCheckingOtpStatus) SecondaryInk else ForestGreen,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    EmeraldPrimaryButton(
                                        text = if (isTamil) "OTP சரிபார்த்து உள்நுழைய" else "Secure Login",
                                        isLoading = uiState.isLoading,
                                        enabled = otpCode.length == 6,
                                        showSheen = otpCode.length == 6,
                                        onClick = { onVerifyOtp(otpCode) },
                                        modifier = Modifier.fillMaxWidth().testTag("verify_otp_button"),
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        TextButton(onClick = { otpCode = ""; onResetOtp() }) {
                                            Text(if (isTamil) "எண் மாற்று" else "Change Mobile", color = ForestGreen)
                                        }
                                        TextButton(
                                            onClick = { onSendOtp(mobile) },
                                            enabled = uiState.otpResendSeconds == 0 && !uiState.isLoading,
                                        ) {
                                            Text(
                                                text = if (uiState.otpResendSeconds > 0) {
                                                    "${s.resendOtp} (${uiState.otpResendSeconds}s)"
                                                } else {
                                                    s.resendOtp
                                                },
                                                color = if (uiState.otpResendSeconds > 0) SecondaryInk else ForestGreen,
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = s.registrationNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SecondaryInk,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                        OutlinedBrandButton(
                            text = s.requestRegistration,
                            leadingIcon = Icons.Rounded.PersonAdd,
                            onClick = {
                                regInitialMobile = ""
                                onClearMessages()
                                showRegDialog = true
                            },
                            modifier = Modifier.fillMaxWidth().testTag("request_registration_button"),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showRegDialog) {
        FarmerRegistrationDialog(
            language = uiState.language,
            initialMobile = regInitialMobile,
            onDismiss = { showRegDialog = false },
            onSubmit = { name, mob, village, district ->
                onRequestRegistration(name, mob, village, district)
                showRegDialog = false
            },
        )
    }
}

private fun isUnregisteredMobileError(raw: String): Boolean {
    val lower = raw.lowercase()
    return lower.contains("not registered") || lower.contains("பதிவு செய்யப்படவில்லை")
}

private fun localizeOtpMessage(raw: String, language: AppLanguage): String {
    if (language != AppLanguage.TAMIL) return raw
    val lower = raw.lowercase()
    return when {
        lower.contains("பதிவு செய்யப்படவில்லை") || lower.contains("காத்திருக்கிறது") ||
            lower.contains("தவறான") || lower.contains("காலாவதி") ||
            lower.contains("அனுமதி") || lower.contains("நிராகரிக்") ||
            lower.contains("நிறுத்தப்") || lower.contains("முயற்சி") ||
            lower.contains("இணைய") -> raw
        lower.contains("not registered") ->
            "இந்த கைபேசி எண் பதிவு செய்யப்படவில்லை. புதிய விவசாயி அனுமதி கோரிக்கையை சமர்ப்பிக்கவும்."
        lower.contains("pending approval") ->
            "உங்கள் கணக்கு நிர்வாகி அனுமதிக்காக காத்திருக்கிறது. அனுமதி கிடைத்த பின் உள்நுழையலாம்."
        lower.contains("rejected") ->
            "உங்கள் விவசாயி பதிவு கோரிக்கை நிராகரிக்கப்பட்டுள்ளது. ஸ்ரீ குமரன் அக்ரோ சர்வீஸை தொடர்பு கொள்ளவும்."
        lower.contains("inactive") || lower.contains("suspended") ->
            "உங்கள் விவசாயி கணக்கு தற்போது செயல்படவில்லை. ஸ்ரீ குமரன் அக்ரோ சர்வீஸை தொடர்பு கொள்ளவும்."
        lower.contains("expired") ->
            "OTP காலாவதியாகிவிட்டது. புதிய 6 இலக்க OTP குறியீட்டை மீண்டும் கோரவும்."
        lower.contains("invalid otp") || lower.contains("incorrect otp") || lower.contains("wrong otp") ->
            "தவறான OTP குறியீடு. 6 இலக்க குறியீட்டை சரிபார்த்து மீண்டும் முயற்சிக்கவும்."
        lower.contains("too many") || lower.contains("rate limit") || lower.contains("wait ") ->
            "அதிக முயற்சிகள் செய்யப்பட்டுள்ளன. சிறிது நேரம் கழித்து மீண்டும் முயற்சிக்கவும்."
        lower.contains("timeout") || lower.contains("timed out") || lower.contains("unable to reach") ||
            lower.contains("network") || lower.contains("connection") ->
            "இணைய இணைப்பு பிழை அல்லது சேவையகம் பதிலளிக்கவில்லை. மீண்டும் முயற்சிக்கவும்."
        else -> raw
    }
}

/**
 * Progressive 6-box high-contrast OTP input backed by a real BasicTextField
 * so typing, backspace, SMS autofill, and paste all work natively.
 */
@Composable
private fun LuminousOtpBoxes(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        singleLine = true,
        textStyle = TextStyle(color = Color.Transparent),
        cursorBrush = SolidColor(ForestGreen),
        modifier = modifier,
        decorationBox = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                repeat(6) { index ->
                    val char = value.getOrNull(index)
                    val isFilled = char != null
                    val isActive = index == value.length
                    val boxScale by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isFilled) 1.04f else 1f,
                        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                        label = "otp_box_scale_$index",
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isFilled) SoftMintContainer else Color(0xFFF4F9F5),
                        border = BorderStroke(
                            width = if (isActive || isFilled) 2.dp else 1.5.dp,
                            color = when {
                                isActive -> ForestGreen
                                isFilled -> EmeraldAccent
                                else -> LightInputBorder
                            },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .graphicsLayer {
                                scaleX = boxScale
                                scaleY = boxScale
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = char?.toString() ?: if (isActive) "|" else "",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isFilled) ForestGreenDark else ForestGreen,
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun FarmerRegistrationDialog(
    language: AppLanguage,
    initialMobile: String = "",
    onDismiss: () -> Unit,
    onSubmit: (String, String, String, String) -> Unit,
) {
    val s = stringsFor(language)
    val colors = agroLightFieldColors()
    var name by remember { mutableStateOf("") }
    var mob by remember(initialMobile) { mutableStateOf(initialMobile.filter { it.isDigit() }.take(10)) }
    var village by remember { mutableStateOf("") }
    var district by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PureWhite,
        titleContentColor = ForestGreenDark,
        textContentColor = PrimaryInk,
        title = { Text(s.requestRegistration, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(s.fullName) }, singleLine = true, colors = colors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = mob,
                    onValueChange = { mob = it.filter { c -> c.isDigit() }.take(10) },
                    label = { Text(s.mobileNumber) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    colors = colors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(value = village, onValueChange = { village = it }, label = { Text(s.village) }, singleLine = true, colors = colors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text(s.district) }, singleLine = true, colors = colors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(name, mob, village, district) },
                enabled = name.isNotBlank() && mob.length == 10 && village.isNotBlank(),
                colors = agroPrimaryButtonColors(),
            ) {
                Text(s.submit)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel, color = ForestGreenDark) }
        },
    )
}
