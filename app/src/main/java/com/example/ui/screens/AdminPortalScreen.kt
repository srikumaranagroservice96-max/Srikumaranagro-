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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.localization.stringsFor
import com.example.data.model.CreateBillLineRequest
import com.example.data.model.CreateFarmerRequest
import com.example.data.model.CreateProductRequest
import com.example.data.model.CreateStaffRequest
import com.example.data.model.CreditStatus
import com.example.data.model.Farmer
import com.example.data.model.PaymentMode
import com.example.data.model.RecordPaymentRequest
import com.example.data.model.StaffUser
import com.example.data.model.UpdateFarmerCreditRequest
import com.example.data.model.UpdateVisitRequest
import com.example.data.model.UserRole
import com.example.data.model.VisitStatus
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.StatusBadge
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.CreditGreen
import com.example.ui.theme.DebitRed
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.PrimaryInk
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.agroDebitInk
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.ui.viewmodel.AdminTab
import com.example.ui.viewmodel.MainUiState
import com.example.util.CurrencyFormatter
import java.util.UUID

@Composable
fun AdminPortalScreen(
    staff: StaffUser,
    role: UserRole,
    uiState: MainUiState,
    onSelectTab: (AdminTab) -> Unit,
    onToggleLanguage: () -> Unit,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
    onAddFarmer: (CreateFarmerRequest, () -> Unit) -> Unit,
    onToggleFarmerActive: (Farmer) -> Unit,
    onViewFarmerLedger: (Farmer) -> Unit,
    onClearFarmerLedger: () -> Unit,
    onAddProduct: (CreateProductRequest, () -> Unit) -> Unit,
    onCreateBill: (String, List<CreateBillLineRequest>, Double, String, String, () -> Unit) -> Unit,
    onRecordPayment: (RecordPaymentRequest, () -> Unit) -> Unit,
    onUpdateVisit: (String, UpdateVisitRequest, () -> Unit) -> Unit,
    onCreateStaff: (CreateStaffRequest, () -> Unit) -> Unit,
    onSendBillWhatsApp: (String) -> Unit,
    onSendPaymentWhatsApp: (String) -> Unit,
    onSendStatementWhatsApp: (String, String, String, String?, String?) -> Unit,
    onSendReminderWhatsApp: (String) -> Unit,
    onSendManualWhatsApp: (String, String, String) -> Unit,
    onSendBulkWhatsApp: (com.example.data.model.SendWhatsAppBulkRequest, (com.example.data.model.SendWhatsAppBulkResponse) -> Unit) -> Unit,
    onRetryWhatsApp: (String) -> Unit,
    onRefreshWhatsAppHub: (String, String, String) -> Unit,
    onUpdateWhatsAppTemplate: (String, com.example.data.model.UpdateWhatsAppTemplateRequest) -> Unit,
    onSaveReminderSettings: (com.example.data.model.ReminderSettings) -> Unit,
    onToggleFarmerConsent: (Farmer) -> Unit,
    onUpdateFarmerCredit: (String, UpdateFarmerCreditRequest, () -> Unit) -> Unit,
    onRequestCreditOverride: (String, Double, Double, String) -> Unit,
    onReviewCreditOverride: (String, Boolean) -> Unit,
    onRefreshBusinessReport: (String?, String?) -> Unit,
    onAdjustStock: (com.example.data.model.AdjustStockRequest, () -> Unit) -> Unit,
    onTransferStock: (com.example.data.model.TransferStockRequest, () -> Unit) -> Unit,
    onUpdateInventoryProduct: (String, Map<String, Any?>, () -> Unit) -> Unit,
    onToggleBatchRecall: (String, Boolean, String) -> Unit,
    onToggleAllowNegativeStock: (Boolean) -> Unit,
    onCreateSupplier: (com.example.data.model.CreateSupplierRequest, () -> Unit) -> Unit,
    onOpenSupplierLedger: (String) -> Unit,
    onCloseSupplierLedger: () -> Unit,
    onRecordSupplierPayment: (com.example.data.model.RecordSupplierPaymentRequest, () -> Unit) -> Unit,
    onCreatePurchaseEntry: (com.example.data.model.CreatePurchaseEntryRequest, () -> Unit) -> Unit,
    onConfirmPurchaseEntry: (String) -> Unit,
    onLoadStockReport: (String, String?, String?, String?, String?) -> Unit,
    // Phase 5 callbacks
    onLookupBarcode: (String, (com.example.data.model.BarcodeLookupResponse) -> Unit) -> Unit,
    onSubmitPosBill: (com.example.data.model.PosBillRequest, (com.example.data.model.PosBillReceipt) -> Unit) -> Unit,
    onClearPosReceipt: () -> Unit,
    onSaveBusinessSettings: (com.example.data.model.BusinessSettings, () -> Unit) -> Unit,
    onLoadCashBookDate: (String) -> Unit,
    onAddCashBookEntry: (com.example.data.model.CreateCashBookEntryRequest, () -> Unit) -> Unit,
    onLoadShopClosingDate: (String) -> Unit,
    onCloseDay: (String, Double, String) -> Unit,
    onReopenDay: (String, String) -> Unit,
    onLoadAccountingReport: (String, String, String, String) -> Unit,
    // Phase 6 callbacks
    onSaveLoyaltySettings: (com.example.data.model.LoyaltySettings, () -> Unit) -> Unit,
    onCreateReward: (com.example.data.model.CreateRewardRequest, () -> Unit) -> Unit,
    onAdjustLoyaltyPoints: (String, Int, String, () -> Unit) -> Unit,
    onUpdateFarmerMembership: (String, String, String, () -> Unit) -> Unit,
    onReviewReferral: (String, String, String) -> Unit,
    onCreateOffer: (com.example.data.model.CreateOfferRequest, () -> Unit) -> Unit,
    onToggleOfferActive: (String, Boolean) -> Unit,
    // Phase 8 callbacks
    onLoadMasterDashboard: (String, String?, String?, String?) -> Unit,
    onUpdateFarmerProfile: (String, com.example.data.model.UpdateFarmerProfileRequest, () -> Unit) -> Unit,
    onCreateMasterStaff: (com.example.data.model.MasterCreateStaffRequest, () -> Unit) -> Unit,
    onUpdateMasterStaff: (String, com.example.data.model.UpdateStaffRequest, () -> Unit) -> Unit,
    onCreateBranch: (com.example.data.model.CreateBranchRequest, () -> Unit) -> Unit,
    onToggleBranchActive: (String, Boolean) -> Unit,
    onLoadConsolidatedReport: (String) -> Unit,
    onLoadAuditLogs: (Int, String) -> Unit,
    onExportBackup: (String, String, (com.example.data.model.BackupExportResponse) -> Unit) -> Unit,
    onSaveMasterSettings: (com.example.data.model.MasterAdminSettings) -> Unit,
    // Phase 9 callbacks
    onScanFarmerQr: (String) -> Unit,
    onClearScannedFarmer: () -> Unit,
    onVerifyBillCode: (String) -> Unit,
    onAdminRevokeQr: (String, String) -> Unit,
    onAdminRegenerateQr: (String) -> Unit,
    onAdminReviewCertificate: (String, Boolean, String) -> Unit,
    onSaveSupportSettings: (com.example.data.model.SupportConfigResponse) -> Unit,
    // Phase 11 callbacks
    onSaveOfflineDraft: (String, String, List<com.example.data.model.OfflineDraftLine>, Double, String, String) -> Unit,
    onSyncOfflineDrafts: () -> Unit,
    onRetryOfflineDraft: (String) -> Unit,
    onDeleteOfflineDraft: (String) -> Unit,
    // Push Notifications Control Panel callbacks
    onRefreshAdminNotifications: (String) -> Unit,
    onSearchNotificationFarmers: (String) -> Unit,
    onPreviewAdminNotification: (com.example.data.model.NotificationPreviewRequest) -> Unit,
    onClearNotificationPreview: () -> Unit,
    onProcessScheduledCampaigns: () -> Unit,
    onToggleAdminNotificationCategory: (String, Boolean, Boolean) -> Unit,
    onSaveAdminReminderSchedule: (com.example.data.model.ReminderScheduleSettings) -> Unit,
    onSaveAdminNotificationBranding: (com.example.data.model.NotificationBrandingSettings) -> Unit,
    onSendAdminNotificationCampaign: (com.example.data.model.CreateNotificationCampaignRequest, () -> Unit) -> Unit,
    onRunAdminCreditReminders: () -> Unit,
    onRetryAdminNotificationLog: (String) -> Unit,
    // Phase 3: Automated Credit Reminder System callbacks
    onRefreshCreditCollection: (String) -> Unit,
    onUpdateCreditStage: (String, com.example.data.model.UpdateCreditStageRequest) -> Unit,
    onSaveCreditQuietHours: (com.example.data.model.CreditReminderSettings) -> Unit,
    onToggleFarmerRemindersPaused: (String, Boolean, String) -> Unit,
    onRunCreditReminderScheduler: (Boolean) -> Unit,
    onRetryCreditSchedule: (String) -> Unit,
    // Phase 5: Admin Digital Passbook Control callbacks
    onOpenAdminFarmerPassbook: (String, String, String?, String?, String) -> Unit,
    onRecordAdminLedgerAdjustment: (String, com.example.data.model.AdminPassbookAdjustmentRequest, () -> Unit) -> Unit,
    onReverseAdminLedgerEntry: (String, String, String, () -> Unit) -> Unit,
    onResolveAdminCorrectionRequest: (String, String, String, () -> Unit) -> Unit,
) {
    val s = stringsFor(uiState.language)
    val allowedTabs = remember(role) {
        when (role) {
            UserRole.MASTER_ADMIN -> AdminTab.entries
            UserRole.BRANCH_MANAGER -> listOf(
                AdminTab.OVERVIEW,
                AdminTab.OFFLINE_BILLING,
                AdminTab.FARMERS,
                AdminTab.PASSBOOK,
                AdminTab.CREDIT_COLLECTION,
                AdminTab.PRODUCTS,
                AdminTab.VISITS,
                AdminTab.WHATSAPP,
                AdminTab.NOTIFICATIONS,
                AdminTab.QR_SCANNER,
                AdminTab.SELF_SERVICE_ADMIN,
                AdminTab.MASTER_REPORTS,
                AdminTab.STAFF,
                AdminTab.BRANCHES,
            )
            UserRole.STOCK_MANAGER -> listOf(
                AdminTab.INVENTORY,
                AdminTab.PURCHASES,
                AdminTab.SUPPLIERS,
                AdminTab.PRODUCTS,
                AdminTab.STOCK_REPORTS,
            )
            UserRole.BILLING_STAFF -> listOf(
                AdminTab.OVERVIEW,
                AdminTab.POS,
                AdminTab.OFFLINE_BILLING,
                AdminTab.QR_SCANNER,
                AdminTab.FARMERS,
                AdminTab.PASSBOOK,
                AdminTab.CREDIT,
                AdminTab.OVERDUE,
                AdminTab.INVENTORY,
                AdminTab.BILLING,
                AdminTab.PAYMENTS,
                AdminTab.CASH_BOOK,
                AdminTab.SHOP_CLOSING,
                AdminTab.VISITS,
                AdminTab.WHATSAPP,
                AdminTab.LOYALTY,
                AdminTab.REPORTS,
                AdminTab.ACCOUNTING_REPORTS,
            )
            UserRole.COLLECTION_STAFF -> listOf(AdminTab.COLLECTOR, AdminTab.PASSBOOK, AdminTab.CREDIT_COLLECTION, AdminTab.QR_SCANNER, AdminTab.OVERDUE, AdminTab.PAYMENTS)
            UserRole.FIELD_OFFICER -> listOf(AdminTab.VISITS, AdminTab.QR_SCANNER)
            UserRole.FARMER -> emptyList()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Admin Header
        Surface(color = ForestGreen, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.adminDashboard, style = MaterialTheme.typography.titleLarge, color = PureWhite, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("${staff.fullName.ifBlank { staff.email }} • ${role.apiValue.replace('_', ' ').uppercase()}", style = MaterialTheme.typography.bodySmall, color = SoftMintContainer, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LanguageTogglePill(uiState.language, onToggleLanguage, onDarkBackground = true)
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Rounded.Refresh, s.refresh, tint = androidx.compose.ui.graphics.Color.White)
                        }
                        IconButton(onClick = onSignOut, modifier = Modifier.testTag("admin_sign_out_button")) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, s.signOut, tint = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    allowedTabs.forEach { tab ->
                        val label = when (tab) {
                            AdminTab.OVERVIEW -> s.overview
                            AdminTab.POS -> "POS"
                            AdminTab.OFFLINE_BILLING -> "Offline"
                            AdminTab.FARMERS -> s.farmers
                            AdminTab.PASSBOOK -> "Passbook"
                            AdminTab.CREDIT -> "Credit"
                            AdminTab.OVERDUE -> "Overdue"
                            AdminTab.CREDIT_COLLECTION -> "Credit Hub"
                            AdminTab.INVENTORY -> "Inventory"
                            AdminTab.PURCHASES -> "Purchases"
                            AdminTab.SUPPLIERS -> "Suppliers"
                            AdminTab.PRODUCTS -> s.products
                            AdminTab.BILLING -> s.billing
                            AdminTab.PAYMENTS -> s.payments
                            AdminTab.CASH_BOOK -> "Cash Book"
                            AdminTab.SHOP_CLOSING -> "Day Close"
                            AdminTab.COLLECTOR -> "Collector"
                            AdminTab.VISITS -> s.fieldVisits
                            AdminTab.WHATSAPP -> s.whatsappTab
                            AdminTab.NOTIFICATIONS -> "Alerts"
                            AdminTab.QR_SCANNER -> "QR Scan"
                            AdminTab.SELF_SERVICE_ADMIN -> "Self-Svc"
                            AdminTab.LOYALTY -> "Rewards"
                            AdminTab.REPORTS -> "Reports"
                            AdminTab.MASTER_REPORTS -> "Biz Rpts"
                            AdminTab.ACCOUNTING_REPORTS -> "Acct Rpts"
                            AdminTab.STOCK_REPORTS -> "Stock Rpts"
                            AdminTab.STAFF -> s.staff
                            AdminTab.BRANCHES -> "Branches"
                            AdminTab.AUDIT_LOGS -> "Audit"
                            AdminTab.BACKUPS -> "Backups"
                            AdminTab.SETTINGS -> "Settings"
                        }
                        FilterChip(
                            selected = uiState.adminTab == tab,
                            onClick = { onSelectTab(tab) },
                            label = { Text(label, fontWeight = if (uiState.adminTab == tab) FontWeight.Bold else FontWeight.Medium) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ForestGreenDark,
                                labelColor = PureWhite,
                                selectedContainerColor = PureWhite,
                                selectedLabelColor = ForestGreenDark,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = uiState.adminTab == tab,
                                borderColor = SoftMintContainer.copy(alpha = 0.55f),
                                selectedBorderColor = PureWhite,
                            ),
                        )
                    }
                }
            }
        }

        if (uiState.isLoading) {
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (!uiState.isOnline) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Offline — showing cached data where available. Changes will resume once reconnected.",
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        if (!uiState.statusMessage.isNullOrBlank()) {
            Surface(color = StatusPaidBg, modifier = Modifier.fillMaxWidth()) {
                Text(uiState.statusMessage, color = StatusPaidText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
        }
        if (!uiState.errorMessage.isNullOrBlank()) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Text(uiState.errorMessage, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
        }

        when (uiState.adminTab) {
            AdminTab.OVERVIEW -> if (role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER) {
                MasterAdminDashboardPane(
                    role = role,
                    dashboard = uiState.masterDashboard,
                    selectedRange = uiState.masterRange,
                    customFrom = uiState.masterCustomFrom,
                    customTo = uiState.masterCustomTo,
                    branches = uiState.branches,
                    selectedBranchId = uiState.selectedBranchId,
                    onChangeRange = onLoadMasterDashboard,
                    onNavigateTab = onSelectTab,
                )
            } else {
                AdminOverviewPane(uiState)
            }
            AdminTab.POS -> AdminPosBillingPane(
                farmers = uiState.adminFarmers,
                products = uiState.inventoryProducts.ifEmpty { uiState.adminProducts },
                businessSettings = uiState.businessSettings,
                isMasterAdmin = role == UserRole.MASTER_ADMIN,
                lastReceipt = uiState.lastPosReceipt,
                onLookupBarcode = onLookupBarcode,
                onSubmitPosBill = onSubmitPosBill,
                onClearReceipt = onClearPosReceipt,
                onSaveBusinessSettings = onSaveBusinessSettings,
                onRequestCreditOverride = onRequestCreditOverride,
            )
            AdminTab.OFFLINE_BILLING -> AdminOfflineBillingPane(
                isOnline = uiState.isOnline,
                farmers = uiState.adminFarmers,
                catalog = uiState.offlineCatalog,
                catalogSnapshotAt = uiState.offlineCatalogSnapshotAt,
                drafts = uiState.offlineBillDrafts,
                onSaveDraft = onSaveOfflineDraft,
                onSyncNow = onSyncOfflineDrafts,
                onRetryDraft = onRetryOfflineDraft,
                onDeleteDraft = onDeleteOfflineDraft,
            )
            AdminTab.FARMERS -> AdminFarmersPane(
                uiState,
                onAddFarmer,
                onToggleFarmerActive,
                onViewFarmerLedger,
                onClearFarmerLedger,
                onUpdateFarmerProfile,
            )
            AdminTab.PASSBOOK -> AdminPassbookControlPane(
                role = role,
                farmers = uiState.adminFarmers,
                selectedPassbook = uiState.adminSelectedPassbook,
                correctionRequests = uiState.adminCorrectionRequests,
                isLoading = uiState.isLoading,
                onOpenFarmerPassbook = onOpenAdminFarmerPassbook,
                onRecordAdjustment = onRecordAdminLedgerAdjustment,
                onReverseEntry = onReverseAdminLedgerEntry,
                onResolveCorrection = onResolveAdminCorrectionRequest,
            )
            AdminTab.CREDIT -> AdminCreditManagementPane(
                role = role,
                uiState = uiState,
                onUpdateCredit = onUpdateFarmerCredit,
                onReviewOverride = onReviewCreditOverride,
            )
            AdminTab.OVERDUE -> AdminOverduePane(
                uiState = uiState,
                onSendReminder = onSendReminderWhatsApp,
                onRecordCollectionClick = { onSelectTab(AdminTab.PAYMENTS) },
            )
            AdminTab.CREDIT_COLLECTION -> AdminCreditCollectionPane(
                isMasterAdmin = role == UserRole.MASTER_ADMIN,
                canPauseFarmers = role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER,
                dashboard = uiState.creditCollectionDashboard,
                onRefresh = onRefreshCreditCollection,
                onUpdateStage = onUpdateCreditStage,
                onSaveQuietHours = onSaveCreditQuietHours,
                onToggleFarmerPause = onToggleFarmerRemindersPaused,
                onRunScheduler = onRunCreditReminderScheduler,
                onRetrySchedule = onRetryCreditSchedule,
            )
            AdminTab.INVENTORY -> AdminInventoryPane(
                role = role,
                uiState = uiState,
                onAdjustStock = onAdjustStock,
                onTransferStock = onTransferStock,
                onUpdateProduct = onUpdateInventoryProduct,
                onToggleBatchRecall = onToggleBatchRecall,
                onToggleAllowNegative = onToggleAllowNegativeStock,
            )
            AdminTab.PURCHASES -> AdminPurchasesPane(
                uiState = uiState,
                onCreatePurchase = onCreatePurchaseEntry,
                onConfirmPurchase = onConfirmPurchaseEntry,
            )
            AdminTab.SUPPLIERS -> AdminSuppliersPane(
                uiState = uiState,
                onCreateSupplier = onCreateSupplier,
                onOpenLedger = onOpenSupplierLedger,
                onCloseLedger = onCloseSupplierLedger,
                onRecordPayment = onRecordSupplierPayment,
            )
            AdminTab.PRODUCTS -> AdminProductsPane(uiState, onAddProduct)
            AdminTab.BILLING -> AdminBillingPane(uiState, onCreateBill, onSendBillWhatsApp, onRequestCreditOverride)
            AdminTab.PAYMENTS -> AdminPaymentsPane(uiState, onRecordPayment)
            AdminTab.CASH_BOOK -> AdminCashBookPane(
                summary = uiState.cashBookSummary,
                onLoadDate = onLoadCashBookDate,
                onAddEntry = onAddCashBookEntry,
            )
            AdminTab.SHOP_CLOSING -> AdminShopClosingPane(
                summary = uiState.shopClosingSummary,
                isMasterAdmin = role == UserRole.MASTER_ADMIN,
                onLoadDate = onLoadShopClosingDate,
                onCloseDay = onCloseDay,
                onReopenDay = onReopenDay,
            )
            AdminTab.COLLECTOR -> CollectorDashboardPane(
                uiState = uiState,
                onCollectClick = { onSelectTab(AdminTab.PAYMENTS) },
            )
            AdminTab.VISITS -> AdminVisitsPane(uiState, onUpdateVisit)
            AdminTab.WHATSAPP -> AdminWhatsAppCenterPane(
                role = role,
                uiState = uiState,
                onSendBill = onSendBillWhatsApp,
                onSendPayment = onSendPaymentWhatsApp,
                onSendStatement = onSendStatementWhatsApp,
                onSendReminder = onSendReminderWhatsApp,
                onSendManual = onSendManualWhatsApp,
                onSendBulk = onSendBulkWhatsApp,
                onRetryMessage = onRetryWhatsApp,
                onRefreshHub = onRefreshWhatsAppHub,
                onUpdateTemplate = onUpdateWhatsAppTemplate,
                onSaveReminderSettings = onSaveReminderSettings,
                onToggleConsent = onToggleFarmerConsent,
            )
            AdminTab.NOTIFICATIONS -> AdminNotificationsPane(
                isMasterAdmin = role == UserRole.MASTER_ADMIN,
                overview = uiState.adminNotificationsOverview,
                logs = uiState.adminNotificationLogs,
                logFilter = uiState.adminNotificationLogFilter,
                farmerSearchResults = uiState.notificationFarmerSearchResults,
                previewResult = uiState.notificationPreview,
                onRefresh = onRefreshAdminNotifications,
                onSearchFarmers = onSearchNotificationFarmers,
                onPreviewNotification = onPreviewAdminNotification,
                onClearPreview = onClearNotificationPreview,
                onProcessScheduled = onProcessScheduledCampaigns,
                onToggleCategory = onToggleAdminNotificationCategory,
                onSaveSchedule = onSaveAdminReminderSchedule,
                onSaveBranding = onSaveAdminNotificationBranding,
                onSendCampaign = onSendAdminNotificationCampaign,
                onRunCreditReminders = onRunAdminCreditReminders,
                onRetryLog = onRetryAdminNotificationLog,
            )
            AdminTab.QR_SCANNER -> AdminQrScannerPane(
                role = role,
                scannedFarmer = uiState.lastScannedFarmer,
                onScanInput = onScanFarmerQr,
                onVerifyBillCode = onVerifyBillCode,
                onClearScanned = onClearScannedFarmer,
                onNavigateTab = onSelectTab,
            )
            AdminTab.SELF_SERVICE_ADMIN -> AdminPhase9ControlPane(
                isMasterAdmin = role == UserRole.MASTER_ADMIN,
                overview = uiState.adminPhase9Overview,
                onRevokeQr = onAdminRevokeQr,
                onRegenerateQr = onAdminRegenerateQr,
                onReviewCertificate = onAdminReviewCertificate,
                onSaveSupportSettings = onSaveSupportSettings,
            )
            AdminTab.LOYALTY -> AdminLoyaltyPane(
                dashboard = uiState.adminLoyaltyDashboard,
                isMasterAdmin = role == UserRole.MASTER_ADMIN,
                onSaveSettings = onSaveLoyaltySettings,
                onCreateReward = onCreateReward,
                onAdjustPoints = onAdjustLoyaltyPoints,
                onUpdateMembership = onUpdateFarmerMembership,
                onReviewReferral = onReviewReferral,
                onCreateOffer = onCreateOffer,
                onToggleOfferActive = onToggleOfferActive,
            )
            AdminTab.REPORTS -> AdminReportsPane(
                role = role,
                uiState = uiState,
                onRefreshRange = onRefreshBusinessReport,
            )
            AdminTab.MASTER_REPORTS -> AdminConsolidatedReportsPane(
                report = uiState.consolidatedReport,
                onLoadReport = onLoadConsolidatedReport,
            )
            AdminTab.ACCOUNTING_REPORTS -> AdminAccountingReportsPane(
                report = uiState.activeAccountingReport,
                onLoadReport = onLoadAccountingReport,
            )
            AdminTab.STOCK_REPORTS -> AdminStockReportsPane(
                uiState = uiState,
                onLoadReport = onLoadStockReport,
            )
            AdminTab.STAFF -> AdminStaffControlPane(
                isMasterAdmin = role == UserRole.MASTER_ADMIN,
                staffList = uiState.adminStaff,
                performance = uiState.staffPerformance,
                branches = uiState.branches,
                onCreateStaff = onCreateMasterStaff,
                onUpdateStaff = onUpdateMasterStaff,
            )
            AdminTab.BRANCHES -> AdminBranchesPane(
                isMasterAdmin = role == UserRole.MASTER_ADMIN,
                branches = uiState.branches,
                multiBranchEnabled = uiState.masterSettings.multiBranchEnabled,
                onCreateBranch = onCreateBranch,
                onToggleBranch = onToggleBranchActive,
            )
            AdminTab.AUDIT_LOGS -> AdminAuditLogsPane(
                page = uiState.auditLogPage,
                onLoadPage = onLoadAuditLogs,
            )
            AdminTab.BACKUPS -> AdminBackupsPane(
                history = uiState.backupHistory,
                onExport = onExportBackup,
            )
            AdminTab.SETTINGS -> AdminSettingsPane(
                settings = uiState.masterSettings,
                onSave = onSaveMasterSettings,
            )
        }
    }
}

@Composable
private fun AdminOverviewPane(uiState: MainUiState) {
    val totalOutstanding = remember(uiState.adminFarmers) { uiState.adminFarmers.sumOf { it.outstandingBalance } }
    val openVisits = remember(uiState.adminVisits) { uiState.adminVisits.count { VisitStatus.fromApi(it.status) !in listOf(VisitStatus.COMPLETED, VisitStatus.CANCELLED) } }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Total Farmers", "${uiState.adminFarmers.size}", Icons.Rounded.Group, ForestGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Total Outstanding", CurrencyFormatter.formatInr(totalOutstanding), Icons.Rounded.Payments, DebitRed, modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                SummaryMetricCard("Active Products", "${uiState.adminProducts.size}", Icons.Rounded.Inventory2, ForestGreen, modifier = Modifier.weight(1f))
                SummaryMetricCard("Open Field Visits", "$openVisits", Icons.Rounded.Agriculture, StatusInfoText, StatusInfoBg, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AdminFarmersPane(
    uiState: MainUiState,
    onAddFarmer: (CreateFarmerRequest, () -> Unit) -> Unit,
    onToggleActive: (Farmer) -> Unit,
    onViewLedger: (Farmer) -> Unit,
    onClearLedger: () -> Unit,
    onUpdateProfile: (String, com.example.data.model.UpdateFarmerProfileRequest, () -> Unit) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<Farmer?>(null) }

    val filtered = remember(uiState.adminFarmers, search) {
        uiState.adminFarmers.filter {
            search.isBlank() ||
                it.fullName.contains(search, true) ||
                it.mobileNumber.contains(search) ||
                it.farmerCode.contains(search, true)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search name, mobile, ID...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { showAdd = true }, colors = agroPrimaryButtonColors()) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                }
            }
        }
        if (filtered.isEmpty()) {
            item {
                AgroEmptyState(Icons.Rounded.Group, "No Farmers Registered", "Tap + to register a farmer account with a unique mobile number.")
            }
        } else {
            items(filtered, key = { it.id }) { farmer ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column {
                                Text(farmer.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("${farmer.farmerCode} • ${farmer.mobileNumber} • ${farmer.village}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                CurrencyFormatter.formatInr(farmer.outstandingBalance),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (farmer.outstandingBalance > 0) DebitRed else CreditGreen,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onViewLedger(farmer) }) { Text("Ledger") }
                            OutlinedButton(onClick = { editTarget = farmer }) { Text("Edit") }
                            OutlinedButton(onClick = { onToggleActive(farmer) }) { Text(if (farmer.isActive) "Deactivate" else "Activate") }
                        }
                    }
                }
            }
        }
    }

    editTarget?.let { f ->
        var fullName by remember(f) { mutableStateOf(f.fullName) }
        var village by remember(f) { mutableStateOf(f.village) }
        var district by remember(f) { mutableStateOf(f.district) }
        var address by remember(f) { mutableStateOf(f.address) }
        var gstin by remember(f) { mutableStateOf(f.gstin.orEmpty()) }
        var reason by remember(f) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("Edit Farmer Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(fullName, { fullName = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(village, { village = it }, label = { Text("Village") }, singleLine = true)
                    OutlinedTextField(district, { district = it }, label = { Text("District") }, singleLine = true)
                    OutlinedTextField(address, { address = it }, label = { Text("Address") }, singleLine = true)
                    OutlinedTextField(gstin, { gstin = it }, label = { Text("GSTIN (Optional)") }, singleLine = true)
                    OutlinedTextField(reason, { reason = it }, label = { Text("Audit Reason") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateProfile(
                            f.id,
                            com.example.data.model.UpdateFarmerProfileRequest(fullName.trim(), village.trim(), district.trim(), address.trim(), gstin.ifBlank { null }, f.stateCode, reason.trim()),
                        ) { editTarget = null }
                    },
                    enabled = fullName.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("Cancel") } },
        )
    }

    if (showAdd) {
        var code by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var mobile by remember { mutableStateOf("") }
        var village by remember { mutableStateOf("") }
        var district by remember { mutableStateOf("") }
        var limit by remember { mutableStateOf("0") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Farmer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Farmer ID (e.g. SKAS-F0001)") }, singleLine = true)
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(value = mobile, onValueChange = { mobile = it.filter { c -> c.isDigit() }.take(10) }, label = { Text("Mobile Number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true)
                    OutlinedTextField(value = village, onValueChange = { village = it }, label = { Text("Village") }, singleLine = true)
                    OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text("District") }, singleLine = true)
                    OutlinedTextField(value = limit, onValueChange = { limit = it }, label = { Text("Credit Limit (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddFarmer(CreateFarmerRequest(code, name, mobile, village, district, limit.toDoubleOrNull() ?: 0.0)) { showAdd = false }
                    },
                    enabled = code.isNotBlank() && name.isNotBlank() && mobile.length == 10,
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }

    if (uiState.selectedAdminFarmerName != null) {
        AlertDialog(
            onDismissRequest = onClearLedger,
            title = { Text("Ledger: ${uiState.selectedAdminFarmerName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (uiState.selectedAdminFarmerLedger.isEmpty()) {
                        Text("No ledger entries yet.")
                    } else {
                        uiState.selectedAdminFarmerLedger.take(10).forEach { entry ->
                            Text("${entry.referenceNumber}: Dr ${entry.debitAmount} / Cr ${entry.creditAmount} → Bal ${CurrencyFormatter.formatInr(entry.runningBalance)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onClearLedger) { Text("Close") } },
        )
    }
}

@Composable
private fun AdminProductsPane(
    uiState: MainUiState,
    onAddProduct: (CreateProductRequest, () -> Unit) -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(onClick = { showAdd = true }, colors = agroPrimaryButtonColors(), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Add, null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add Product")
            }
        }
        if (uiState.adminProducts.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Inventory2, "No Products Added", "Add fertilizers, seeds, and pesticides for fast billing.") }
        } else {
            items(uiState.adminProducts, key = { it.id }) { p ->
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Column {
                            Text(p.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("${p.brand} • ${p.packSize} • GST ${p.gstPercent}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(CurrencyFormatter.formatInr(p.sellingPrice), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var brand by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Fertilizer") }
        var pack by remember { mutableStateOf("") }
        var sku by remember { mutableStateOf("") }
        var barcode by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("") }
        var purchaseCost by remember { mutableStateOf("") }
        var gst by remember { mutableStateOf("0") }
        var hsn by remember { mutableStateOf("") }
        var taxInclusive by remember { mutableStateOf(false) }
        var isExempt by remember { mutableStateOf(false) }
        var minAlert by remember { mutableStateOf("10") }
        var location by remember { mutableStateOf("Main Store") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Product") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Product Name") }, singleLine = true)
                    OutlinedTextField(brand, { brand = it }, label = { Text("Brand") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(category, { category = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(pack, { pack = it }, label = { Text("Pack Size") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(sku, { sku = it }, label = { Text("SKU (opt)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(barcode, { barcode = it }, label = { Text("Barcode") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(price, { price = it }, label = { Text("Sell (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(purchaseCost, { purchaseCost = it }, label = { Text("Cost (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(gst, { gst = it }, label = { Text("GST %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(hsn, { hsn = it }, label = { Text("HSN (opt)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = taxInclusive, onClick = { taxInclusive = !taxInclusive }, label = { Text("Tax Incl.") })
                        FilterChip(selected = isExempt, onClick = { isExempt = !isExempt }, label = { Text("GST Exempt") })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(minAlert, { minAlert = it }, label = { Text("Min Alert") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(location, { location = it }, label = { Text("Location") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddProduct(
                            CreateProductRequest(
                                name = name.trim(),
                                brand = brand.trim(),
                                category = category.trim().ifBlank { "General" },
                                packSize = pack.trim(),
                                sku = sku.trim().ifBlank { null },
                                barcode = barcode.trim().ifBlank { null },
                                sellingPrice = price.toDoubleOrNull() ?: 0.0,
                                purchaseCost = purchaseCost.toDoubleOrNull(),
                                gstPercent = if (isExempt) 0.0 else (gst.toDoubleOrNull() ?: 0.0),
                                minStockAlertLevel = minAlert.toDoubleOrNull() ?: 0.0,
                                storageLocation = location.trim().ifBlank { "Main Store" },
                                hsnCode = hsn.trim().ifBlank { null },
                                taxInclusive = taxInclusive,
                                isGstExempt = isExempt,
                            ),
                        ) { showAdd = false }
                    },
                    enabled = name.isNotBlank() && (price.toDoubleOrNull() ?: 0.0) > 0,
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AdminBillingPane(
    uiState: MainUiState,
    onCreateBill: (String, List<CreateBillLineRequest>, Double, String, String, () -> Unit) -> Unit,
    onSendBillWhatsApp: (String) -> Unit,
    onRequestCreditOverride: (String, Double, Double, String) -> Unit,
) {
    var farmerId by remember { mutableStateOf("") }
    var selectedProductId by remember { mutableStateOf<String?>(null) }
    var selectedBatchId by remember { mutableStateOf<String?>(null) }
    var productName by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    var price by remember { mutableStateOf("") }
    var discount by remember { mutableStateOf("0") }
    var gst by remember { mutableStateOf("0") }
    var paid by remember { mutableStateOf("0") }
    var mode by remember { mutableStateOf(PaymentMode.CASH) }
    var notes by remember { mutableStateOf("") }
    var showCreditDialog by remember { mutableStateOf(false) }

    val selectedFarmer = remember(uiState.adminFarmers, farmerId) {
        uiState.adminFarmers.firstOrNull {
            it.id == farmerId.trim() || it.farmerCode.equals(farmerId.trim(), ignoreCase = true)
        }
    }
    val selectedProduct = remember(uiState.inventoryProducts, selectedProductId) {
        uiState.inventoryProducts.firstOrNull { it.id == selectedProductId }
    }
    val productBatches = remember(uiState.productBatches, selectedProductId) {
        if (selectedProductId == null) emptyList()
        else uiState.productBatches.filter { it.productId == selectedProductId }
    }
    val selectedBatch = remember(productBatches, selectedBatchId) {
        productBatches.firstOrNull { it.id == selectedBatchId }
    }
    val batchExpiry = selectedBatch?.let { com.example.data.model.ExpiryStatus.fromApi(it.expiryStatus) }
    val batchBlocked = batchExpiry == com.example.data.model.ExpiryStatus.EXPIRED || batchExpiry == com.example.data.model.ExpiryStatus.RECALLED
    val batchNearExpiry = batchExpiry in listOf(
        com.example.data.model.ExpiryStatus.EXPIRING_30,
        com.example.data.model.ExpiryStatus.EXPIRING_60,
        com.example.data.model.ExpiryStatus.EXPIRING_90,
    )
    val reqQty = qty.toDoubleOrNull() ?: 0.0
    val insufficientStock = selectedProduct != null && !uiState.inventoryDashboard.allowNegativeStock && (
        if (selectedBatch != null) reqQty > selectedBatch.availableQuantity else reqQty > selectedProduct.currentStock
        )

    val base = reqQty * (price.toDoubleOrNull() ?: 0.0)
    val discVal = discount.toDoubleOrNull() ?: 0.0
    val taxable = (base - discVal).coerceAtLeast(0.0)
    val gstVal = taxable * ((gst.toDoubleOrNull() ?: 0.0) / 100.0)
    val previewTotal = taxable + gstVal
    val paidVal = paid.toDoubleOrNull() ?: 0.0
    val newBillDue = (previewTotal - paidVal).coerceAtLeast(0.0)
    val projectedOutstanding = (selectedFarmer?.outstandingBalance ?: 0.0) + newBillDue
    val availableCredit = ((selectedFarmer?.creditLimit ?: 0.0) - (selectedFarmer?.outstandingBalance ?: 0.0)).coerceAtLeast(0.0)
    val creditStatus = selectedFarmer?.let { CreditStatus.fromApi(it.creditStatus) }
    val creditBlocked = selectedFarmer != null && (
        creditStatus == CreditStatus.ON_HOLD ||
            creditStatus == CreditStatus.DISABLED ||
            (newBillDue > 0 && projectedOutstanding > selectedFarmer.creditLimit)
        )

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Create Atomic Bill", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Authoritative totals, credit checks, FEFO stock deduction & running balance run atomically on the server.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { OutlinedTextField(farmerId, { farmerId = it }, label = { Text("Farmer ID (UUID or Code)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        if (selectedFarmer != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (creditBlocked) StatusDueBg else StatusPaidBg,
                    contentColor = PrimaryInk,
                    border = BorderStroke(1.dp, (if (creditBlocked) StatusDueText else StatusPaidText).copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            "${selectedFarmer.fullName} (${selectedFarmer.farmerCode}) • ${creditStatus?.label ?: ""}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (creditBlocked) StatusDueText else StatusPaidText,
                        )
                        Text("Approved Credit Limit: ${CurrencyFormatter.formatInr(selectedFarmer.creditLimit)}", style = MaterialTheme.typography.bodySmall)
                        Text("Current Outstanding: ${CurrencyFormatter.formatInr(selectedFarmer.outstandingBalance)}", style = MaterialTheme.typography.bodySmall)
                        Text("Available Credit: ${CurrencyFormatter.formatInr(availableCredit)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text("Projected New Outstanding: ${CurrencyFormatter.formatInr(projectedOutstanding)}", style = MaterialTheme.typography.bodySmall, color = if (creditBlocked) DebitRed else CreditGreen, fontWeight = FontWeight.Bold)
                        if (creditBlocked) {
                            Text("Farmer Credit Limit Exceeded", style = MaterialTheme.typography.labelLarge, color = DebitRed, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        if (uiState.inventoryProducts.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Select Catalog Product (auto-deducts FEFO stock):", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        uiState.inventoryProducts.forEach { p ->
                            FilterChip(
                                selected = selectedProductId == p.id,
                                onClick = {
                                    selectedProductId = p.id
                                    selectedBatchId = null
                                    productName = p.name
                                    price = p.sellingPrice.toString()
                                    gst = p.gstPercent.toString()
                                },
                                label = { Text("${p.name} (${p.currentStock})") },
                            )
                        }
                    }
                }
            }
        }
        if (productBatches.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Batch (FEFO Order — leave unset for auto):", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        FilterChip(selected = selectedBatchId == null, onClick = { selectedBatchId = null }, label = { Text("Auto FEFO") })
                        productBatches.forEach { b ->
                            val expSt = com.example.data.model.ExpiryStatus.fromApi(b.expiryStatus)
                            FilterChip(
                                selected = selectedBatchId == b.id,
                                onClick = { selectedBatchId = b.id },
                                label = { Text("${b.batchNumber} • ${b.availableQuantity} • ${expSt.label}") },
                            )
                        }
                    }
                }
            }
        }
        if (batchBlocked) {
            item {
                Surface(shape = RoundedCornerShape(12.dp), color = StatusDueBg, modifier = Modifier.fillMaxWidth()) {
                    Text("Selected batch is ${batchExpiry?.label?.uppercase()} and CANNOT be sold.", color = StatusDueText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(10.dp))
                }
            }
        } else if (batchNearExpiry) {
            item {
                Surface(shape = RoundedCornerShape(12.dp), color = com.example.ui.theme.StatusPartialBg, modifier = Modifier.fillMaxWidth()) {
                    Text("Warning: Selected batch is ${batchExpiry?.label} (Exp: ${selectedBatch?.expiryDate ?: "—"}).", color = com.example.ui.theme.StatusPartialText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(10.dp))
                }
            }
        }
        if (insufficientStock) {
            item {
                Surface(shape = RoundedCornerShape(12.dp), color = StatusDueBg, modifier = Modifier.fillMaxWidth()) {
                    Text("Insufficient stock available (Avail: ${selectedBatch?.availableQuantity ?: selectedProduct?.currentStock ?: 0.0}). Negative stock is blocked.", color = StatusDueText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(10.dp))
                }
            }
        }
        item { OutlinedTextField(productName, { productName = it }, label = { Text("Product Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(qty, { qty = it }, label = { Text("Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(price, { price = it }, label = { Text("Price (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(discount, { discount = it }, label = { Text("Discount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(gst, { gst = it }, label = { Text("GST %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            }
        }
        item { OutlinedTextField(paid, { paid = it }, label = { Text("Amount Paid Now (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                PaymentMode.entries.forEach { m ->
                    FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.displayEn) })
                }
            }
        }
        item { OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth()) }
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Preview Total: ${CurrencyFormatter.formatInr(previewTotal)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Credit Balance Due: ${CurrencyFormatter.formatInr(newBillDue)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Button(
                onClick = {
                    if (creditBlocked) {
                        showCreditDialog = true
                    } else {
                        val line = CreateBillLineRequest(
                            productId = selectedProductId,
                            batchId = selectedBatchId,
                            batchNumber = selectedBatch?.batchNumber,
                            productName = productName,
                            brand = selectedProduct?.brand.orEmpty(),
                            packSize = selectedProduct?.packSize.orEmpty(),
                            quantity = reqQty,
                            unitPrice = price.toDoubleOrNull() ?: 0.0,
                            discountAmount = discVal,
                            gstPercent = gst.toDoubleOrNull() ?: 0.0,
                        )
                        val targetFarmerId = selectedFarmer?.id ?: farmerId.trim()
                        onCreateBill(targetFarmerId, listOf(line), paidVal, mode.apiValue, notes) {
                            selectedProductId = null
                            selectedBatchId = null
                            productName = ""
                            price = ""
                            paid = "0"
                            notes = ""
                        }
                    }
                },
                enabled = farmerId.isNotBlank() && productName.isNotBlank() && (price.toDoubleOrNull() ?: 0.0) > 0 && !batchBlocked && !insufficientStock && !uiState.isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = if (creditBlocked) DebitRed else ForestGreen),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("generate_bill_button"),
            ) {
                Icon(Icons.Rounded.ReceiptLong, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (creditBlocked) "Credit Limit Exceeded — Review" else "Generate Bill & Deduct Stock")
            }
        }
        val createdId = uiState.lastCreatedBillId
        val createdNo = uiState.lastCreatedBillNumber
        if (!createdId.isNullOrBlank()) {
            item {
                val context = androidx.compose.ui.platform.LocalContext.current
                val farmer = uiState.adminFarmers.firstOrNull { it.id == farmerId } ?: com.example.data.model.Farmer(id = farmerId)
                val previewBill = com.example.data.model.Bill(
                    id = createdId,
                    billNumber = createdNo ?: createdId,
                    farmerId = farmer.id,
                    totalAmount = previewTotal,
                    amountPaid = paid.toDoubleOrNull() ?: 0.0,
                    balanceDue = (previewTotal - (paid.toDoubleOrNull() ?: 0.0)).coerceAtLeast(0.0),
                )
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Bill Ready: ${createdNo ?: createdId}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = { onSendBillWhatsApp(createdId) },
                            colors = agroPrimaryButtonColors(),
                            modifier = Modifier.fillMaxWidth().testTag("post_bill_send_whatsapp"),
                        ) { Text("Send Bill on WhatsApp") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { com.example.util.PdfExporter.exportAndShareBillPdf(context, farmer, previewBill) },
                                modifier = Modifier.weight(1f),
                            ) { Text("Download PDF", maxLines = 1) }
                            OutlinedButton(
                                onClick = { com.example.util.PdfExporter.printBillPdf(context, farmer, previewBill) },
                                modifier = Modifier.weight(1f),
                            ) { Text("Print Bill", maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
    if (showCreditDialog && selectedFarmer != null) {
        var overrideReason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreditDialog = false },
            title = { Text("Farmer Credit Limit Exceeded", color = agroDebitInk(), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This bill would take ${selectedFarmer.fullName}'s outstanding balance to ${CurrencyFormatter.formatInr(projectedOutstanding)}, exceeding the approved credit limit of ${CurrencyFormatter.formatInr(selectedFarmer.creditLimit)} (Status: ${creditStatus?.label ?: ""}).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = overrideReason,
                        onValueChange = { overrideReason = it },
                        label = { Text("Reason for Admin Approval (optional)") },
                        singleLine = false,
                        minLines = 2,
                    )
                    Button(
                        onClick = {
                            onRequestCreditOverride(selectedFarmer.id, previewTotal, paidVal, overrideReason.trim())
                            showCreditDialog = false
                        },
                        colors = agroPrimaryButtonColors(),
                        modifier = Modifier.fillMaxWidth().testTag("request_credit_override_button"),
                    ) { Text("Request Admin Approval") }
                    OutlinedButton(
                        onClick = { showCreditDialog = false },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Collect More Payment") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = {
                        showCreditDialog = false
                        productName = ""
                        price = ""
                        paid = "0"
                        notes = ""
                    },
                ) { Text("Cancel Bill", color = agroDebitInk()) }
            },
        )
    }
}

@Composable
private fun AdminPaymentsPane(
    uiState: MainUiState,
    onRecordPayment: (RecordPaymentRequest, () -> Unit) -> Unit,
) {
    var farmerId by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(PaymentMode.UPI) }
    var note by remember { mutableStateOf("") }
    var idempotencyKey by remember { mutableStateOf(UUID.randomUUID().toString()) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Record Farmer Payment", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Payments are posted atomically with duplicate-submission protection.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { OutlinedTextField(farmerId, { farmerId = it }, label = { Text("Farmer ID (UUID)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        item { OutlinedTextField(amount, { amount = it }, label = { Text("Payment Amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth()) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                PaymentMode.entries.forEach { m ->
                    FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.displayEn) })
                }
            }
        }
        item { OutlinedTextField(note, { note = it }, label = { Text("Reference / Bill No. Note") }, modifier = Modifier.fillMaxWidth()) }
        item {
            Button(
                onClick = {
                    onRecordPayment(
                        RecordPaymentRequest(
                            farmerId = farmerId.trim(),
                            billIds = emptyList(),
                            amountPaid = amount.toDoubleOrNull() ?: 0.0,
                            paymentMode = mode.apiValue,
                            referenceNote = note.trim(),
                            idempotencyKey = idempotencyKey,
                        ),
                    ) {
                        amount = ""
                        note = ""
                        idempotencyKey = UUID.randomUUID().toString()
                    }
                },
                enabled = farmerId.isNotBlank() && (amount.toDoubleOrNull() ?: 0.0) > 0 && !uiState.isLoading,
                colors = agroPrimaryButtonColors(),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("record_payment_button"),
            ) {
                Icon(Icons.Rounded.Payments, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Confirm & Record Payment")
            }
        }
    }
}

@Composable
private fun AdminVisitsPane(
    uiState: MainUiState,
    onUpdateVisit: (String, UpdateVisitRequest, () -> Unit) -> Unit,
) {
    var editingId by remember { mutableStateOf<String?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (uiState.adminVisits.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Agriculture, "No Field Visits", "Farmer field visit requests will appear here for scheduling and officer notes.") }
        } else {
            items(uiState.adminVisits, key = { it.id }) { visit ->
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("${visit.requestCode} • ${visit.farmerName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            StatusBadge(visit.status, StatusInfoText, StatusInfoBg)
                        }
                        Text("${visit.cropName} • ${visit.village}, ${visit.district}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(visit.problemDescription, style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = { editingId = visit.id }) { Text("Update Status / Notes") }
                    }
                }
            }
        }
    }

    if (editingId != null) {
        var status by remember { mutableStateOf(VisitStatus.VISIT_SCHEDULED) }
        var scheduled by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var rec by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editingId = null },
            title = { Text("Update Field Visit") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        VisitStatus.entries.forEach { st ->
                            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st.displayEn) })
                        }
                    }
                    OutlinedTextField(scheduled, { scheduled = it }, label = { Text("Scheduled Date (YYYY-MM-DD)") }, singleLine = true)
                    OutlinedTextField(notes, { notes = it }, label = { Text("Field Officer Notes") }, minLines = 2)
                    OutlinedTextField(rec, { rec = it }, label = { Text("Recommended Products") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateVisit(
                        editingId!!,
                        UpdateVisitRequest(status.apiValue, scheduledVisitDate = scheduled.ifBlank { null }, visitNotes = notes.ifBlank { null }, recommendedProducts = rec.ifBlank { null }),
                    ) { editingId = null }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingId = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AdminStaffPane(
    uiState: MainUiState,
    onCreateStaff: (CreateStaffRequest, () -> Unit) -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(onClick = { showAdd = true }, colors = ButtonDefaults.buttonColors(containerColor = ForestGreen), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Add, null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Create Staff Account")
            }
        }
        if (uiState.adminStaff.isEmpty()) {
            item { AgroEmptyState(Icons.Rounded.Badge, "No Staff Accounts", "Add Billing Staff and Field Officer accounts with scoped permissions.") }
        } else {
            items(uiState.adminStaff, key = { it.id }) { st ->
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Column {
                            Text(st.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("${st.email} • ${st.mobileNumber}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusBadge(st.role.replace('_', ' ').uppercase(), StatusPaidText, StatusPaidBg)
                    }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var mobile by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var role by remember { mutableStateOf(UserRole.FIELD_OFFICER) }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("New Staff User") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Full Name") }, singleLine = true)
                    OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true)
                    OutlinedTextField(mobile, { mobile = it.filter { c -> c.isDigit() }.take(10) }, label = { Text("Mobile") }, singleLine = true)
                    OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(
                            UserRole.MASTER_ADMIN,
                            UserRole.BILLING_STAFF,
                            UserRole.STOCK_MANAGER,
                            UserRole.COLLECTION_STAFF,
                            UserRole.FIELD_OFFICER,
                        ).forEach { r ->
                            FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r.apiValue.replace('_', ' ')) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onCreateStaff(CreateStaffRequest(name, email, mobile, role.apiValue, password)) { showAdd = false } },
                    enabled = name.isNotBlank() && email.isNotBlank() && password.length >= 8,
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }
}
