package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.model.Farmer
import com.example.ui.components.EmeraldPrimaryButton
import com.example.ui.components.LanguageTogglePill
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.LuminousEmerald
import com.example.ui.theme.MidnightEmerald
import com.example.ui.theme.PrimaryInk
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SageSurface
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.agroLightFieldColors

/**
 * New Farmer Profile Completion Screen (shown once after first OTP verification).
 * Preserves the exact Sri Kumaran Agro Service green theme, emblem, and Tamil toggle.
 */
@Composable
fun FarmerProfileCompletionScreen(
    farmer: Farmer,
    language: AppLanguage,
    isLoading: Boolean,
    errorMessage: String?,
    onToggleLanguage: () -> Unit,
    onSubmitProfile: (fullName: String, village: String, district: String, blockTaluk: String, state: String) -> Unit,
    onSignOut: () -> Unit,
) {
    val isTamil = language == AppLanguage.TAMIL
    val fieldColors = agroLightFieldColors()

    var fullName by remember(farmer.id) { mutableStateOf(farmer.fullName) }
    var village by remember(farmer.id) { mutableStateOf(farmer.village) }
    var district by remember(farmer.id) { mutableStateOf(farmer.district) }
    var blockTaluk by remember(farmer.id) { mutableStateOf(farmer.blockTaluk) }
    var state by remember(farmer.id) { mutableStateOf(farmer.state.ifBlank { "Tamil Nadu" }) }

    val canSubmit = fullName.trim().length >= 2 &&
        village.trim().isNotEmpty() &&
        district.trim().isNotEmpty() &&
        blockTaluk.trim().isNotEmpty() &&
        state.trim().isNotEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Black, MidnightEmerald, ForestGreenDark, SageSurface),
                ),
            ),
    ) {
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
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
            ) {
                IconButton(
                    onClick = onSignOut,
                    modifier = Modifier.testTag("profile_completion_signout_btn"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = if (isTamil) "வெளியேறு" else "Sign Out",
                        tint = PureWhite,
                    )
                }
                LanguageTogglePill(
                    language = language,
                    onToggle = onToggleLanguage,
                    onDarkBackground = true,
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ForestGreenDark,
                    border = BorderStroke(1.5.dp, LuminousEmerald.copy(alpha = 0.58f)),
                    modifier = Modifier.size(64.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_skas_emblem),
                        contentDescription = "Sri Kumaran Agro Service Logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)),
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = if (isTamil) "வரவேற்கிறோம்!" else "WELCOME TO SKAS",
                    fontSize = 11.sp,
                    letterSpacing = 2.4.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LuminousEmerald,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isTamil) "உங்கள் சுயவிவரத்தை பூர்த்தி செய்யவும்" else "Complete Your Farmer Profile",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = PureWhite,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isTamil) {
                        "சரிபார்க்கப்பட்ட எண்: ${farmer.phoneE164 ?: farmer.mobileNumber}"
                    } else {
                        "Verified mobile: ${farmer.phoneE164 ?: farmer.mobileNumber}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PureWhite.copy(alpha = 0.90f),
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Surface(
                shape = RoundedCornerShape(26.dp),
                color = PureWhite,
                contentColor = PrimaryInk,
                border = BorderStroke(1.5.dp, LuminousEmerald.copy(alpha = 0.72f)),
                modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(22.dp),
                ) {
                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StatusDueBg,
                            border = BorderStroke(1.dp, StatusDueText.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = errorMessage,
                                color = StatusDueText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text(if (isTamil) "விவசாயி முழு பெயர் *" else "Farmer Full Name *") },
                        leadingIcon = { Icon(Icons.Rounded.Person, null, tint = ForestGreen) },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("complete_profile_name_input"),
                    )

                    OutlinedTextField(
                        value = village,
                        onValueChange = { village = it },
                        label = { Text(if (isTamil) "கிராமம் *" else "Village *") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, null, tint = ForestGreen) },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("complete_profile_village_input"),
                    )

                    OutlinedTextField(
                        value = blockTaluk,
                        onValueChange = { blockTaluk = it },
                        label = { Text(if (isTamil) "வட்டம் / தாலுகா *" else "Block / Taluk *") },
                        leadingIcon = { Icon(Icons.Rounded.Map, null, tint = ForestGreen) },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("complete_profile_block_input"),
                    )

                    OutlinedTextField(
                        value = district,
                        onValueChange = { district = it },
                        label = { Text(if (isTamil) "மாவட்டம் *" else "District *") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, null, tint = ForestGreen) },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("complete_profile_district_input"),
                    )

                    OutlinedTextField(
                        value = state,
                        onValueChange = { state = it },
                        label = { Text(if (isTamil) "மாநிலம் *" else "State *") },
                        leadingIcon = { Icon(Icons.Rounded.Map, null, tint = ForestGreen) },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("complete_profile_state_input"),
                    )

                    Text(
                        text = if (isTamil) {
                            "உங்கள் கணக்கு உடனடியாக திறக்கப்படும். கடன் வசதி மற்றும் சான்றிதழ்களுக்கு நிர்வாகி சரிபார்ப்பு தேவைப்படும்."
                        } else {
                            "You can access your dashboard immediately. Credit limits and official certificates unlock after admin review."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    EmeraldPrimaryButton(
                        text = if (isTamil) "சேமித்து தொடங்கவும்" else "Save & Open Dashboard",
                        isLoading = isLoading,
                        enabled = canSubmit,
                        showSheen = canSubmit,
                        onClick = {
                            onSubmitProfile(
                                fullName.trim(),
                                village.trim(),
                                district.trim(),
                                blockTaluk.trim(),
                                state.trim(),
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("complete_profile_submit_btn"),
                    )
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
