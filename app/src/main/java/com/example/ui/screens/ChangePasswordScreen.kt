package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.components.EmeraldPrimaryButton
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.PrimaryInk
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SageSurface
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.agroLightFieldColors

@Composable
fun ChangePasswordScreen(
    email: String,
    isLoading: Boolean,
    errorMessage: String?,
    onChangePassword: (currentPassword: String, newPassword: String) -> Unit,
    onSignOut: () -> Unit,
) {
    var currentPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirmPwd by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    val fieldColors = agroLightFieldColors()

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(SageSurface)
            .safeDrawingPadding()
            .imePadding(),
    ) {
        Card(
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = PureWhite),
            border = BorderStroke(1.dp, CardBorder),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(20.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SoftMintContainer),
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = "Security", tint = ForestGreen, modifier = Modifier.size(28.dp))
                }
                Text(
                    text = "Update Admin Password",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = ForestGreenDark,
                )
                Text(
                    text = "First-login security requires setting a strong new password for $email before accessing Master Admin controls.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk,
                )

                val displayError = localError ?: errorMessage
                if (!displayError.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StatusDueBg,
                        border = BorderStroke(1.dp, StatusDueText.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = displayError,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = StatusDueText,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                val visTrans = if (showPwd) VisualTransformation.None else PasswordVisualTransformation()
                val toggleIcon: @Composable () -> Unit = {
                    IconButton(onClick = { showPwd = !showPwd }) {
                        Icon(
                            imageVector = if (showPwd) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPwd) "Hide password" else "Show password",
                            tint = ForestGreen,
                        )
                    }
                }

                OutlinedTextField(
                    value = currentPwd,
                    onValueChange = { currentPwd = it; localError = null },
                    label = { Text("Current Password") },
                    leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = ForestGreen) },
                    trailingIcon = toggleIcon,
                    visualTransformation = visTrans,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("current_password_input"),
                )
                OutlinedTextField(
                    value = newPwd,
                    onValueChange = { newPwd = it; localError = null },
                    label = { Text("New Password (min 10 characters)") },
                    leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = ForestGreen) },
                    visualTransformation = visTrans,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("new_password_input"),
                )
                OutlinedTextField(
                    value = confirmPwd,
                    onValueChange = { confirmPwd = it; localError = null },
                    label = { Text("Confirm New Password") },
                    leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = ForestGreen) },
                    visualTransformation = visTrans,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("confirm_password_input"),
                )

                Spacer(modifier = Modifier.height(4.dp))
                EmeraldPrimaryButton(
                    text = "Update & Continue",
                    isLoading = isLoading,
                    enabled = currentPwd.isNotBlank() && newPwd.isNotBlank() && confirmPwd.isNotBlank(),
                    onClick = {
                        when {
                            newPwd.length < 10 -> localError = "New password must be at least 10 characters."
                            newPwd != confirmPwd -> localError = "Passwords do not match."
                            newPwd == currentPwd -> localError = "Choose a different password from your initial password."
                            else -> onChangePassword(currentPwd, newPwd)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("confirm_change_password_btn"),
                )
                TextButton(
                    onClick = onSignOut,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text("Sign Out", color = ForestGreen)
                }
            }
        }
    }
}
