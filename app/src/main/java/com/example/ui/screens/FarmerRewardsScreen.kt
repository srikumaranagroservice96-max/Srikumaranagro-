package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AppNotification
import com.example.data.model.FarmerRewardsResponse
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.util.CurrencyFormatter

private enum class RewardsSubTab(val label: String) {
    REWARDS("Rewards"),
    OFFERS("Offers"),
    REFERRALS("Refer"),
    HISTORY("History"),
    ALERTS("Alerts"),
}

@Composable
fun FarmerRewardsScreen(
    rewards: FarmerRewardsResponse,
    notifications: List<AppNotification>,
    statusMessage: String?,
    errorMessage: String?,
    onBack: () -> Unit,
    onRedeemReward: (String) -> Unit,
    onInviteReferral: (String, String, () -> Unit) -> Unit,
    onMarkNotificationRead: (String) -> Unit,
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    var tab by remember { mutableStateOf(RewardsSubTab.REWARDS) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Premium Green Header Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(ForestGreenDark, ForestGreen)))
                .padding(horizontal = 12.dp, vertical = 14.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("rewards_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rewards.programName, style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Bold)
                        Text(
                            "${rewards.membershipLevel.uppercase()} FARMER",
                            style = MaterialTheme.typography.labelSmall,
                            color = SoftMintContainer,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = SoftMintContainer)
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("Current Points", style = MaterialTheme.typography.labelSmall, color = SoftMintContainer)
                        Text("${rewards.pointsBalance} pts", style = MaterialTheme.typography.headlineMedium, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Earned: ${rewards.totalPointsEarned} pts", style = MaterialTheme.typography.bodySmall, color = Color.White)
                        Text("Redeemed: ${rewards.totalPointsRedeemed} pts", style = MaterialTheme.typography.bodySmall, color = SoftMintContainer)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Promotional benefit points for eligible shop purchases — not withdrawable cash.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Text(statusMessage, color = agroCreditInk(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
        }
        if (!errorMessage.isNullOrBlank()) {
            Text(errorMessage, color = agroDebitInk(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(RewardsSubTab.entries) { sub ->
                val badge = if (sub == RewardsSubTab.ALERTS) {
                    val unread = notifications.count { !it.isRead }
                    if (unread > 0) " ($unread)" else ""
                } else ""
                FilterChip(
                    selected = tab == sub,
                    onClick = { tab = sub },
                    label = { Text("${sub.label}$badge") },
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tab) {
                RewardsSubTab.REWARDS -> {
                    if (!rewards.enabled) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Text("Sri Kumaran Farmer Rewards is currently paused by the shop administrator.", modifier = Modifier.padding(16.dp))
                            }
                        }
                    } else if (rewards.availableRewards.isEmpty()) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Text("No reward benefits configured yet. Earn ${rewards.earnPointsPerUnit} pts per ₹${rewards.earnSpendUnit.toInt()} in eligible purchases.", modifier = Modifier.padding(16.dp))
                            }
                        }
                    } else {
                        items(rewards.availableRewards, key = { it.id }) { rw ->
                            val canRedeem = rewards.pointsBalance >= rw.pointsRequired && rw.pointsRequired >= rewards.minRedeemPoints
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            ) {
                                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.CardGiftcard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rw.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        if (rw.description.isNotBlank()) Text(rw.description, style = MaterialTheme.typography.bodySmall)
                                        Text("${rw.pointsRequired} pts • Value: ${CurrencyFormatter.formatInr(rw.benefitValueInr)}", style = MaterialTheme.typography.labelSmall, color = agroCreditInk())
                                    }
                                    Button(
                                        onClick = { onRedeemReward(rw.id) },
                                        enabled = canRedeem,
                                        colors = agroPrimaryButtonColors(),
                                        shape = RoundedCornerShape(10.dp),
                                    ) { Text("Redeem") }
                                }
                            }
                        }
                    }
                    if (rewards.redemptions.isNotEmpty()) {
                        item { Text("Your Redemption Codes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
                        items(rewards.redemptions, key = { it.id }) { rd ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column {
                                        Text("${rd.redemptionCode} — ${rd.rewardTitle}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                        Text("${rd.createdAt.take(10)} • ${rd.status.uppercase()}", style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text("-${rd.pointsUsed} pts", color = agroDebitInk(), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                RewardsSubTab.OFFERS -> {
                    if (rewards.offers.isEmpty()) {
                        item { Card(modifier = Modifier.fillMaxWidth()) { Text("No active offers available for your tier right now.", modifier = Modifier.padding(16.dp)) } }
                    } else {
                        items(rewards.offers, key = { it.id }) { offer ->
                            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.LocalOffer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text(offer.offerName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    }
                                    Text(offer.description, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "Discount: ${if (offer.discountType == "percent") "${offer.discountValue}%" else CurrencyFormatter.formatInr(offer.discountValue)} • Min: ${CurrencyFormatter.formatInr(offer.minPurchaseAmount)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = agroCreditInk(),
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    offer.validTo?.let { Text("Valid until: $it", style = MaterialTheme.typography.labelSmall) }
                                }
                            }
                        }
                    }
                }

                RewardsSubTab.REFERRALS -> {
                    item {
                        var refName by remember { mutableStateOf("") }
                        var refMobile by remember { mutableStateOf("") }
                        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Your Referral Code: ${rewards.referralCode.ifBlank { "—" }}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    if (rewards.referralEnabled) "Earn ${rewards.referralRewardPoints} pts after your friend's first qualifying purchase (Admin reviewed)." else "Referral campaign is currently paused.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(
                                    onClick = {
                                        val msg = "Join Sri Kumaran Agro Service using my referral code ${rewards.referralCode}!"
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, msg)
                                        }, "Share Referral Code"))
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Share Referral Code")
                                }
                                OutlinedTextField(refName, { refName = it }, label = { Text("Friend's Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(refMobile, { refMobile = it }, label = { Text("Friend's Mobile (10 digits)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                                Button(
                                    onClick = {
                                        onInviteReferral(refName, refMobile) { refName = ""; refMobile = "" }
                                    },
                                    enabled = rewards.referralEnabled && refName.isNotBlank() && refMobile.filter { it.isDigit() }.length >= 10,
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                ) { Text("Invite Farmer") }
                            }
                        }
                    }
                    items(rewards.referrals, key = { it.id }) { ref ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text(ref.referredName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                    Text("${ref.referredMobile} • ${ref.status.replace("_", " ").uppercase()}", style = MaterialTheme.typography.labelSmall)
                                }
                                Text("+${ref.rewardPoints} pts", color = agroCreditInk(), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                RewardsSubTab.HISTORY -> {
                    if (rewards.history.isEmpty()) {
                        item { Card(modifier = Modifier.fillMaxWidth()) { Text("No reward transactions recorded yet.", modifier = Modifier.padding(16.dp)) } }
                    } else {
                        items(rewards.history, key = { it.id }) { entry ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(entry.description, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${entry.createdAt.take(10)}${if (entry.billNumber.isNotBlank()) " • Bill ${entry.billNumber}" else ""} • Bal: ${entry.balanceAfter} pts",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    Text(
                                        "${if (entry.pointsDelta >= 0) "+" else ""}${entry.pointsDelta} pts",
                                        fontWeight = FontWeight.Bold,
                                        color = if (entry.pointsDelta >= 0) CreditGreen else DebitRed,
                                    )
                                }
                            }
                        }
                    }
                }

                RewardsSubTab.ALERTS -> {
                    if (notifications.isEmpty()) {
                        item { Card(modifier = Modifier.fillMaxWidth()) { Text("No notifications yet.", modifier = Modifier.padding(16.dp)) } }
                    } else {
                        items(notifications, key = { it.id }) { n ->
                            Card(
                                onClick = { if (!n.isRead) onMarkNotificationRead(n.id) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = if (n.isRead) MaterialTheme.colorScheme.surface else SoftMintContainer),
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                                    Icon(Icons.Rounded.Notifications, contentDescription = null, tint = ForestGreen)
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(n.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                        Text(n.message, style = MaterialTheme.typography.bodySmall)
                                        Text(n.createdAt.take(10), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
