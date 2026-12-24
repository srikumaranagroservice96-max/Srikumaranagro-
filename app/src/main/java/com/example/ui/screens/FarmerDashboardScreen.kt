package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.localization.stringsFor
import com.example.data.model.Farmer
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.StatusBadge
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.ui.theme.HarvestGold
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter

@Composable
fun FarmerDashboardScreen(
    farmer: Farmer,
    uiState: MainUiState,
    onToggleLanguage: () -> Unit,
    onRefresh: () -> Unit,
    onRequestFieldVisit: () -> Unit,
    onOpenBills: () -> Unit,
    onOpenLedger: () -> Unit,
    onOpenPayNow: () -> Unit,
    onOpenRewards: () -> Unit,
    onOpenPassbook: () -> Unit,
    onOpenQrId: () -> Unit,
    onOpenCertificates: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenMoreMenu: () -> Unit,
) {
    val s = stringsFor(uiState.language)
    val latestBill = uiState.latestBill

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            // Premium Deep Forest Green Dashboard Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                    .background(
                        Brush.linearGradient(listOf(ForestGreenDark, ForestGreen)),
                    )
                    .padding(horizontal = 18.dp, vertical = 20.dp),
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_skas_emblem),
                                contentDescription = "SKAS Logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                            Column {
                                Text(
                                    text = s.businessName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFFDCFCE7),
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = s.tagline,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.78f),
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LanguageTogglePill(
                                language = uiState.language,
                                onToggle = onToggleLanguage,
                                onDarkBackground = true,
                            )
                            IconButton(
                                onClick = onOpenNotifications,
                                modifier = Modifier.testTag("dashboard_notifications_button"),
                            ) {
                                androidx.compose.material3.BadgedBox(
                                    badge = {
                                        if (uiState.unreadNotificationsCount > 0) {
                                            androidx.compose.material3.Badge(
                                                containerColor = Color(0xFFDC2626),
                                                contentColor = Color.White,
                                            ) {
                                                Text(
                                                    text = if (uiState.unreadNotificationsCount > 99) "99+" else uiState.unreadNotificationsCount.toString(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Rounded.Notifications, contentDescription = "Notifications", tint = Color.White)
                                }
                            }
                            IconButton(
                                onClick = onRefresh,
                                modifier = Modifier.testTag("dashboard_refresh_button"),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = s.refresh, tint = Color.White)
                            }
                            IconButton(
                                onClick = onOpenMoreMenu,
                                modifier = Modifier.testTag("dashboard_more_menu_button"),
                            ) {
                                Icon(Icons.Rounded.Menu, contentDescription = "More Menu", tint = Color.White)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = "${s.welcome}, ${farmer.fullName.ifBlank { "Farmer" }}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusBadge(
                            label = "${s.farmerId}: ${farmer.farmerCode.ifBlank { "—" }}",
                            textColor = ForestGreenDark,
                            backgroundColor = SoftMintContainer,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Phone, null, tint = Color(0xFFDCFCE7), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = farmer.mobileNumber,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                            )
                        }
                    }
                    if (farmer.village.isNotBlank() || farmer.district.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.LocationOn, null, tint = Color(0xFFDCFCE7), modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = listOf(farmer.village, farmer.district).filter { it.isNotBlank() }.joinToString(", "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.92f),
                            )
                        }
                    }
                }
            }
        }

        // Phase 11: Honest Offline Data Warning Banner
        if (!uiState.isOnline || uiState.isOfflineData) {
            item {
                Surface(
                    color = StatusPartialBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, StatusPartialText.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("offline_warning_banner"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = "Offline Mode",
                            tint = StatusPartialText,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Offline Viewing — Balance Not Live",
                                style = MaterialTheme.typography.titleSmall,
                                color = StatusPartialText,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Showing last encrypted snapshot" +
                                    (if (uiState.lastSyncedAt.isNotBlank()) " • Last synced: ${uiState.lastSyncedAt}" else " • Not yet synced online"),
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusPartialText,
                            )
                        }
                    }
                }
            }
        }

        // Open Farmer OTP Onboarding: non-blocking review banner for new / pending-review farmers
        if (farmer.isPendingReview) {
            item {
                val isTamil = uiState.language == com.example.data.model.AppLanguage.TAMIL
                Surface(
                    color = StatusInfoBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, StatusInfoText.copy(alpha = 0.30f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("farmer_pending_review_banner"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = "Account Under Review",
                            tint = StatusInfoText,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isTamil) {
                                    "கணக்கு நிர்வாகி பரிசீலனையில் உள்ளது"
                                } else {
                                    "Profile Under Admin Review"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = StatusInfoText,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = if (isTamil) {
                                    "உங்கள் டாஷ்போர்டு தயாராக உள்ளது. கடன் வசதி மற்றும் சான்றிதழ்கள் நிர்வாகி சரிபார்ப்பிற்குப் பிறகு திறக்கப்படும்."
                                } else {
                                    "Your dashboard and field visits are active. Credit limit and official certificates unlock after admin verification."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusInfoText,
                            )
                        }
                    }
                }
            }
        }

        // Primary Outstanding Balance Highlight Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (farmer.outstandingBalance > 0) DebitRed.copy(alpha = 0.35f) else FreshGreen.copy(alpha = 0.4f),
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.outstandingBalance,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = CurrencyFormatter.formatInr(farmer.outstandingBalance),
                            style = MaterialTheme.typography.displaySmall,
                            color = if (farmer.outstandingBalance > 0) DebitRed else CreditGreen,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(if (farmer.outstandingBalance > 0) StatusDueBg else SoftMintContainer),
                    ) {
                        Icon(
                            imageVector = if (farmer.outstandingBalance > 0) Icons.Rounded.WarningAmber else Icons.Rounded.AccountBalanceWallet,
                            contentDescription = s.outstandingBalance,
                            tint = if (farmer.outstandingBalance > 0) StatusDueText else ForestGreen,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }

        // 2x2 Summary Cards Grid
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SummaryMetricCard(
                        title = s.totalPurchase,
                        value = CurrencyFormatter.formatInr(farmer.totalPurchase),
                        icon = Icons.Rounded.ShoppingBag,
                        accentColor = ForestGreen,
                        modifier = Modifier.weight(1f),
                    )
                    SummaryMetricCard(
                        title = s.totalPaid,
                        value = CurrencyFormatter.formatInr(farmer.totalPaid),
                        icon = Icons.Rounded.Payments,
                        accentColor = CreditGreen,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SummaryMetricCard(
                        title = s.creditAvailable,
                        value = CurrencyFormatter.formatInr(farmer.creditAvailable),
                        subtitle = "${s.creditLimit}: ${CurrencyFormatter.formatInr(farmer.creditLimit)}",
                        icon = Icons.Rounded.CreditScore,
                        accentColor = StatusInfoText,
                        iconBgColor = StatusInfoBg,
                        modifier = Modifier.weight(1f),
                    )
                    SummaryMetricCard(
                        title = s.lastPurchase,
                        value = latestBill?.let { CurrencyFormatter.formatInr(it.totalAmount) } ?: "—",
                        subtitle = latestBill?.let { CurrencyFormatter.formatDateShort(it.billDate) } ?: s.noPurchasesYet,
                        icon = Icons.Rounded.CalendarMonth,
                        accentColor = ForestGreen,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Phase 6: Sri Kumaran Farmer Rewards Highlight Card
        item {
            val rewards = uiState.farmerRewards
            val unreadAlerts = uiState.notifications.count { !it.isRead }
            Card(
                onClick = onOpenRewards,
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ForestGreenDark),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("open_farmer_rewards_btn"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(HarvestGold.copy(alpha = 0.22f)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WorkspacePremium,
                                contentDescription = "My Rewards",
                                tint = HarvestGold,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "My Rewards",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                )
                                StatusBadge(
                                    label = rewards.membershipLevel.uppercase(),
                                    textColor = ForestGreenDark,
                                    backgroundColor = SoftMintContainer,
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${rewards.pointsBalance} pts available" +
                                    (if (unreadAlerts > 0) "  •  $unreadAlerts new alert${if (unreadAlerts > 1) "s" else ""}" else "  •  Offers & Referrals"),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFDCFCE7),
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = FreshGreen,
                    ) {
                        Text(
                            text = "Open",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // Prominent Pay My Account + Field Visit Actions
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Button(
                    onClick = onOpenPayNow,
                    colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("home_pay_now_button"),
                ) {
                    Icon(Icons.Rounded.Payments, null, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Pay My Account",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Button(
                    onClick = onRequestFieldVisit,
                    colors = agroPrimaryButtonColors(),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("home_request_field_visit_button"),
                ) {
                    Icon(Icons.Rounded.Agriculture, null, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = s.requestFieldVisit,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Quick Actions Row
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Surface(
                    onClick = onOpenBills,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_action_bills"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp),
                    ) {
                        Icon(Icons.Rounded.ReceiptLong, null, tint = ForestGreen, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(s.navBills, style = MaterialTheme.typography.titleSmall)
                    }
                }
                Surface(
                    onClick = onOpenLedger,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_action_ledger"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp),
                    ) {
                        Icon(Icons.Rounded.AccountBalanceWallet, null, tint = ForestGreen, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(s.ledgerTab, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }

        // Phase 9: Farmer Self-Service Portal (Passbook, QR ID, Certificates)
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Text(
                    text = "Farmer Self-Service",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Surface(
                        onClick = onOpenPassbook,
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.weight(1f).testTag("open_digital_passbook_btn"),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                        ) {
                            Icon(Icons.Rounded.MenuBook, "Digital Passbook", tint = ForestGreen, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Passbook", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    Surface(
                        onClick = onOpenQrId,
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.weight(1f).testTag("open_farmer_qr_id_btn"),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                        ) {
                            Icon(Icons.Rounded.QrCode2, "QR Farmer ID", tint = ForestGreen, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("QR ID", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    Surface(
                        onClick = onOpenCertificates,
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.weight(1f).testTag("open_certificates_btn"),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, "Balance Certificate", tint = ForestGreen, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Certificate", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }

        // Phase 11: Recent Bills & Recent Payments Summary (real records only)
        if (uiState.bills.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Recent Bills", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            androidx.compose.material3.TextButton(onClick = onOpenBills) { Text("View All") }
                        }
                        uiState.bills.take(3).forEachIndexed { idx, bill ->
                            if (idx > 0) HorizontalDivider()
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bill.billNumber.ifBlank { "Bill" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(CurrencyFormatter.formatDateShort(bill.billDate), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(CurrencyFormatter.formatInr(bill.totalAmount), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    if (bill.balanceDue > 0) {
                                        Text("Due ${CurrencyFormatter.formatInr(bill.balanceDue)}", style = MaterialTheme.typography.bodySmall, color = agroDebitInk())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (uiState.payments.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Recent Payments", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            androidx.compose.material3.TextButton(onClick = onOpenLedger) { Text("Passbook") }
                        }
                        uiState.payments.take(3).forEachIndexed { idx, pay ->
                            if (idx > 0) HorizontalDivider()
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pay.receiptNumber.ifBlank { "Receipt" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text("${CurrencyFormatter.formatDateShort(pay.paymentDate)} • ${pay.paymentMode.uppercase()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(CurrencyFormatter.formatInr(pay.amountPaid), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = agroCreditInk())
                            }
                        }
                    }
                }
            }
        }

        // Phase 2: My Account Statement & Contact Shop via WhatsApp
        item {
            val context = androidx.compose.ui.platform.LocalContext.current
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = s.myAccountStatement,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${s.outstandingBalance}: ${CurrencyFormatter.formatInr(farmer.outstandingBalance)}" +
                            (farmer.paymentDueDate?.let { "  •  ${s.paymentDueDate}: $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Button(
                            onClick = {
                                com.example.util.PdfExporter.exportAndShareLedgerPdf(
                                    context, farmer, uiState.ledgerEntries, uiState.bills, uiState.payments,
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_download_statement_button"),
                        ) {
                            Text("PDF", maxLines = 1)
                        }
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                val cfg = uiState.supportConfig.let {
                                    if (it.whatsappSupportNumber.isNotBlank()) it
                                    else it.copy(whatsappSupportNumber = uiState.shopWhatsAppNumber)
                                }
                                if (cfg.whatsappSupportNumber.isNotBlank()) {
                                    com.example.util.Phase9Exporter.openWhatsAppSupport(
                                        context,
                                        cfg,
                                        farmer.farmerCode,
                                    )
                                } else {
                                    onOpenLedger()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.9f)
                                .height(48.dp)
                                .testTag("contact_shop_whatsapp_button"),
                        ) {
                            Text("Contact Sri Kumaran Agro Service", maxLines = 1)
                        }
                    }
                    if (uiState.supportConfig.whatsappSupportHours.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Support hours: ${uiState.supportConfig.whatsappSupportHours}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
