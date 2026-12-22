package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage
import com.example.data.model.AppNotification
import com.example.data.model.Farmer
import com.example.data.model.FarmerPaymentIntent
import com.example.data.model.NotificationPreferences
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.DetailRow
import com.example.ui.components.StatusBadge
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.util.CurrencyFormatter
import com.example.util.LocalNotificationHelper

@Composable
fun FarmerPayNowScreen(
    farmer: Farmer,
    isOnline: Boolean,
    isOfflineData: Boolean,
    lastSyncedAt: String,
    paymentIntents: List<FarmerPaymentIntent>,
    onSubmitPaymentIntent: (Double, String, String, String) -> Unit,
    onOpenWhatsAppSupport: () -> Unit,
) {
    var amountText by remember(farmer.outstandingBalance) {
        mutableStateOf(if (farmer.outstandingBalance > 0) String.format(java.util.Locale.US, "%.2f", farmer.outstandingBalance) else "")
    }
    var selectedMode by remember { mutableStateOf("upi") }
    var utrRef by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text("Pay My Account", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Submit a payment confirmation request. Your balance updates only after server/shop verification.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!isOnline || isOfflineData) {
            item {
                Surface(shape = RoundedCornerShape(14.dp), color = StatusPartialBg, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "You are viewing offline data${if (lastSyncedAt.isNotBlank()) " (synced $lastSyncedAt)" else ""}. Reconnect before submitting a payment request.",
                        color = StatusPartialText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ForestGreenDark),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
                    Text("Current Outstanding", style = MaterialTheme.typography.labelLarge, color = SoftMintContainer)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        CurrencyFormatter.formatInr(farmer.outstandingBalance),
                        style = MaterialTheme.typography.displaySmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Available Credit: ${CurrencyFormatter.formatInr(farmer.creditAvailable)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SoftMintContainer,
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Record Payment Request", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("Amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("pay_now_amount_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("upi" to "UPI", "bank_transfer" to "Bank", "shop_cash" to "Shop Cash").forEach { (key, label) ->
                            FilterChip(
                                selected = selectedMode == key,
                                onClick = { selectedMode = key },
                                label = { Text(label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = utrRef,
                        onValueChange = { utrRef = it },
                        label = { Text("UTR / Transaction Ref (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Surface(shape = RoundedCornerShape(10.dp), color = StatusInfoBg, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Important: No fake instant payment confirmation. Your request stays 'Pending Verification' until the shop or bank verifies receipt.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusInfoText,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Button(
                        onClick = {
                            val amt = amountText.toDoubleOrNull() ?: 0.0
                            onSubmitPaymentIntent(amt, selectedMode, utrRef, notes)
                            utrRef = ""
                            notes = ""
                        },
                        enabled = isOnline && (amountText.toDoubleOrNull() ?: 0.0) > 0.0,
                        colors = agroPrimaryButtonColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("submit_payment_intent_btn"),
                    ) {
                        Icon(Icons.Rounded.Payments, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Submit Payment Request")
                    }
                    OutlinedButton(
                        onClick = onOpenWhatsAppSupport,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.Rounded.Chat, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ask Shop for UPI / Bank Details")
                    }
                }
            }
        }

        if (paymentIntents.isNotEmpty()) {
            item { Text("Recent Payment Requests", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            items(paymentIntents, key = { it.id.ifBlank { it.intentRef } }) { intent ->
                val (bg, fg) = when (intent.status.lowercase()) {
                    "verified" -> StatusPaidBg to StatusPaidText
                    "rejected" -> StatusDueBg to StatusDueText
                    else -> StatusPartialBg to StatusPartialText
                }
                Card(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(intent.intentRef, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            StatusBadge(intent.status.replace('_', ' ').uppercase(), fg, bg)
                        }
                        DetailRow("Amount", CurrencyFormatter.formatInr(intent.amount), valueColor = MaterialTheme.colorScheme.primary, boldValue = true)
                        Text(
                            "${intent.paymentMode.uppercase()} • ${intent.createdAt.take(10)}" + (if (intent.utrReference.isNotBlank()) " • Ref: ${intent.utrReference}" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FarmerNotificationsScreen(
    notifications: List<AppNotification>,
    unreadCount: Int,
    activeCategory: String,
    hasMore: Boolean,
    prefs: NotificationPreferences,
    pushFcmConfigured: Boolean,
    pushDeviceStatus: String,
    registeredDevices: List<com.example.data.model.RegisteredPushDevice>,
    onFilterCategory: (String) -> Unit,
    onLoadMore: () -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onDeleteNotification: (String) -> Unit,
    onClearAll: () -> Unit,
    onOpenTarget: (AppNotification) -> Unit,
    onSyncPushDevice: () -> Unit,
    onSavePrefs: (NotificationPreferences) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var permissionGranted by remember { mutableStateOf(LocalNotificationHelper.hasNotificationPermission(context)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        if (granted) onSyncPushDevice()
    }
    var localPrefs by remember(prefs) { mutableStateOf(prefs) }
    var showPrefs by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    val categories = remember {
        listOf(
            "all" to "All",
            "billing" to "Bills",
            "payment" to "Payments",
            "credit" to "Credit",
            "field_visit" to "Field Visits",
            "offer" to "Offers",
            "statement" to "Statements",
            "announcement" to "Shop",
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear Notification History?") },
            text = { Text("This hides your current notification history from this app. Your bills, payments, and ledger remain completely safe.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDialog = false
                        onClearAll()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DebitRed, contentColor = Color.White),
                ) { Text("Clear All") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Surface(color = ForestGreenDark, modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("notifications_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (unreadCount > 0) "Notifications ($unreadCount)" else "Notifications",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Text("Bills, payments, credit, visits & offers", style = MaterialTheme.typography.bodySmall, color = SoftMintContainer)
                }
                TextButton(
                    onClick = { showPrefs = !showPrefs },
                    modifier = Modifier.testTag("notifications_settings_toggle"),
                ) {
                    Text(if (showPrefs) "History" else "Settings", color = SoftMintContainer, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (!permissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Surface(color = StatusInfoBg, modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        "Enable Android alerts to receive real-time bill, payment, and offer notifications.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusInfoText,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        colors = agroPrimaryButtonColors(),
                        modifier = Modifier.height(48.dp).testTag("enable_notif_perm_btn"),
                    ) { Text("Enable") }
                }
            }
        }

        if (showPrefs) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Card(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Push Delivery Status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            val (badgeBg, badgeFg, badgeLabel) = if (pushFcmConfigured && registeredDevices.isNotEmpty()) {
                                Triple(StatusPaidBg, StatusPaidText, "FCM LIVE")
                            } else if (registeredDevices.isNotEmpty()) {
                                Triple(StatusPartialBg, StatusPartialText, "WAITING FOR SERVER KEY")
                            } else {
                                Triple(StatusInfoBg, StatusInfoText, "IN-APP ONLY")
                            }
                            StatusBadge(badgeLabel, badgeFg, badgeBg)
                            Text(pushDeviceStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (registeredDevices.isNotEmpty()) {
                                registeredDevices.forEach { dev ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(dev.deviceLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Last seen: ${dev.lastSeenAt.take(16).replace('T', ' ')}" +
                                                    (if (!dev.lastSuccessAt.isNullOrBlank()) " • Last push: ${dev.lastSuccessAt.take(16).replace('T', ' ')}" else ""),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = onSyncPushDevice,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sync_push_device_btn"),
                            ) { Text("Sync This Device") }
                        }
                    }
                }
                item {
                    Card(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Alert Categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Purchase, bill, and payment alerts remain active for account accuracy.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text("Notification Language", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = localPrefs.preferredLanguage == "en",
                                    onClick = { localPrefs = localPrefs.copy(preferredLanguage = "en") },
                                    label = { Text("English") },
                                    modifier = Modifier.testTag("notif_lang_en_chip"),
                                )
                                FilterChip(
                                    selected = localPrefs.preferredLanguage == "ta",
                                    onClick = { localPrefs = localPrefs.copy(preferredLanguage = "ta") },
                                    label = { Text("தமிழ் (Tamil)") },
                                    modifier = Modifier.testTag("notif_lang_ta_chip"),
                                )
                            }
                            PrefRow("Background push notifications", localPrefs.pushEnabled) { localPrefs = localPrefs.copy(pushEnabled = it) }
                            PrefRow("Credit due reminders", localPrefs.creditRemindersEnabled) { localPrefs = localPrefs.copy(creditRemindersEnabled = it) }
                            PrefRow("Field visit updates", localPrefs.fieldVisitAlertsEnabled) { localPrefs = localPrefs.copy(fieldVisitAlertsEnabled = it) }
                            PrefRow("Special offers & discounts", localPrefs.offersEnabled) { localPrefs = localPrefs.copy(offersEnabled = it) }
                            PrefRow("Promotional campaigns", localPrefs.promotionalEnabled) { localPrefs = localPrefs.copy(promotionalEnabled = it) }
                            PrefRow("Shop announcements", localPrefs.announcementAlertsEnabled) { localPrefs = localPrefs.copy(announcementAlertsEnabled = it) }
                            PrefRow("Farming advisories", localPrefs.advisoryEnabled) { localPrefs = localPrefs.copy(advisoryEnabled = it) }
                            PrefRow("Monthly statement alerts", localPrefs.statementAlertsEnabled) { localPrefs = localPrefs.copy(statementAlertsEnabled = it) }
                            Spacer(modifier = Modifier.height(4.dp))
                            Button(
                                onClick = { onSavePrefs(localPrefs) },
                                colors = agroPrimaryButtonColors(),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_notif_prefs_btn"),
                            ) { Text("Save Preferences") }
                        }
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(categories, key = { it.first }) { (key, label) ->
                        FilterChip(
                            selected = activeCategory == key,
                            onClick = { onFilterCategory(key) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("notif_filter_$key"),
                        )
                    }
                }

                if (notifications.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    ) {
                        TextButton(
                            onClick = onMarkAllRead,
                            enabled = unreadCount > 0,
                            modifier = Modifier.testTag("mark_all_read_btn"),
                        ) {
                            Text("Mark all read", color = if (unreadCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier.testTag("clear_all_notifications_btn"),
                        ) {
                            Text("Clear history", color = DebitRed)
                        }
                    }
                }

                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (notifications.isEmpty()) {
                        item {
                            AgroEmptyState(
                                Icons.Rounded.Notifications,
                                "No Notifications Here",
                                "Real purchase, bill, payment, credit, field visit, and offer alerts from Sri Kumaran Agro Service will appear here.",
                            )
                        }
                    } else {
                        items(notifications, key = { it.id }) { n ->
                            val icon = when (n.category.lowercase()) {
                                "billing" -> Icons.Rounded.MenuBook
                                "payment" -> Icons.Rounded.Payments
                                "credit" -> Icons.Rounded.AccountBalanceWallet
                                "field_visit" -> Icons.Rounded.Agriculture
                                else -> if (n.isRead) Icons.Rounded.Notifications else Icons.Rounded.NotificationsActive
                            }
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (n.isRead) MaterialTheme.colorScheme.surface else SoftMintContainer.copy(alpha = 0.35f),
                                ),
                                border = BorderStroke(1.dp, if (n.isRead) MaterialTheme.colorScheme.outline else ForestGreen.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (!n.isRead) onMarkRead(n.id)
                                        if (!n.targetType.isNullOrBlank()) onOpenTarget(n)
                                    },
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.Top) {
                                        Icon(
                                            icon,
                                            contentDescription = n.category,
                                            tint = if (n.isRead) MaterialTheme.colorScheme.onSurfaceVariant else ForestGreen,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text(
                                                    n.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (!n.isRead) {
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Surface(
                                                        shape = RoundedCornerShape(999.dp),
                                                        color = ForestGreen,
                                                        modifier = Modifier.size(8.dp),
                                                    ) {}
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(n.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                "${n.category.replace('_', ' ').uppercase()} • ${n.language.uppercase()} • ${n.createdAt.take(16).replace('T', ' ')}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (n.senderName.isNotBlank()) {
                                                Text(
                                                    "From: ${n.senderName}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onDeleteNotification(n.id) },
                                            modifier = Modifier.testTag("delete_notif_${n.id}"),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = "Delete notification",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }

                                    if (!n.imageUrl.isNullOrBlank() && n.imageUrl.startsWith("https://")) {
                                        coil.compose.AsyncImage(
                                            model = n.imageUrl,
                                            contentDescription = n.title,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(140.dp),
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (!n.actionLabel.isNullOrBlank() && !n.targetType.isNullOrBlank()) {
                                            OutlinedButton(
                                                onClick = { onOpenTarget(n) },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.height(48.dp),
                                            ) {
                                                Text(n.actionLabel, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        if (!n.attachmentUrl.isNullOrBlank() && n.attachmentUrl.startsWith("https://")) {
                                            OutlinedButton(
                                                onClick = {
                                                    runCatching {
                                                        val intent = android.content.Intent(
                                                            android.content.Intent.ACTION_VIEW,
                                                            android.net.Uri.parse(n.attachmentUrl),
                                                        )
                                                        context.startActivity(intent)
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.height(48.dp),
                                            ) {
                                                Text("Open Attachment", color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (hasMore) {
                            item {
                                OutlinedButton(
                                    onClick = onLoadMore,
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                ) { Text("Load Older Notifications") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrefRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun FarmerMoreMenuDialog(
    language: AppLanguage,
    onDismiss: () -> Unit,
    onOpenPassbook: () -> Unit,
    onOpenQrId: () -> Unit,
    onOpenCertificates: () -> Unit,
    onOpenFieldVisit: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenWhatsApp: () -> Unit,
    onToggleLanguage: () -> Unit,
    onLogout: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("More Services", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MenuOptionRow(Icons.Rounded.MenuBook, "Digital Passbook") { onDismiss(); onOpenPassbook() }
                MenuOptionRow(Icons.Rounded.QrCode2, "Farmer QR ID") { onDismiss(); onOpenQrId() }
                MenuOptionRow(Icons.Rounded.VerifiedUser, "Account Balance Certificate") { onDismiss(); onOpenCertificates() }
                MenuOptionRow(Icons.Rounded.Agriculture, "Field Visit Request") { onDismiss(); onOpenFieldVisit() }
                MenuOptionRow(Icons.Rounded.Notifications, "Notifications & Alerts") { onDismiss(); onOpenNotifications() }
                MenuOptionRow(Icons.Rounded.Chat, "WhatsApp Support") { onDismiss(); onOpenWhatsApp() }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                MenuOptionRow(Icons.Rounded.Language, "Language: ${if (language == AppLanguage.TAMIL) "தமிழ் → EN" else "EN → தமிழ்"}") {
                    onToggleLanguage()
                    onDismiss()
                }
                MenuOptionRow(Icons.AutoMirrored.Rounded.Logout, "Logout", tint = DebitRed) {
                    onDismiss()
                    onLogout()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun MenuOptionRow(
    icon: ImageVector,
    label: String,
    tint: Color = ForestGreen,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, color = tint)
        }
    }
}
