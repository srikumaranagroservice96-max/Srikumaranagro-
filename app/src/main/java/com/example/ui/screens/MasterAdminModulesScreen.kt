package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.Store
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.AuditLogPageResponse
import com.example.data.model.BackupExportResponse
import com.example.data.model.BackupHistoryResponse
import com.example.data.model.ConsolidatedReportResponse
import com.example.data.model.ConsolidatedReportType
import com.example.data.model.CreateBranchRequest
import com.example.data.model.MasterAdminSettings
import com.example.data.model.MasterCreateStaffRequest
import com.example.data.model.ShopBranch
import com.example.data.model.StaffPerformanceResponse
import com.example.data.model.StaffUser
import com.example.data.model.UpdateStaffRequest
import com.example.data.model.UserRole
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.agroCreditInk
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.util.CurrencyFormatter
import com.example.util.MasterAdminExporter

// ─── 1. Staff Management & Real Performance Dashboard ────────────────────────
@Composable
fun AdminStaffControlPane(
    isMasterAdmin: Boolean,
    staffList: List<StaffUser>,
    performance: StaffPerformanceResponse,
    branches: List<ShopBranch>,
    onCreateStaff: (MasterCreateStaffRequest, () -> Unit) -> Unit,
    onUpdateStaff: (String, UpdateStaffRequest, () -> Unit) -> Unit,
) {
    var subTab by remember { mutableStateOf(0) } // 0 = Accounts, 1 = Performance
    var showCreate by remember { mutableStateOf(false) }
    var manageTarget by remember { mutableStateOf<StaffUser?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            FilterChip(selected = subTab == 0, onClick = { subTab = 0 }, label = { Text("Staff Accounts (${staffList.size})") })
            FilterChip(selected = subTab == 1, onClick = { subTab = 1 }, label = { Text("Performance Metrics") })
        }

        if (subTab == 0) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isMasterAdmin) {
                    item {
                        Button(
                            onClick = { showCreate = true },
                            colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("create_staff_btn"),
                        ) {
                            Icon(Icons.Rounded.Add, null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Create Individual Staff Account")
                        }
                    }
                }
                if (staffList.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.Badge, "No Staff Accounts", "Each staff member must use an individual login and role.") }
                } else {
                    items(staffList, key = { it.id }) { st ->
                        val branchName = branches.firstOrNull { it.id == st.branchId }?.branchName ?: "Main Shop"
                        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(st.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    StatusBadge(
                                        if (st.isActive) st.role.replace('_', ' ').uppercase() else "SUSPENDED",
                                        if (st.isActive) StatusPaidText else StatusDueText,
                                        if (st.isActive) StatusPaidBg else StatusDueBg,
                                    )
                                }
                                Text("${st.email}  •  ${st.mobileNumber}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Branch: $branchName  •  Last Login: ${st.lastLoginAt?.take(16)?.replace('T', ' ') ?: "Never"}", style = MaterialTheme.typography.bodySmall)
                                if (isMasterAdmin) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedButton(onClick = { manageTarget = st }, modifier = Modifier.height(48.dp)) {
                                        Icon(Icons.Rounded.LockReset, null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Manage Role / Reset Access")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text("Live Activity (${performance.from} to ${performance.to})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (performance.items.isEmpty()) {
                    item { AgroEmptyState(Icons.Rounded.Badge, "No Recorded Activity", "Staff performance is calculated strictly from recorded transactions.") }
                } else {
                    items(performance.items, key = { it.staffId }) { row ->
                        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(row.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    StatusBadge(row.role.replace('_', ' ').uppercase(), StatusInfoText, StatusInfoBg)
                                }
                                when (row.role) {
                                    "billing_staff", "master_admin", "branch_manager" -> {
                                        Text("Bills: ${row.billsCreated}  •  Cancelled: ${row.cancelledBills}", style = MaterialTheme.typography.bodySmall)
                                        Text("Sales: ${CurrencyFormatter.formatInr(row.totalSales)}  •  Avg: ${CurrencyFormatter.formatInr(row.avgBillValue)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                    }
                                    "collection_staff" -> {
                                        Text("Collections: ${CurrencyFormatter.formatInr(row.totalCollections)}", style = MaterialTheme.typography.bodySmall, color = agroCreditInk(), fontWeight = FontWeight.SemiBold)
                                        Text("Farmers Served: ${row.farmersServed}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    "stock_manager" -> {
                                        Text("Purchases: ${row.purchaseEntries}  •  Adjustments: ${row.stockAdjustments}", style = MaterialTheme.typography.bodySmall)
                                        Text("Low Stock Tracked: ${row.lowStockProducts}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    "field_officer" -> {
                                        Text("Assigned: ${row.assignedVisits}  •  Completed: ${row.completedVisits}  •  Pending: ${row.pendingVisits}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var mobile by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var role by remember { mutableStateOf(UserRole.BILLING_STAFF) }
        var branchId by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Staff Account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(email, { email = it }, label = { Text("Unique Email Login") }, singleLine = true)
                    OutlinedTextField(mobile, { mobile = it.filter { c -> c.isDigit() }.take(10) }, label = { Text("Mobile") }, singleLine = true)
                    OutlinedTextField(password, { password = it }, label = { Text("Individual Password (8+ chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        UserRole.entries.filter { it != UserRole.FARMER }.forEach { r ->
                            FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r.apiValue.replace('_', ' ')) })
                        }
                    }
                    if (branches.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            FilterChip(selected = branchId == null, onClick = { branchId = null }, label = { Text("Main Shop") })
                            branches.forEach { br ->
                                FilterChip(selected = branchId == br.id, onClick = { branchId = br.id }, label = { Text(br.branchName) })
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onCreateStaff(MasterCreateStaffRequest(name.trim(), email.trim(), mobile, role.apiValue, password, branchId)) { showCreate = false } },
                    enabled = name.isNotBlank() && email.contains("@") && password.length >= 8,
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } },
        )
    }

    manageTarget?.let { target ->
        var role by remember { mutableStateOf(UserRole.fromApi(target.role)) }
        var active by remember { mutableStateOf(target.isActive) }
        var branchId by remember { mutableStateOf(target.branchId) }
        var newPass by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { manageTarget = null },
            title = { Text("Manage ${target.fullName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        UserRole.entries.filter { it != UserRole.FARMER }.forEach { r ->
                            FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r.apiValue.replace('_', ' ')) })
                        }
                    }
                    if (branches.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            FilterChip(selected = branchId == null, onClick = { branchId = null }, label = { Text("Main Shop") })
                            branches.forEach { br ->
                                FilterChip(selected = branchId == br.id, onClick = { branchId = br.id }, label = { Text(br.branchName) })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Account Active", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = active, onCheckedChange = { active = it })
                    }
                    OutlinedTextField(newPass, { newPass = it }, label = { Text("Reset Password (optional, 8+ chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(reason, { reason = it }, label = { Text("Audit Reason") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateStaff(
                            target.id,
                            UpdateStaffRequest(role.apiValue, branchId, active, newPass.ifBlank { null }, reason.trim()),
                        ) { manageTarget = null }
                    },
                    enabled = newPass.isBlank() || newPass.length >= 8,
                ) { Text("Save Access") }
            },
            dismissButton = { TextButton(onClick = { manageTarget = null }) { Text("Cancel") } },
        )
    }
}

// ─── 2. Optional Multi-Branch Management ─────────────────────────────────────
@Composable
fun AdminBranchesPane(
    isMasterAdmin: Boolean,
    branches: List<ShopBranch>,
    multiBranchEnabled: Boolean,
    onCreateBranch: (CreateBranchRequest, () -> Unit) -> Unit,
    onToggleBranch: (String, Boolean) -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = StatusInfoBg, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (multiBranchEnabled) "Multi-Branch Mode Active — compare sales, collections & stock per shop."
                    else "Single-Branch Mode — your main shop continues normally. Add a branch anytime to expand.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusInfoText,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        if (isMasterAdmin) {
            item {
                Button(
                    onClick = { showAdd = true },
                    colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("create_branch_btn"),
                ) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Shop Branch")
                }
            }
        }
        if (branches.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Store, "Main Shop Only", "Optional multi-branch support is ready when you open additional outlets.") }
        } else {
            items(branches, key = { it.id }) { br ->
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${br.branchName} (${br.branchCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            StatusBadge(if (br.isActive) "ACTIVE" else "INACTIVE", if (br.isActive) StatusPaidText else StatusDueText, if (br.isActive) StatusPaidBg else StatusDueBg)
                        }
                        Text("${br.address} • ${br.district} • ${br.mobileNumber}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!br.gstin.isNullOrBlank()) Text("GSTIN: ${br.gstin}", style = MaterialTheme.typography.bodySmall)
                        Text("Manager: ${br.managerName.ifBlank { "Unassigned" }}  •  Staff: ${br.staffCount}", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Sales: ${CurrencyFormatter.formatInr(br.totalSales)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text("Due: ${CurrencyFormatter.formatInr(br.totalOutstanding)}", style = MaterialTheme.typography.labelMedium, color = agroDebitInk())
                        }
                        Text("Collections: ${CurrencyFormatter.formatInr(br.totalCollections)}  •  Stock: ${CurrencyFormatter.formatInr(br.stockValue)}", style = MaterialTheme.typography.bodySmall)
                        if (isMasterAdmin) {
                            OutlinedButton(onClick = { onToggleBranch(br.id, !br.isActive) }, modifier = Modifier.height(48.dp)) {
                                Text(if (br.isActive) "Set Inactive" else "Activate Branch")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var code by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        var mobile by remember { mutableStateOf("") }
        var district by remember { mutableStateOf("") }
        var gstin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("New Shop Branch") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(code, { code = it }, label = { Text("Branch Code (e.g. BR-01)") }, singleLine = true)
                    OutlinedTextField(name, { name = it }, label = { Text("Branch Name") }, singleLine = true)
                    OutlinedTextField(address, { address = it }, label = { Text("Address") }, singleLine = true)
                    OutlinedTextField(district, { district = it }, label = { Text("District") }, singleLine = true)
                    OutlinedTextField(mobile, { mobile = it.filter { c -> c.isDigit() }.take(10) }, label = { Text("Mobile") }, singleLine = true)
                    OutlinedTextField(gstin, { gstin = it }, label = { Text("GSTIN (Optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = { onCreateBranch(CreateBranchRequest(code.trim(), name.trim(), address.trim(), mobile, district.trim(), gstin.ifBlank { null })) { showAdd = false } },
                    enabled = code.isNotBlank() && name.isNotBlank(),
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }
}

// ─── 3. Centralized Consolidated Business Reports ────────────────────────────
@Composable
fun AdminConsolidatedReportsPane(
    report: ConsolidatedReportResponse,
    onLoadReport: (String) -> Unit,
) {
    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(ConsolidatedReportType.SALES) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Consolidated Business Reports", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                ConsolidatedReportType.entries.forEach { t ->
                    FilterChip(
                        selected = selectedType == t,
                        onClick = {
                            selectedType = t
                            onLoadReport(t.apiValue)
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { MasterAdminExporter.exportReportPdf(context, report, false) }, enabled = report.rows.isNotEmpty(), modifier = Modifier.weight(1f).height(48.dp)) { Text("PDF") }
                OutlinedButton(onClick = { MasterAdminExporter.exportReportCsv(context, report) }, enabled = report.rows.isNotEmpty(), modifier = Modifier.weight(1f).height(48.dp)) { Text("Excel") }
                OutlinedButton(onClick = { MasterAdminExporter.exportReportPdf(context, report, true) }, enabled = report.rows.isNotEmpty(), modifier = Modifier.weight(1f).height(48.dp)) { Text("Print") }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(report.title.ifBlank { selectedType.label }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${report.from} to ${report.to}  •  ${report.rows.size} rows  •  Total: ${CurrencyFormatter.formatInr(report.totalAmount)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (report.rows.isEmpty()) {
            item { Text("Tap a report chip above to load live consolidated data.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(report.rows.take(100)) { row ->
                Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Text(row.joinToString("  •  "), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}

// ─── 4. Secure Append-Only Audit Logs ────────────────────────────────────────
@Composable
fun AdminAuditLogsPane(
    page: AuditLogPageResponse,
    onLoadPage: (Int, String) -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(filter, { filter = it }, label = { Text("Filter Action") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(onClick = { onLoadPage(1, filter.trim()) }, modifier = Modifier.height(48.dp)) { Text("Go") }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text("Append-Only Security History • Total: ${page.total} events (Page ${page.page})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (page.items.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.History, "No Audit Events", "Logins, billing, stock, credit, branch, and permission changes are logged immutably.") }
        } else {
            items(page.items, key = { it.id }) { ev ->
                Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(ev.action, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(ev.createdAt.take(16).replace('T', ' '), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("Role: ${ev.actorRole.uppercase()}  •  Record: ${ev.entityType} ${ev.entityId?.take(8) ?: ""}", style = MaterialTheme.typography.bodySmall)
                        if (ev.reason.isNotBlank()) Text("Reason: ${ev.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onLoadPage((page.page - 1).coerceAtLeast(1), filter) }, enabled = page.page > 1, modifier = Modifier.weight(1f).height(48.dp)) { Text("Previous") }
                OutlinedButton(onClick = { onLoadPage(page.page + 1, filter) }, enabled = page.page * page.limit < page.total, modifier = Modifier.weight(1f).height(48.dp)) { Text("Next") }
            }
        }
    }
}

// ─── 5. Secure Backup & Export Management (Master Admin Only) ────────────────
@Composable
fun AdminBackupsPane(
    history: BackupHistoryResponse,
    onExport: (String, String, (BackupExportResponse) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    var confirmExport by remember { mutableStateOf<Pair<String, String>?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = StatusDueBg, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Backup Security Notice", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = StatusDueText)
                    Text(
                        "Automated backups configured: ${if (history.automatedBackupsConfigured) "Yes" else "No (manual backend exports enabled)"}. " +
                            "Exports contain sensitive farmer data — store encrypted and restrict access.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusDueText,
                    )
                    if (history.restoreProcedure.isNotBlank()) {
                        Text(history.restoreProcedure, style = MaterialTheme.typography.labelSmall, color = StatusDueText)
                    }
                }
            }
        }
        item {
            val exports = listOf(
                Triple("Full Database Backup (JSON)", "full_backup", "json"),
                Triple("Farmer Accounts (CSV)", "farmers", "csv"),
                Triple("Bills (CSV)", "bills", "csv"),
                Triple("Payments (CSV)", "payments", "csv"),
                Triple("Farmer Ledger (CSV)", "ledger", "csv"),
                Triple("Inventory (CSV)", "inventory", "csv"),
                Triple("Suppliers (CSV)", "suppliers", "csv"),
                Triple("Field Visits (CSV)", "field_visits", "csv"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                exports.forEach { (label, type, fmt) ->
                    Button(
                        onClick = { confirmExport = type to fmt },
                        colors = ButtonDefaults.buttonColors(containerColor = if (type == "full_backup") ForestGreen else FreshGreen),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.Rounded.Backup, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(label)
                    }
                }
            }
        }
        item { Text("Export History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (history.items.isEmpty()) {
            item { Text("No backup exports recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(history.items, key = { it.id }) { entry ->
                Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("${entry.exportType.uppercase()} (${entry.format.uppercase()}) • ${entry.recordCount} rows", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("${entry.createdAt.take(16).replace('T', ' ')}  •  ${entry.byteSize} bytes", style = MaterialTheme.typography.bodySmall)
                        Text("SHA-256: ${entry.sha256Checksum.take(24)}…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    confirmExport?.let { (type, fmt) ->
        AlertDialog(
            onDismissRequest = { confirmExport = null },
            title = { Text("Confirm Secure Export") },
            text = { Text("Export '$type' as $fmt? This action is logged in audit history and contains sensitive business records.") },
            confirmButton = {
                Button(onClick = {
                    confirmExport = null
                    onExport(type, fmt) { resp -> MasterAdminExporter.shareBackupFile(context, resp) }
                }) { Text("Generate & Download") }
            },
            dismissButton = { TextButton(onClick = { confirmExport = null }) { Text("Cancel") } },
        )
    }
}

// ─── 6. Centralized Admin Settings ───────────────────────────────────────────
@Composable
fun AdminSettingsPane(
    settings: MasterAdminSettings,
    onSave: (MasterAdminSettings) -> Unit,
) {
    var businessName by remember(settings) { mutableStateOf(settings.businessName) }
    var address by remember(settings) { mutableStateOf(settings.address) }
    var phone by remember(settings) { mutableStateOf(settings.phone) }
    var email by remember(settings) { mutableStateOf(settings.email) }
    var gstin by remember(settings) { mutableStateOf(settings.gstin.orEmpty()) }
    var stateCode by remember(settings) { mutableStateOf(settings.stateCode) }
    var gstEnabled by remember(settings) { mutableStateOf(settings.gstEnabled) }
    var invoicePrefix by remember(settings) { mutableStateOf(settings.invoicePrefix) }
    var receiptPrefix by remember(settings) { mutableStateOf(settings.receiptPrefix) }
    var farmerPrefix by remember(settings) { mutableStateOf(settings.farmerIdPrefix) }
    var defaultCredit by remember(settings) { mutableStateOf(settings.creditDefaultLimit.toString()) }
    var defaultDueDays by remember(settings) { mutableStateOf(settings.creditDefaultDueDays.toString()) }
    var stockAlert by remember(settings) { mutableStateOf(settings.stockAlertDefault.toString()) }
    var multiBranch by remember(settings) { mutableStateOf(settings.multiBranchEnabled) }
    var notifications by remember(settings) { mutableStateOf(settings.notificationsEnabled) }
    var lang by remember(settings) { mutableStateOf(settings.defaultLanguage) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Centralized Admin Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                StatusBadge("WhatsApp: ${if (settings.whatsappConfigured) "READY" else "BACKEND ENV"}", if (settings.whatsappConfigured) StatusPaidText else StatusInfoText, if (settings.whatsappConfigured) StatusPaidBg else StatusInfoBg)
                StatusBadge("SMS OTP: ${if (settings.smsOtpConfigured) "READY" else "BACKEND ENV"}", if (settings.smsOtpConfigured) StatusPaidText else StatusInfoText, if (settings.smsOtpConfigured) StatusPaidBg else StatusInfoBg)
                StatusBadge("Auto Backup: ${if (settings.automatedBackupsConfigured) "ON" else "OFF"}", StatusInfoText, StatusInfoBg)
            }
        }
        item { OutlinedTextField(businessName, { businessName = it }, label = { Text("Business Name") }, modifier = Modifier.fillMaxWidth()) }
        item { OutlinedTextField(address, { address = it }, label = { Text("Business Address") }, modifier = Modifier.fillMaxWidth()) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, modifier = Modifier.weight(1f))
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(gstin, { gstin = it }, label = { Text("GSTIN (Optional)") }, modifier = Modifier.weight(1.4f))
                OutlinedTextField(stateCode, { stateCode = it }, label = { Text("State") }, modifier = Modifier.weight(0.6f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(invoicePrefix, { invoicePrefix = it }, label = { Text("Invoice Prefix") }, modifier = Modifier.weight(1f))
                OutlinedTextField(receiptPrefix, { receiptPrefix = it }, label = { Text("Receipt Prefix") }, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(farmerPrefix, { farmerPrefix = it }, label = { Text("Farmer ID Prefix") }, modifier = Modifier.weight(1f))
                OutlinedTextField(stockAlert, { stockAlert = it.filter { c -> c.isDigit() } }, label = { Text("Stock Alert") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(defaultCredit, { defaultCredit = it }, label = { Text("Default Credit ₹") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(defaultDueDays, { defaultDueDays = it.filter { c -> c.isDigit() } }, label = { Text("Due Days") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = lang == "en", onClick = { lang = "en" }, label = { Text("English Default") })
                FilterChip(selected = lang == "ta", onClick = { lang = "ta" }, label = { Text("Tamil Default") })
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("GST Billing Enabled")
                    Switch(checked = gstEnabled, onCheckedChange = { gstEnabled = it })
                }
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Notifications Enabled")
                    Switch(checked = notifications, onCheckedChange = { notifications = it })
                }
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Optional Multi-Branch Mode")
                    Switch(checked = multiBranch, onCheckedChange = { multiBranch = it })
                }
            }
        }
        item {
            Button(
                onClick = {
                    onSave(
                        settings.copy(
                            businessName = businessName.trim(),
                            address = address.trim(),
                            phone = phone.trim(),
                            email = email.trim(),
                            gstin = gstin.ifBlank { null },
                            stateCode = stateCode.trim(),
                            gstEnabled = gstEnabled,
                            invoicePrefix = invoicePrefix.trim().ifBlank { "SKAS-INV-" },
                            receiptPrefix = receiptPrefix.trim().ifBlank { "SKAS-RCP-" },
                            farmerIdPrefix = farmerPrefix.trim().ifBlank { "SKAS-F" },
                            creditDefaultLimit = defaultCredit.toDoubleOrNull() ?: 0.0,
                            creditDefaultDueDays = defaultDueDays.toIntOrNull() ?: 30,
                            stockAlertDefault = stockAlert.toIntOrNull() ?: 10,
                            notificationsEnabled = notifications,
                            multiBranchEnabled = multiBranch,
                            defaultLanguage = lang,
                        ),
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = ForestGreen),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("save_master_settings_btn"),
            ) { Text("Save Centralized Settings") }
        }
    }
}
