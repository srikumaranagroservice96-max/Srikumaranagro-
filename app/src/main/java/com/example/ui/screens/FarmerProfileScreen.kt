package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.localization.stringsFor
import com.example.data.model.AppLanguage
import com.example.data.model.Farmer
import com.example.ui.components.DetailRow
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.StatusBadge
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.PrimaryInk
import com.example.ui.theme.PureWhite
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.theme.agroLightFieldColors
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter

@Composable
fun FarmerProfileScreen(
    farmer: Farmer,
    uiState: MainUiState,
    onToggleLanguage: () -> Unit,
    onToggleWhatsAppConsent: (Boolean) -> Unit,
    onUpdateProfile: (fullName: String, village: String, district: String, blockTaluk: String, state: String) -> Unit = { _, _, _, _, _ -> },
    onSignOut: () -> Unit,
) {
    val s = stringsFor(uiState.language)
    val isTamil = uiState.language == AppLanguage.TAMIL
    var showEditDialog by remember { mutableStateOf(false) }

    val badgeLabel = when {
        !farmer.isActive && !farmer.isPendingReview -> if (isTamil) "நிறுத்தப்பட்டது" else "Inactive"
        farmer.approvalStatus.equals("new", ignoreCase = true) -> if (isTamil) "புதியது" else "New"
        farmer.isPendingReview -> if (isTamil) "பரிசீலனையில்" else "Pending Review"
        else -> s.active
    }
    val badgeBg = if (farmer.isPendingReview) StatusPartialBg else StatusPaidBg
    val badgeText = if (farmer.isPendingReview) StatusPartialText else StatusPaidText

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text(s.navProfile, style = MaterialTheme.typography.headlineMedium)
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Person, null, tint = ForestGreen, modifier = Modifier.size(32.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(farmer.fullName.ifBlank { if (isTamil) "விவசாயி" else "Farmer" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(farmer.farmerCode, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        StatusBadge(
                            label = badgeLabel,
                            textColor = badgeText,
                            backgroundColor = badgeBg,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(8.dp))
                    DetailRow(s.mobileNumber, farmer.phoneE164 ?: farmer.mobileNumber)
                    DetailRow(s.village, farmer.village.ifBlank { "—" })
                    DetailRow(if (isTamil) "வட்டம் / தாலுகா" else "Block / Taluk", farmer.blockTaluk.ifBlank { "—" })
                    DetailRow(s.district, farmer.district.ifBlank { "—" })
                    DetailRow(if (isTamil) "மாநிலம்" else "State", farmer.state.ifBlank { "—" })
                    DetailRow(s.creditLimit, CurrencyFormatter.formatInr(farmer.creditLimit), boldValue = true)
                    DetailRow(s.outstandingBalance, CurrencyFormatter.formatInr(farmer.outstandingBalance), boldValue = true)
                    if (!farmer.paymentDueDate.isNullOrBlank()) {
                        DetailRow(s.paymentDueDate, farmer.paymentDueDate)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { showEditDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ForestGreen.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("edit_farmer_profile_button"),
                    ) {
                        Icon(Icons.Rounded.Edit, null, tint = ForestGreen, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isTamil) "சுயவிவரத்தைத் திருத்து" else "Edit Profile", color = ForestGreenDark, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Text(s.language, style = MaterialTheme.typography.titleMedium)
                        LanguageTogglePill(language = uiState.language, onToggle = onToggleLanguage)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.whatsappUpdates, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Bills, statements & reminders via WhatsApp",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = farmer.whatsappConsent,
                            onCheckedChange = onToggleWhatsAppConsent,
                            modifier = Modifier.testTag("farmer_whatsapp_consent_switch"),
                        )
                    }
                }
            }
        }

        if (uiState.notifications.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Notifications, null, tint = ForestGreen, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(s.notifications, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
            items(uiState.notifications, key = { it.id }) { notif ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(notif.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(notif.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Button(
                onClick = onSignOut,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("sign_out_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(s.signOut, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showEditDialog) {
        EditFarmerProfileDialog(
            farmer = farmer,
            isTamil = isTamil,
            onDismiss = { showEditDialog = false },
            onSave = { name, village, district, block, state ->
                onUpdateProfile(name, village, district, block, state)
                showEditDialog = false
            },
        )
    }
}

@Composable
private fun EditFarmerProfileDialog(
    farmer: Farmer,
    isTamil: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit,
) {
    val colors = agroLightFieldColors()
    var fullName by remember(farmer.id) { mutableStateOf(farmer.fullName) }
    var village by remember(farmer.id) { mutableStateOf(farmer.village) }
    var blockTaluk by remember(farmer.id) { mutableStateOf(farmer.blockTaluk) }
    var district by remember(farmer.id) { mutableStateOf(farmer.district) }
    var state by remember(farmer.id) { mutableStateOf(farmer.state.ifBlank { "Tamil Nadu" }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PureWhite,
        titleContentColor = ForestGreenDark,
        textContentColor = PrimaryInk,
        title = { Text(if (isTamil) "சுயவிவரத்தைத் திருத்து" else "Edit Farmer Profile", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text(if (isTamil) "முழு பெயர்" else "Full Name") }, singleLine = true, colors = colors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = village, onValueChange = { village = it }, label = { Text(if (isTamil) "கிராமம்" else "Village") }, singleLine = true, colors = colors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = blockTaluk, onValueChange = { blockTaluk = it }, label = { Text(if (isTamil) "வட்டம் / தாலுகா" else "Block / Taluk") }, singleLine = true, colors = colors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text(if (isTamil) "மாவட்டம்" else "District") }, singleLine = true, colors = colors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = state, onValueChange = { state = it }, label = { Text(if (isTamil) "மாநிலம்" else "State") }, singleLine = true, colors = colors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(fullName.trim(), village.trim(), district.trim(), blockTaluk.trim(), state.trim()) },
                enabled = fullName.trim().length >= 2,
                colors = agroPrimaryButtonColors(),
                modifier = Modifier.testTag("save_farmer_profile_button"),
            ) {
                Text(if (isTamil) "சேமி" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isTamil) "ரத்து" else "Cancel", color = ForestGreenDark)
            }
        },
    )
}
