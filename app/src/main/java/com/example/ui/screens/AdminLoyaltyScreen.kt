package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AdminLoyaltyDashboard
import com.example.data.model.CreateOfferRequest
import com.example.data.model.CreateRewardRequest
import com.example.data.model.LoyaltyFarmerSummary
import com.example.data.model.LoyaltySettings
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.agroCreditInk
import com.example.util.CurrencyFormatter
import com.example.util.LoyaltyReportExporter

private enum class AdminLoyaltySubTab(val label: String) {
    MEMBERS("Members"),
    REWARDS("Catalog"),
    REFERRALS("Referrals"),
    OFFERS("Offers"),
    RULES("Rules"),
}

@Composable
fun AdminLoyaltyPane(
    dashboard: AdminLoyaltyDashboard,
    isMasterAdmin: Boolean,
    onSaveSettings: (LoyaltySettings, () -> Unit) -> Unit,
    onCreateReward: (CreateRewardRequest, () -> Unit) -> Unit,
    onAdjustPoints: (String, Int, String, () -> Unit) -> Unit,
    onUpdateMembership: (String, String, String, () -> Unit) -> Unit,
    onReviewReferral: (String, String, String) -> Unit,
    onCreateOffer: (CreateOfferRequest, () -> Unit) -> Unit,
    onToggleOfferActive: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(AdminLoyaltySubTab.MEMBERS) }
    var search by remember { mutableStateOf("") }
    var adjustTarget by remember { mutableStateOf<LoyaltyFarmerSummary?>(null) }
    var showAddReward by remember { mutableStateOf(false) }
    var showAddOffer by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Farmer Rewards & CRM", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (dashboard.settings.enabled) "Program Active" else "Program Disabled",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (dashboard.settings.enabled) CreditGreen else DebitRed,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { LoyaltyReportExporter.exportLoyaltyPdf(context, dashboard) }) { Text("PDF") }
                    OutlinedButton(onClick = { LoyaltyReportExporter.exportLoyaltyCsv(context, dashboard) }) { Text("CSV") }
                }
            }
        }

        // KPI Summary Row
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LoyaltyKpi("Loyalty Farmers", "${dashboard.totalLoyaltyFarmers}", Modifier.weight(1f))
                LoyaltyKpi("Points Issued", "${dashboard.totalPointsIssued}", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LoyaltyKpi("Redeemed", "${dashboard.totalPointsRedeemed}", Modifier.weight(1f))
                LoyaltyKpi("Liability (Est.)", CurrencyFormatter.formatInr(dashboard.pointsLiabilityInr), Modifier.weight(1f))
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AdminLoyaltySubTab.entries) { st ->
                    FilterChip(selected = tab == st, onClick = { tab = st }, label = { Text(st.label) })
                }
            }
        }

        when (tab) {
            AdminLoyaltySubTab.MEMBERS -> {
                item {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("Search farmer name or code") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val filtered = dashboard.topFarmers.filter {
                    val q = search.trim().lowercase()
                    q.isEmpty() || it.fullName.lowercase().contains(q) || it.farmerCode.lowercase().contains(q)
                }
                items(filtered, key = { it.id }) { f ->
                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${f.fullName} (${f.farmerCode})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                Text("${f.membershipLevel.uppercase()} • Earned: ${f.totalPointsEarned} • Redeemed: ${f.totalPointsRedeemed}", style = MaterialTheme.typography.labelSmall)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${f.pointsBalance} pts", fontWeight = FontWeight.Bold, color = agroCreditInk())
                                if (isMasterAdmin) {
                                    TextButton(onClick = { adjustTarget = f }) { Text("Adjust") }
                                }
                            }
                        }
                    }
                }
            }

            AdminLoyaltySubTab.REWARDS -> {
                if (isMasterAdmin) {
                    item {
                        Button(onClick = { showAddReward = true }, modifier = Modifier.fillMaxWidth().testTag("add_reward_btn")) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add Reward Benefit")
                        }
                    }
                }
                items(dashboard.catalog, key = { it.id }) { rw ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rw.title, fontWeight = FontWeight.Bold)
                                Text("${rw.rewardType.replace("_", " ")} • Value ${CurrencyFormatter.formatInr(rw.benefitValueInr)}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("${rw.pointsRequired} pts", fontWeight = FontWeight.Bold, color = agroCreditInk())
                        }
                    }
                }
            }

            AdminLoyaltySubTab.REFERRALS -> {
                items(dashboard.referrals, key = { it.id }) { r ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${r.referrerName} → ${r.referredName} (${r.referredMobile})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text("Status: ${r.status.replace("_", " ").uppercase()} • Reward: ${r.rewardPoints} pts", style = MaterialTheme.typography.labelSmall)
                            if (isMasterAdmin && r.status != "credited" && r.status != "rejected") {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(onClick = { onReviewReferral(r.id, "credited", "Approved by Admin") }) { Text("Credit") }
                                    OutlinedButton(onClick = { onReviewReferral(r.id, "flagged", "Review suspicious activity") }) { Text("Flag") }
                                    TextButton(onClick = { onReviewReferral(r.id, "rejected", "Rejected by Admin") }) { Text("Reject") }
                                }
                            }
                        }
                    }
                }
            }

            AdminLoyaltySubTab.OFFERS -> {
                if (isMasterAdmin) {
                    item {
                        Button(onClick = { showAddOffer = true }, modifier = Modifier.fillMaxWidth().testTag("add_offer_btn")) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Publish Smart Offer")
                        }
                    }
                }
                items(dashboard.offers, key = { it.id }) { offer ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(offer.offerName, fontWeight = FontWeight.Bold)
                                Text("${offer.offerType.uppercase()} • ${if (offer.discountType == "percent") "${offer.discountValue}%" else CurrencyFormatter.formatInr(offer.discountValue)}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (isMasterAdmin) {
                                Switch(checked = offer.isActive, onCheckedChange = { onToggleOfferActive(offer.id, it) })
                            }
                        }
                    }
                }
            }

            AdminLoyaltySubTab.RULES -> {
                item {
                    LoyaltyRulesEditor(
                        current = dashboard.settings,
                        canEdit = isMasterAdmin,
                        onSave = { updated -> onSaveSettings(updated) {} },
                    )
                }
            }
        }
    }

    adjustTarget?.let { farmer ->
        var deltaText by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        var selectedTier by remember { mutableStateOf(farmer.membershipLevel) }
        AlertDialog(
            onDismissRequest = { adjustTarget = null },
            title = { Text("Adjust ${farmer.fullName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(deltaText, { deltaText = it }, label = { Text("Points Delta (e.g. 100 or -50)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    OutlinedTextField(reason, { reason = it }, label = { Text("Mandatory Audit Reason") }, singleLine = true)
                    Text("Manual Tier Override:", style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("silver", "gold", "platinum").forEach { tier ->
                            FilterChip(selected = selectedTier == tier, onClick = { selectedTier = tier }, label = { Text(tier.uppercase()) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val d = deltaText.toIntOrNull() ?: 0
                    if (reason.trim().length >= 3) {
                        if (d != 0) onAdjustPoints(farmer.id, d, reason) { adjustTarget = null }
                        if (selectedTier != farmer.membershipLevel) onUpdateMembership(farmer.id, selectedTier, reason) { adjustTarget = null }
                    }
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { adjustTarget = null }) { Text("Cancel") } },
        )
    }

    if (showAddReward) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var pts by remember { mutableStateOf("500") }
        var valInr by remember { mutableStateOf("50") }
        AlertDialog(
            onDismissRequest = { showAddReward = false },
            title = { Text("Add Reward Benefit") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Reward Title") }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, singleLine = true)
                    OutlinedTextField(pts, { pts = it }, label = { Text("Points Required") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    OutlinedTextField(valInr, { valInr = it }, label = { Text("Benefit Value (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val p = pts.toIntOrNull() ?: 0
                    if (title.isNotBlank() && p > 0) {
                        onCreateReward(CreateRewardRequest(title.trim(), "purchase_discount", desc.trim(), p, valInr.toDoubleOrNull() ?: 0.0)) { showAddReward = false }
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showAddReward = false }) { Text("Cancel") } },
        )
    }

    if (showAddOffer) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("seasonal") }
        var discType by remember { mutableStateOf("flat") }
        var discVal by remember { mutableStateOf("100") }
        var minSpend by remember { mutableStateOf("1000") }
        var validTo by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddOffer = false },
            title = { Text("Publish Smart Offer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Offer Name") }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, singleLine = true)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("seasonal", "crop", "product", "loyalty", "new_farmer", "festival", "bulk")) { ot ->
                            FilterChip(selected = type == ot, onClick = { type = ot }, label = { Text(ot.replace("_", " ")) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = discType == "flat", onClick = { discType = "flat" }, label = { Text("Flat ₹") })
                        FilterChip(selected = discType == "percent", onClick = { discType = "percent" }, label = { Text("Percent %") })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(discVal, { discVal = it }, label = { Text("Value") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(minSpend, { minSpend = it }, label = { Text("Min ₹") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(validTo, { validTo = it }, label = { Text("Valid To (YYYY-MM-DD opt)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        onCreateOffer(
                            CreateOfferRequest(
                                offerName = name.trim(),
                                offerType = type,
                                description = desc.trim(),
                                minPurchaseAmount = minSpend.toDoubleOrNull() ?: 0.0,
                                discountType = discType,
                                discountValue = discVal.toDoubleOrNull() ?: 0.0,
                                validTo = validTo.trim().ifBlank { null },
                            ),
                        ) { showAddOffer = false }
                    }
                }) { Text("Publish") }
            },
            dismissButton = { TextButton(onClick = { showAddOffer = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LoyaltyKpi(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun LoyaltyRulesEditor(
    current: LoyaltySettings,
    canEdit: Boolean,
    onSave: (LoyaltySettings) -> Unit,
) {
    var enabled by remember(current) { mutableStateOf(current.enabled) }
    var spendUnit by remember(current) { mutableStateOf(current.earnSpendUnit.toInt().toString()) }
    var ptsPerUnit by remember(current) { mutableStateOf(current.earnPointsPerUnit.toString()) }
    var maxPerBill by remember(current) { mutableStateOf(current.maxPointsPerBill.toString()) }
    var creditPolicy by remember(current) { mutableStateOf(current.awardOnUnpaidCredit) }
    var refEnabled by remember(current) { mutableStateOf(current.referralEnabled) }
    var refPts by remember(current) { mutableStateOf(current.referralRewardPoints.toString()) }
    var goldThr by remember(current) { mutableStateOf(current.goldThreshold.toInt().toString()) }
    var platThr by remember(current) { mutableStateOf(current.platinumThreshold.toInt().toString()) }

    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Enable Farmer Rewards Program")
                Switch(checked = enabled, onCheckedChange = { enabled = it }, enabled = canEdit)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(spendUnit, { spendUnit = it }, label = { Text("Spend ₹ Unit") }, enabled = canEdit, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(ptsPerUnit, { ptsPerUnit = it }, label = { Text("Pts / Unit") }, enabled = canEdit, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(maxPerBill, { maxPerBill = it }, label = { Text("Max Points Per Bill") }, enabled = canEdit, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Award Points on Unpaid Credit Bills", style = MaterialTheme.typography.bodySmall)
                Switch(checked = creditPolicy, onCheckedChange = { creditPolicy = it }, enabled = canEdit)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(goldThr, { goldThr = it }, label = { Text("Gold Tier ₹") }, enabled = canEdit, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(platThr, { platThr = it }, label = { Text("Platinum Tier ₹") }, enabled = canEdit, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Enable Referral Campaign")
                Switch(checked = refEnabled, onCheckedChange = { refEnabled = it }, enabled = canEdit)
            }
            OutlinedTextField(refPts, { refPts = it }, label = { Text("Referral Reward Points") }, enabled = canEdit, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (canEdit) {
                Button(
                    onClick = {
                        onSave(
                            current.copy(
                                enabled = enabled,
                                earnSpendUnit = spendUnit.toDoubleOrNull() ?: 1000.0,
                                earnPointsPerUnit = ptsPerUnit.toIntOrNull() ?: 10,
                                maxPointsPerBill = maxPerBill.toIntOrNull() ?: 500,
                                awardOnUnpaidCredit = creditPolicy,
                                goldThreshold = goldThr.toDoubleOrNull() ?: 25000.0,
                                platinumThreshold = platThr.toDoubleOrNull() ?: 75000.0,
                                referralEnabled = refEnabled,
                                referralRewardPoints = refPts.toIntOrNull() ?: 100,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text("Save Program Rules") }
            }
        }
    }
}
