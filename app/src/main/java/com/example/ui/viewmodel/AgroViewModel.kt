package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AppLanguage
import com.example.data.model.AppNotification
import com.example.data.model.Bill
import com.example.data.model.CreateBillLineRequest
import com.example.data.model.CreateBillRequest
import com.example.data.model.CreateFarmerRequest
import com.example.data.model.CreateFieldVisitRequest
import com.example.data.model.CreateProductRequest
import com.example.data.model.CreateStaffRequest
import com.example.data.model.Farmer
import com.example.data.model.FarmerRegistrationRequest
import com.example.data.model.FieldVisitRequest
import com.example.data.model.LedgerEntry
import com.example.data.model.Payment
import com.example.data.model.Product
import com.example.data.model.RecordPaymentRequest
import com.example.data.model.StaffUser
import com.example.data.model.UpdateVisitRequest
import com.example.data.model.UserRole
import com.example.data.preferences.AppPreferences
import com.example.data.repository.AgroRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SessionState {
    data object Unauthenticated : SessionState
    data class FarmerSignedIn(val farmer: Farmer) : SessionState
    data class StaffSignedIn(val staff: StaffUser, val role: UserRole) : SessionState
}

enum class EntryStage { SPLASH, LANDING, AUTH }
enum class FarmerTab { HOME, BILLS, ACCOUNT, PAY_NOW, PROFILE, VISITS }
enum class FarmerOverlay { NONE, REWARDS, PASSBOOK, QR_ID, CERTIFICATES, NOTIFICATIONS }
enum class AdminTab { OVERVIEW, POS, OFFLINE_BILLING, FARMERS, PASSBOOK, CREDIT, OVERDUE, CREDIT_COLLECTION, INVENTORY, PURCHASES, SUPPLIERS, PRODUCTS, BILLING, PAYMENTS, CASH_BOOK, SHOP_CLOSING, COLLECTOR, VISITS, LOYALTY, WHATSAPP, NOTIFICATIONS, QR_SCANNER, SELF_SERVICE_ADMIN, REPORTS, MASTER_REPORTS, ACCOUNTING_REPORTS, STOCK_REPORTS, STAFF, BRANCHES, AUDIT_LOGS, BACKUPS, SETTINGS }

data class MainUiState(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val isBackendConfigured: Boolean = false,
    val backendHealth: com.example.data.network.BackendHealthResult = com.example.data.network.BackendHealthResult(
        status = com.example.data.network.BackendHealthStatus.CHECKING,
        title = com.example.data.network.BackendHealthStatus.CHECKING.displayLabel,
        detail = "Verifying live backend connection…",
    ),
    val entryStage: EntryStage = EntryStage.SPLASH,
    val initialAuthAdminTab: Boolean = false,
    val mustChangePassword: Boolean = false,
    val session: SessionState = SessionState.Unauthenticated,
    val farmerTab: FarmerTab = FarmerTab.HOME,
    val adminTab: AdminTab = AdminTab.OVERVIEW,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    // OTP flow
    val otpSent: Boolean = false,
    val otpResendSeconds: Int = 0,
    val otpMobile: String = "",
    val otpId: String? = null,
    val otpChannel: String? = null,
    val otpDeliveryStatus: String? = null,
    val isCheckingOtpStatus: Boolean = false,
    val requiresProfileCompletion: Boolean = false,
    // Farmer Data (strictly populated from real backend responses)
    val latestBill: Bill? = null,
    val bills: List<Bill> = emptyList(),
    val selectedBill: Bill? = null,
    val ledgerEntries: List<LedgerEntry> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val fieldVisits: List<FieldVisitRequest> = emptyList(),
    val notifications: List<AppNotification> = emptyList(),
    // Admin Data
    val adminFarmers: List<Farmer> = emptyList(),
    val adminProducts: List<Product> = emptyList(),
    val adminVisits: List<FieldVisitRequest> = emptyList(),
    val adminStaff: List<StaffUser> = emptyList(),
    val selectedAdminFarmerLedger: List<LedgerEntry> = emptyList(),
    val selectedAdminFarmerName: String? = null,
    // Phase 2 & 4: WhatsApp, Templates, Statements & Delivery Automation
    val shopWhatsAppNumber: String = "",
    val whatsappMessages: List<com.example.data.model.WhatsAppMessageLog> = emptyList(),
    val whatsAppOverview: com.example.data.model.WhatsAppOverviewResponse = com.example.data.model.WhatsAppOverviewResponse(),
    val whatsAppTemplates: List<com.example.data.model.WhatsAppTemplateConfig> = emptyList(),
    val whatsAppTypeFilter: String = "all",
    val whatsAppStatusFilter: String = "all",
    val reminderSettings: com.example.data.model.ReminderSettings = com.example.data.model.ReminderSettings(),
    val lastCreatedBillId: String? = null,
    val lastCreatedBillNumber: String? = null,
    // Phase 3: Credit Management, Overdue, Collector & BI Reports
    val creditOverrides: List<com.example.data.model.CreditOverrideRequest> = emptyList(),
    val overdueBills: List<com.example.data.model.OverdueBillRow> = emptyList(),
    val collectorDashboard: com.example.data.model.CollectorDashboardResponse = com.example.data.model.CollectorDashboardResponse(),
    val businessReport: com.example.data.model.BusinessReportResponse = com.example.data.model.BusinessReportResponse(),
    val profitReport: com.example.data.model.ProfitReportResponse = com.example.data.model.ProfitReportResponse(),
    val creditReport: List<com.example.data.model.CreditReportRow> = emptyList(),
    // Phase 4: Complete Inventory & Stock Management
    val inventoryDashboard: com.example.data.model.InventoryDashboard = com.example.data.model.InventoryDashboard(),
    val inventoryProducts: List<Product> = emptyList(),
    val productBatches: List<com.example.data.model.ProductBatch> = emptyList(),
    val stockMovements: List<com.example.data.model.StockMovement> = emptyList(),
    val lowStockAlerts: List<com.example.data.model.LowStockAlert> = emptyList(),
    val suppliers: List<com.example.data.model.Supplier> = emptyList(),
    val selectedSupplierLedger: com.example.data.model.SupplierLedgerResponse? = null,
    val purchaseEntries: List<com.example.data.model.PurchaseEntry> = emptyList(),
    val activeStockReport: com.example.data.model.StockReportResponse = com.example.data.model.StockReportResponse(),
    // Phase 5: Professional POS Billing, GST Settings, Cash Book & Shop Closing
    val businessSettings: com.example.data.model.BusinessSettings = com.example.data.model.BusinessSettings(),
    val lastPosReceipt: com.example.data.model.PosBillReceipt? = null,
    val cashBookSummary: com.example.data.model.DailyAccountingSummary = com.example.data.model.DailyAccountingSummary(),
    val shopClosingSummary: com.example.data.model.DailyAccountingSummary = com.example.data.model.DailyAccountingSummary(),
    val activeAccountingReport: com.example.data.model.AccountingReportResponse = com.example.data.model.AccountingReportResponse(),
    // Phase 6: Sri Kumaran Farmer Rewards, Referrals & Smart Offers
    val farmerRewards: com.example.data.model.FarmerRewardsResponse = com.example.data.model.FarmerRewardsResponse(),
    val showFarmerRewardsOverlay: Boolean = false,
    val adminLoyaltyDashboard: com.example.data.model.AdminLoyaltyDashboard = com.example.data.model.AdminLoyaltyDashboard(),
    // Phase 8: Master Admin Control, Multi-Branch, Staff Performance, Audit, Backups & Settings
    val masterDashboard: com.example.data.model.MasterDashboardResponse = com.example.data.model.MasterDashboardResponse(),
    val masterRange: String = "last_30_days",
    val masterCustomFrom: String = "",
    val masterCustomTo: String = "",
    val selectedBranchId: String? = null,
    val staffPerformance: com.example.data.model.StaffPerformanceResponse = com.example.data.model.StaffPerformanceResponse(),
    val branches: List<com.example.data.model.ShopBranch> = emptyList(),
    val consolidatedReport: com.example.data.model.ConsolidatedReportResponse = com.example.data.model.ConsolidatedReportResponse(),
    val auditLogPage: com.example.data.model.AuditLogPageResponse = com.example.data.model.AuditLogPageResponse(),
    val backupHistory: com.example.data.model.BackupHistoryResponse = com.example.data.model.BackupHistoryResponse(),
    val lastBackupExport: com.example.data.model.BackupExportResponse? = null,
    val masterSettings: com.example.data.model.MasterAdminSettings = com.example.data.model.MasterAdminSettings(),
    // Phase 9: Digital Passbook, QR Farmer ID, Bill QR Verification, Certificates & WhatsApp Support
    val activeFarmerOverlay: FarmerOverlay = FarmerOverlay.NONE,
    val farmerPassbook: com.example.data.model.FarmerPassbookResponse = com.example.data.model.FarmerPassbookResponse(),
    val farmerQrId: com.example.data.model.FarmerQrIdResponse = com.example.data.model.FarmerQrIdResponse(),
    val farmerCertificates: com.example.data.model.FarmerCertificatesResponse = com.example.data.model.FarmerCertificatesResponse(),
    val supportConfig: com.example.data.model.SupportConfigResponse = com.example.data.model.SupportConfigResponse(),
    val billVerificationResult: com.example.data.model.PublicBillVerificationResponse? = null,
    val activeBillVerifyCode: String? = null,
    val lastScannedFarmer: com.example.data.model.StaffQrScanResult? = null,
    val adminPhase9Overview: com.example.data.model.AdminPhase9Overview = com.example.data.model.AdminPhase9Overview(),
    // Phase 11: Mobile App, Offline Viewing, Offline Staff Billing, Push Notifications & Pay Now
    val isOnline: Boolean = true,
    val isOfflineData: Boolean = false,
    val lastSyncedAt: String = "",
    val notificationsPage: Int = 1,
    val notificationsHasMore: Boolean = false,
    val unreadNotificationsCount: Int = 0,
    val notificationCategoryFilter: String = "all",
    val notificationPrefs: com.example.data.model.NotificationPreferences = com.example.data.model.NotificationPreferences(),
    val registeredPushDevices: List<com.example.data.model.RegisteredPushDevice> = emptyList(),
    val pushFcmConfigured: Boolean = false,
    val pushDeviceStatus: String = "Checking…",
    val adminNotificationsOverview: com.example.data.model.AdminNotificationsOverviewResponse = com.example.data.model.AdminNotificationsOverviewResponse(),
    val adminNotificationLogs: List<com.example.data.model.NotificationDeliveryLog> = emptyList(),
    val adminNotificationLogFilter: String = "all",
    val notificationFarmerSearchResults: List<com.example.data.model.NotificationFarmerMatch> = emptyList(),
    val notificationPreview: com.example.data.model.NotificationPreviewResponse? = null,
    val paymentIntents: List<com.example.data.model.FarmerPaymentIntent> = emptyList(),
    val offlineCatalog: List<com.example.data.model.OfflineCatalogItem> = emptyList(),
    val offlineCatalogSnapshotAt: String = "",
    val offlineBillDrafts: List<com.example.data.model.OfflineBillDraft> = emptyList(),
    val appUpdateVersion: String? = null,
    // Phase 3: Automated Credit Reminder System & Collection Hub
    val farmerAccountSummary: com.example.data.model.FarmerAccountSummary? = null,
    val creditCollectionDashboard: com.example.data.model.CreditCollectionDashboardResponse = com.example.data.model.CreditCollectionDashboardResponse(),
    // Phase 5: Farmer Digital Passbook, Bill-Wise Details, Verification & Admin Control
    val selectedPassbookBillDetail: com.example.data.model.PassbookBillDetailResponse? = null,
    val adminSelectedPassbook: com.example.data.model.FarmerPassbookResponse? = null,
    val adminCorrectionRequests: List<com.example.data.model.AccountCorrectionRequest> = emptyList(),
)

class AgroViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = AppPreferences(application.applicationContext)
    private val repository = AgroRepository()
    private val offlineCache = com.example.data.cache.SecureOfflineCache(application.applicationContext)
    private val networkMonitor = com.example.util.NetworkMonitor(application.applicationContext)
    private var otpTimerJob: Job? = null
    private val notifiedIds = mutableSetOf<String>()

    private val _uiState = MutableStateFlow(
        MainUiState(
            isBackendConfigured = repository.isBackendConfigured,
            isOnline = networkMonitor.checkCurrentlyOnline(),
            offlineBillDrafts = offlineCache.loadOfflineDrafts(),
        ),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferences.language.collect { lang ->
                _uiState.update { it.copy(language = lang) }
            }
        }
        viewModelScope.launch {
            networkMonitor.isOnline.collect { online ->
                val wasOffline = !_uiState.value.isOnline
                _uiState.update { it.copy(isOnline = online) }
                if (online && wasOffline) {
                    refreshBackendHealth()
                    val session = _uiState.value.session
                    if (session is SessionState.StaffSignedIn && _uiState.value.offlineBillDrafts.any { it.syncStatus == "pending_sync" }) {
                        syncOfflineBillDrafts()
                    } else if (session is SessionState.FarmerSignedIn) {
                        refreshFarmerAll()
                    }
                }
            }
        }
        repository.onSessionExpired = {
            if (_uiState.value.session !is SessionState.Unauthenticated) {
                performSignOut(expiredMessage = "Your session expired. Please sign in again.")
            }
        }
        repository.onTokensRotated = { newAccessToken, newRefreshHandle ->
            offlineCache.updateFarmerTokens(newAccessToken, newRefreshHandle)
        }
        restorePersistedSession()
        refreshBackendHealth()
    }

    private fun restorePersistedSession() {
        val restored = offlineCache.restoreSession() ?: return
        repository.setSessionCredentials(restored.token, restored.refreshHandle)
        if (restored.roleApi == "farmer" && restored.farmer != null) {
            val snap = offlineCache.loadFarmerSnapshot(restored.farmer.id)
            val resolvedFarmer = snap?.farmer ?: restored.farmer
            _uiState.update {
                it.copy(
                    session = SessionState.FarmerSignedIn(resolvedFarmer),
                    requiresProfileCompletion = resolvedFarmer.needsProfileCompletion,
                    bills = snap?.bills.orEmpty(),
                    payments = snap?.payments.orEmpty(),
                    farmerPassbook = snap?.passbook ?: com.example.data.model.FarmerPassbookResponse(),
                    farmerQrId = snap?.qrId ?: com.example.data.model.FarmerQrIdResponse(),
                    lastSyncedAt = snap?.lastSyncedAt.orEmpty(),
                    isOfflineData = !it.isOnline && snap != null,
                )
            }
            if (_uiState.value.isOnline) refreshFarmerAll()
        } else if (restored.staff != null) {
            val role = UserRole.fromApi(restored.roleApi)
            val (catalog, catAt) = offlineCache.loadOfflineCatalog()
            _uiState.update {
                it.copy(
                    session = SessionState.StaffSignedIn(restored.staff, role),
                    mustChangePassword = restored.staff.mustChangePassword,
                    offlineCatalog = catalog,
                    offlineCatalogSnapshotAt = catAt,
                    offlineBillDrafts = offlineCache.loadOfflineDrafts(),
                )
            }
            if (_uiState.value.isOnline && !restored.staff.mustChangePassword) refreshAdminAll()
        }
    }

    override fun onCleared() {
        super.onCleared()
        networkMonitor.unregister()
    }

    fun toggleLanguage() {
        val next = if (_uiState.value.language == AppLanguage.ENGLISH) {
            AppLanguage.TAMIL
        } else {
            AppLanguage.ENGLISH
        }
        viewModelScope.launch { preferences.setLanguage(next) }
    }

    fun setFarmerTab(tab: FarmerTab) {
        _uiState.update { it.copy(farmerTab = tab, selectedBill = null, errorMessage = null) }
    }

    fun setAdminTab(tab: AdminTab) {
        _uiState.update { it.copy(adminTab = tab, errorMessage = null) }
    }

    fun selectBill(bill: Bill?) {
        _uiState.update { it.copy(selectedBill = bill) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun clearSelectedAdminLedger() {
        _uiState.update { it.copy(selectedAdminFarmerLedger = emptyList(), selectedAdminFarmerName = null) }
    }

    // ─── OTP & Staff Authentication ──────────────────────────────────────────
    fun sendOtp(mobile: String) {
        val clean = mobile.filter { it.isDigit() }
        if (!clean.matches(Regex("^[6-9]\\d{9}$"))) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter a valid 10-digit Indian mobile number.",
                    statusMessage = null,
                )
            }
            return
        }
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            repository.sendFarmerOtp(clean)
                .onSuccess { resp ->
                    if (!resp.success) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                otpSent = false,
                                errorMessage = resp.error?.takeIf { msg -> msg.isNotBlank() }
                                    ?: "Unable to send OTP right now. Please try again.",
                            )
                        }
                        return@onSuccess
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            otpSent = true,
                            otpMobile = clean,
                            otpId = resp.otpId?.takeIf { id -> id.isNotBlank() },
                            otpChannel = resp.deliveryChannel?.takeIf { ch -> ch.isNotBlank() },
                            otpDeliveryStatus = "sent",
                            isCheckingOtpStatus = false,
                            otpResendSeconds = resp.resendAfterSeconds,
                            statusMessage = if (resp.provider == "minimoth") {
                                "OTP sent to +91 $clean via MiniMoth (WhatsApp / SMS fallback)."
                            } else {
                                "OTP sent to +91 $clean."
                            },
                        )
                    }
                    startOtpCountdown(resp.resendAfterSeconds)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message, statusMessage = null) }
                }
        }
    }

    fun checkOtpStatus() {
        val currentOtpId = _uiState.value.otpId?.takeIf { it.isNotBlank() } ?: return
        if (_uiState.value.isCheckingOtpStatus) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingOtpStatus = true, errorMessage = null) }
            repository.checkFarmerOtpStatus(currentOtpId)
                .onSuccess { statusResp ->
                    val channelLabel = when (statusResp.channel.lowercase()) {
                        "whatsapp" -> "WhatsApp"
                        "sms" -> "SMS"
                        else -> "WhatsApp / SMS"
                    }
                    val statusLabel = statusResp.status.replace('_', ' ').replaceFirstChar { it.uppercase() }
                    _uiState.update {
                        it.copy(
                            isCheckingOtpStatus = false,
                            otpChannel = statusResp.channel,
                            otpDeliveryStatus = statusResp.status,
                            statusMessage = "Delivery status: $statusLabel via $channelLabel.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isCheckingOtpStatus = false,
                            errorMessage = err.message ?: "Unable to check OTP delivery status.",
                        )
                    }
                }
        }
    }

    fun resetOtpStep() {
        otpTimerJob?.cancel()
        _uiState.update {
            it.copy(
                otpSent = false,
                otpResendSeconds = 0,
                otpId = null,
                otpChannel = null,
                otpDeliveryStatus = null,
                isCheckingOtpStatus = false,
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun completeFarmerProfile(
        fullName: String,
        village: String,
        district: String,
        blockTaluk: String,
        state: String,
    ) {
        saveFarmerProfile(fullName, village, district, blockTaluk, state, completeProfile = true)
    }

    fun updateFarmerProfile(
        fullName: String,
        village: String,
        district: String,
        blockTaluk: String,
        state: String,
    ) {
        saveFarmerProfile(fullName, village, district, blockTaluk, state, completeProfile = false)
    }

    private fun saveFarmerProfile(
        fullName: String,
        village: String,
        district: String,
        blockTaluk: String,
        state: String,
        completeProfile: Boolean,
    ) {
        if (fullName.trim().length < 2) {
            _uiState.update { it.copy(errorMessage = "Please enter your full name (at least 2 characters).") }
            return
        }
        if (completeProfile && (village.isBlank() || district.isBlank() || blockTaluk.isBlank() || state.isBlank())) {
            _uiState.update { it.copy(errorMessage = "Village, district, block/taluk, and state are required.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val req = com.example.data.model.FarmerSelfProfileUpdateRequest(
                fullName = fullName.trim(),
                village = village.trim(),
                district = district.trim(),
                blockTaluk = blockTaluk.trim(),
                state = state.trim(),
                completeProfile = completeProfile,
            )
            repository.updateFarmerProfile(req)
                .onSuccess { updated ->
                    val currentToken = repository.currentAccessToken()
                    if (currentToken.isNotBlank()) {
                        offlineCache.saveFarmerSession(currentToken, updated, repository.currentRefreshHandle())
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            session = SessionState.FarmerSignedIn(updated),
                            requiresProfileCompletion = updated.needsProfileCompletion,
                            statusMessage = if (completeProfile) {
                                "Welcome, ${updated.fullName}! Your farmer profile is saved."
                            } else {
                                "Profile updated successfully."
                            },
                        )
                    }
                    if (completeProfile) refreshFarmerAll()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to save profile.",
                        )
                    }
                }
        }
    }

    private fun startOtpCountdown(seconds: Int) {
        otpTimerJob?.cancel()
        otpTimerJob = viewModelScope.launch {
            var remaining = seconds
            while (remaining > 0) {
                delay(1000)
                remaining -= 1
                _uiState.update { it.copy(otpResendSeconds = remaining) }
            }
        }
    }

    fun verifyOtp(otp: String) {
        val cleanOtp = otp.filter { it.isDigit() }
        if (cleanOtp.length != 6) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter the 6-digit OTP sent to your mobile.",
                    statusMessage = null,
                )
            }
            return
        }
        if (_uiState.value.isLoading) return
        val mobile = _uiState.value.otpMobile
        if (!mobile.matches(Regex("^[6-9]\\d{9}$"))) {
            _uiState.update {
                it.copy(
                    otpSent = false,
                    errorMessage = "Enter your registered 10-digit mobile number and request an OTP first.",
                    statusMessage = null,
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            repository.verifyFarmerOtp(mobile, cleanOtp)
                .onSuccess { resp ->
                    if (resp.accessToken.isBlank() || resp.farmer == null) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = resp.error?.takeIf { msg -> msg.isNotBlank() }
                                    ?: "Verification did not return a valid session. Please request a new OTP.",
                            )
                        }
                        return@onSuccess
                    }
                    val farmer = resp.farmer
                    val needsProfile = resp.requiresProfileCompletion || farmer.needsProfileCompletion
                    offlineCache.saveFarmerSession(
                        token = resp.accessToken,
                        farmer = farmer,
                        refreshHandle = resp.sessionRefreshHandle,
                    )
                    repository.setSessionCredentials(resp.accessToken, resp.sessionRefreshHandle)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            session = SessionState.FarmerSignedIn(farmer),
                            requiresProfileCompletion = needsProfile,
                            farmerTab = FarmerTab.HOME,
                            otpSent = false,
                            otpId = null,
                            otpChannel = null,
                            otpDeliveryStatus = null,
                            isCheckingOtpStatus = false,
                            statusMessage = null,
                            errorMessage = null,
                        )
                    }
                    if (!needsProfile) {
                        refreshFarmerAll()
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message, statusMessage = null) }
                }
        }
    }

    fun submitFarmerRegistrationRequest(name: String, mobile: String, village: String, district: String) {
        if (_uiState.value.isLoading) return
        val cleanMobile = mobile.filter { it.isDigit() }
        if (name.isBlank() || !cleanMobile.matches(Regex("^[6-9]\\d{9}$"))) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter your full name and a valid 10-digit Indian mobile number.",
                    statusMessage = null,
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            repository.submitRegistrationRequest(
                FarmerRegistrationRequest(name.trim(), cleanMobile, village.trim(), district.trim()),
            ).onSuccess { serverMsg ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = serverMsg,
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isLoading = false, errorMessage = err.message, statusMessage = null) }
            }
        }
    }

    fun loginStaff(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter your staff email and password.",
                    statusMessage = null,
                )
            }
            return
        }
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            repository.loginStaff(email.trim(), password)
                .onSuccess { resp ->
                    val role = UserRole.fromApi(resp.role)
                    val staff = resp.staff ?: StaffUser(email = email.trim(), role = role.apiValue)
                    if (resp.accessToken.isNotBlank()) {
                        offlineCache.saveStaffSession(resp.accessToken, staff, role.apiValue)
                    }
                    val (cachedCatalog, catAt) = offlineCache.loadOfflineCatalog()
                    val defaultTab = when (role) {
                        UserRole.FIELD_OFFICER -> AdminTab.VISITS
                        UserRole.COLLECTION_STAFF -> AdminTab.COLLECTOR
                        UserRole.STOCK_MANAGER -> AdminTab.INVENTORY
                        else -> AdminTab.OVERVIEW
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            session = SessionState.StaffSignedIn(staff, role),
                            mustChangePassword = resp.mustChangePassword || staff.mustChangePassword,
                            adminTab = defaultTab,
                            offlineCatalog = cachedCatalog,
                            offlineCatalogSnapshotAt = catAt,
                            offlineBillDrafts = offlineCache.loadOfflineDrafts(),
                            statusMessage = null,
                        )
                    }
                    if (!(resp.mustChangePassword || staff.mustChangePassword)) {
                        refreshAdminAll()
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun setEntryStage(stage: EntryStage) {
        _uiState.update { it.copy(entryStage = stage, errorMessage = null, statusMessage = null) }
    }

    fun refreshBackendHealth() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    backendHealth = com.example.data.network.BackendHealthResult(
                        status = com.example.data.network.BackendHealthStatus.CHECKING,
                        title = com.example.data.network.BackendHealthStatus.CHECKING.displayLabel,
                        detail = "Verifying live backend connection…",
                    ),
                )
            }
            val result = repository.checkBackendHealth()
            _uiState.update {
                it.copy(
                    backendHealth = result,
                    isBackendConfigured = repository.isBackendConfigured,
                )
            }
        }
    }

    fun openAuth() {
        _uiState.update {
            it.copy(
                entryStage = EntryStage.AUTH,
                initialAuthAdminTab = false,
                errorMessage = null,
                statusMessage = null,
            )
        }
        refreshBackendHealth()
    }

    fun changeAdminPassword(currentPassword: String, newPassword: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.changeStaffPassword(currentPassword, newPassword)
                .onSuccess { resp ->
                    val role = UserRole.fromApi(resp.role)
                    val staff = resp.staff
                    if (staff == null) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = "Password updated, but session profile was missing. Please sign in again.",
                            )
                        }
                        return@onSuccess
                    }
                    if (resp.accessToken.isNotBlank()) {
                        offlineCache.saveStaffSession(resp.accessToken, staff, role.apiValue)
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            session = SessionState.StaffSignedIn(staff, role),
                            mustChangePassword = false,
                            statusMessage = "Password updated successfully.",
                        )
                    }
                    refreshAdminAll()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun requestAdminPasswordReset(email: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.requestAdminPasswordReset(email.trim())
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = resp.message.ifBlank { "Password reset request registered." },
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun signOut() {
        performSignOut(expiredMessage = null)
    }

    private fun performSignOut(expiredMessage: String?) {
        otpTimerJob?.cancel()
        val hadActiveSession = _uiState.value.session !is SessionState.Unauthenticated
        val cachedPushToken = com.example.push.PushTokenManager.getLocalToken(getApplication())
        com.example.push.PushTokenManager.clearRegistrationFlag(getApplication())
        if (hadActiveSession && expiredMessage == null) {
            viewModelScope.launch {
                if (!cachedPushToken.isNullOrBlank()) {
                    runCatching { repository.unregisterPushDevice(cachedPushToken) }
                }
                runCatching { repository.logoutWithCapturedToken() }
            }
        } else {
            repository.clearSession()
        }
        offlineCache.clearSensitiveData()
        notifiedIds.clear()
        _uiState.update {
            MainUiState(
                language = it.language,
                isBackendConfigured = repository.isBackendConfigured,
                backendHealth = it.backendHealth,
                isOnline = networkMonitor.checkCurrentlyOnline(),
                entryStage = if (expiredMessage != null) EntryStage.AUTH else EntryStage.LANDING,
                session = SessionState.Unauthenticated,
                errorMessage = expiredMessage,
            )
        }
        refreshBackendHealth()
    }

    // ─── Farmer Data Refresh ─────────────────────────────────────────────────
    @Volatile
    private var isFarmerSilentRefreshing = false

    fun refreshFarmerSilently() {
        if (_uiState.value.session !is SessionState.FarmerSignedIn) return
        if (!repository.isBackendConfigured || !networkMonitor.checkCurrentlyOnline()) return
        if (_uiState.value.isLoading || isFarmerSilentRefreshing) return
        isFarmerSilentRefreshing = true
        viewModelScope.launch {
            try {
                val activeCategory = _uiState.value.notificationCategoryFilter
                coroutineScope {
                    launch {
                        repository.loadFarmerDashboard().onSuccess { dash ->
                            _uiState.update {
                                it.copy(
                                    session = SessionState.FarmerSignedIn(dash.farmer),
                                    latestBill = dash.latestBill,
                                    farmerAccountSummary = dash.accountSummary,
                                    isOfflineData = false,
                                )
                            }
                        }
                    }
                    launch {
                        repository.loadFarmerBills().onSuccess { items ->
                            _uiState.update { it.copy(bills = items) }
                        }
                    }
                    launch {
                        repository.loadFarmerPayments().onSuccess { items ->
                            _uiState.update { it.copy(payments = items) }
                        }
                    }
                    launch {
                        repository.loadFarmerLedger().onSuccess { items ->
                            _uiState.update { it.copy(ledgerEntries = items) }
                        }
                    }
                    launch {
                        repository.loadNotificationsPaged(1, 20, activeCategory).onSuccess { pg ->
                            _uiState.update {
                                it.copy(
                                    notifications = pg.items,
                                    notificationsPage = pg.page,
                                    unreadNotificationsCount = pg.unreadCount,
                                    notificationsHasMore = pg.hasMore,
                                )
                            }
                        }
                    }
                }
            } finally {
                isFarmerSilentRefreshing = false
            }
        }
    }

    fun refreshFarmerAll() {
        viewModelScope.launch {
            if (!repository.isBackendConfigured) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Nhost backend is not configured. Set NHOST_SUBDOMAIN and NHOST_REGION (or API_BASE_URL) in AI Studio Secrets.",
                    )
                }
                return@launch
            }
            if (!networkMonitor.checkCurrentlyOnline()) {
                val currentFarmer = (_uiState.value.session as? SessionState.FarmerSignedIn)?.farmer
                val snap = offlineCache.loadFarmerSnapshot(currentFarmer?.id)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isOnline = false,
                        bills = if (it.bills.isEmpty() && snap != null) snap.bills else it.bills,
                        payments = if (it.payments.isEmpty() && snap != null) snap.payments else it.payments,
                        farmerPassbook = if (it.farmerPassbook.farmerId.isBlank() && snap != null) snap.passbook else it.farmerPassbook,
                        farmerQrId = if (it.farmerQrId.qrToken.isBlank() && snap != null) snap.qrId else it.farmerQrId,
                        lastSyncedAt = snap?.lastSyncedAt ?: it.lastSyncedAt,
                        isOfflineData = snap != null,
                        errorMessage = "You are offline. Showing saved account data where available.",
                    )
                }
                return@launch
            }

            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val coreError = java.util.concurrent.atomic.AtomicReference<String?>(null)
            try {
                val activeCategory = _uiState.value.notificationCategoryFilter
                coroutineScope {
                    launch {
                        repository.loadFarmerDashboard()
                            .onSuccess { dash ->
                                _uiState.update {
                                    it.copy(
                                        session = SessionState.FarmerSignedIn(dash.farmer),
                                        requiresProfileCompletion = dash.farmer.needsProfileCompletion,
                                        latestBill = dash.latestBill,
                                        farmerAccountSummary = dash.accountSummary,
                                    )
                                }
                            }
                            .onFailure { err -> coreError.compareAndSet(null, err.message) }
                    }
                    launch {
                        repository.loadFarmerBills()
                            .onSuccess { items -> _uiState.update { it.copy(bills = items) } }
                            .onFailure { err -> coreError.compareAndSet(null, err.message) }
                    }
                    launch {
                        repository.loadFarmerLedger()
                            .onSuccess { items -> _uiState.update { it.copy(ledgerEntries = items) } }
                            .onFailure { err -> coreError.compareAndSet(null, err.message) }
                    }
                    launch {
                        repository.loadFarmerPayments()
                            .onSuccess { items -> _uiState.update { it.copy(payments = items) } }
                            .onFailure { err -> coreError.compareAndSet(null, err.message) }
                    }
                    launch {
                        repository.loadFarmerVisits().onSuccess { items ->
                            _uiState.update { it.copy(fieldVisits = items) }
                        }
                    }
                    launch {
                        repository.loadFarmerRewards().onSuccess { rw ->
                            _uiState.update { it.copy(farmerRewards = rw) }
                        }
                    }
                    launch {
                        repository.loadFarmerStatement().onSuccess { stmt ->
                            _uiState.update {
                                it.copy(
                                    shopWhatsAppNumber = stmt.shopWhatsAppNumber,
                                    session = SessionState.FarmerSignedIn(stmt.farmer),
                                )
                            }
                        }
                    }
                    launch {
                        repository.loadFarmerPassbook().onSuccess { pb ->
                            _uiState.update { it.copy(farmerPassbook = pb) }
                        }
                    }
                    launch {
                        repository.loadFarmerQrId().onSuccess { qr ->
                            _uiState.update { it.copy(farmerQrId = qr) }
                        }
                    }
                    launch {
                        repository.loadFarmerCertificates().onSuccess { certs ->
                            _uiState.update { it.copy(farmerCertificates = certs) }
                        }
                    }
                    launch {
                        repository.loadFarmerSupportConfig().onSuccess { cfg ->
                            _uiState.update {
                                it.copy(
                                    supportConfig = cfg,
                                    shopWhatsAppNumber = cfg.whatsappSupportNumber.ifBlank { it.shopWhatsAppNumber },
                                )
                            }
                        }
                    }
                    launch {
                        repository.loadNotificationsPaged(1, 20, activeCategory).onSuccess { pg ->
                            val freshUnread = pg.items.filter { !it.isRead && notifiedIds.add(it.id) }
                            freshUnread.take(2).forEach { n ->
                                com.example.util.LocalNotificationHelper.showAlert(
                                    context = getApplication(),
                                    id = n.id.hashCode(),
                                    title = n.title,
                                    body = n.message,
                                    eventType = n.eventType,
                                    notificationId = n.id,
                                    category = n.category,
                                    targetType = n.targetType.orEmpty(),
                                    targetId = n.targetId.orEmpty(),
                                    actionLabel = n.actionLabel.orEmpty(),
                                    highPriority = n.priority.equals("high", ignoreCase = true),
                                )
                            }
                            _uiState.update {
                                it.copy(
                                    notifications = pg.items,
                                    notificationsPage = pg.page,
                                    notificationsHasMore = pg.hasMore,
                                    unreadNotificationsCount = pg.unreadCount,
                                )
                            }
                        }
                    }
                    launch {
                        repository.loadNotificationPreferences().onSuccess { prefs ->
                            _uiState.update { it.copy(notificationPrefs = prefs) }
                        }
                    }
                    launch {
                        repository.loadFarmerPushDevices().onSuccess { resp ->
                            _uiState.update {
                                it.copy(
                                    registeredPushDevices = resp.items,
                                    pushFcmConfigured = resp.fcmConfigured,
                                )
                            }
                        }
                    }
                    launch {
                        repository.loadFarmerPaymentIntents().onSuccess { intents ->
                            _uiState.update { it.copy(paymentIntents = intents) }
                        }
                    }
                    launch {
                        repository.loadPwaVersion().onSuccess { pv ->
                            _uiState.update {
                                it.copy(
                                    pushFcmConfigured = pv.fcmConfigured || it.pushFcmConfigured,
                                    appUpdateVersion = if (pv.version.isNotBlank() && pv.version != "1.0.0") pv.version else it.appUpdateVersion,
                                )
                            }
                        }
                    }
                }
                syncPushToken(silent = true)

                val st = _uiState.value
                val currentFarmer = (st.session as? SessionState.FarmerSignedIn)?.farmer
                val errMsg = coreError.get()
                if (currentFarmer != null && errMsg == null) {
                    val nowStamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
                    offlineCache.saveFarmerSnapshot(
                        com.example.data.model.FarmerOfflineSnapshot(
                            accountId = currentFarmer.id,
                            farmer = currentFarmer,
                            bills = st.bills,
                            payments = st.payments,
                            passbook = st.farmerPassbook,
                            qrId = st.farmerQrId,
                            lastSyncedAt = nowStamp,
                        ),
                    )
                    _uiState.update { it.copy(lastSyncedAt = nowStamp, isOfflineData = false) }
                } else {
                    val snap = offlineCache.loadFarmerSnapshot(currentFarmer?.id)
                    if (snap != null) {
                        _uiState.update {
                            it.copy(
                                bills = if (it.bills.isEmpty()) snap.bills else it.bills,
                                payments = if (it.payments.isEmpty()) snap.payments else it.payments,
                                farmerPassbook = if (it.farmerPassbook.farmerId.isBlank()) snap.passbook else it.farmerPassbook,
                                farmerQrId = if (it.farmerQrId.qrToken.isBlank()) snap.qrId else it.farmerQrId,
                                lastSyncedAt = snap.lastSyncedAt,
                                isOfflineData = true,
                            )
                        }
                    }
                    if (!errMsg.isNullOrBlank()) {
                        _uiState.update { it.copy(errorMessage = errMsg) }
                    }
                }
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun submitFieldVisit(
        village: String,
        district: String,
        cropName: String,
        fieldLocation: String,
        requestType: String,
        description: String,
        preferredDate: String,
        onSuccess: () -> Unit,
    ) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createFieldVisit(
                CreateFieldVisitRequest(
                    village = village.trim(),
                    district = district.trim(),
                    cropName = cropName.trim(),
                    fieldLocation = fieldLocation.trim(),
                    requestType = requestType,
                    problemDescription = description.trim(),
                    preferredVisitDate = preferredDate.trim(),
                ),
            ).onSuccess { visit ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        fieldVisits = listOf(visit) + it.fieldVisits,
                        statusMessage = "Field Visit Request ${visit.requestCode} submitted.",
                    )
                }
                onSuccess()
            }.onFailure { err ->
                _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
            }
        }
    }

    // ─── Admin / Staff Operations ────────────────────────────────────────────
    fun refreshAdminAll() {
        val role = (_uiState.value.session as? SessionState.StaffSignedIn)?.role ?: return
        viewModelScope.launch {
            if (!repository.isBackendConfigured) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Nhost backend is not configured. Set NHOST_SUBDOMAIN and NHOST_REGION (or API_BASE_URL) in AI Studio Secrets.",
                    )
                }
                return@launch
            }
            if (!networkMonitor.checkCurrentlyOnline()) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isOnline = false,
                        errorMessage = "You are offline. Offline billing drafts remain queued safely.",
                    )
                }
                return@launch
            }

            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val coreError = java.util.concurrent.atomic.AtomicReference<String?>(null)
            try {
                val st = _uiState.value
                val today = todayIsoDate()
                coroutineScope {
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER || role == UserRole.BILLING_STAFF || role == UserRole.COLLECTION_STAFF) {
                        launch {
                            repository.loadFarmers()
                                .onSuccess { list -> _uiState.update { it.copy(adminFarmers = list) } }
                                .onFailure { err -> coreError.compareAndSet(null, err.message) }
                        }
                    }
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER) {
                        launch {
                            repository.loadProducts().onSuccess { list -> _uiState.update { it.copy(adminProducts = list) } }
                        }
                    }
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER || role == UserRole.BILLING_STAFF) {
                        launch {
                            repository.loadWhatsAppMessages(st.whatsAppTypeFilter, st.whatsAppStatusFilter)
                                .onSuccess { list -> _uiState.update { it.copy(whatsappMessages = list) } }
                        }
                        launch {
                            repository.loadWhatsAppOverview().onSuccess { ov -> _uiState.update { it.copy(whatsAppOverview = ov) } }
                        }
                        launch {
                            repository.loadWhatsAppTemplates().onSuccess { tpls -> _uiState.update { it.copy(whatsAppTemplates = tpls) } }
                        }
                        launch {
                            repository.loadOfflineCatalog().onSuccess { cat ->
                                offlineCache.saveOfflineCatalog(cat.items, cat.snapshotAt)
                                _uiState.update { it.copy(offlineCatalog = cat.items, offlineCatalogSnapshotAt = cat.snapshotAt) }
                            }
                        }
                    }
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.BILLING_STAFF) {
                        launch { repository.loadReminderSettings().onSuccess { cfg -> _uiState.update { it.copy(reminderSettings = cfg) } } }
                        launch { repository.loadCreditOverrides().onSuccess { list -> _uiState.update { it.copy(creditOverrides = list) } } }
                        launch { repository.loadBusinessReport().onSuccess { r -> _uiState.update { it.copy(businessReport = r) } } }
                        launch { repository.loadCreditReport().onSuccess { list -> _uiState.update { it.copy(creditReport = list) } } }
                        launch { repository.loadBusinessSettings().onSuccess { cfg -> _uiState.update { it.copy(businessSettings = cfg) } } }
                        launch { repository.loadCashBookSummary(today).onSuccess { cb -> _uiState.update { it.copy(cashBookSummary = cb, shopClosingSummary = cb) } } }
                        launch {
                            repository.loadAccountingReport(com.example.data.model.AccountingReportType.DAILY_SALES.apiValue, today, today)
                                .onSuccess { r -> _uiState.update { it.copy(activeAccountingReport = r) } }
                        }
                        launch { repository.loadAdminLoyaltyDashboard().onSuccess { l -> _uiState.update { it.copy(adminLoyaltyDashboard = l) } } }
                    }
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.BILLING_STAFF || role == UserRole.COLLECTION_STAFF) {
                        launch { repository.loadOverdueBills().onSuccess { list -> _uiState.update { it.copy(overdueBills = list) } } }
                    }
                    if (role == UserRole.COLLECTION_STAFF || role == UserRole.MASTER_ADMIN) {
                        launch { repository.loadCollectorDashboard().onSuccess { d -> _uiState.update { it.copy(collectorDashboard = d) } } }
                    }
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.STOCK_MANAGER || role == UserRole.BILLING_STAFF) {
                        launch { repository.loadInventoryDashboard().onSuccess { d -> _uiState.update { it.copy(inventoryDashboard = d) } } }
                        launch { repository.loadInventoryProducts().onSuccess { list -> _uiState.update { it.copy(inventoryProducts = list, adminProducts = list) } } }
                        launch { repository.loadProductBatches().onSuccess { list -> _uiState.update { it.copy(productBatches = list) } } }
                        launch { repository.loadLowStockAlerts().onSuccess { list -> _uiState.update { it.copy(lowStockAlerts = list) } } }
                        launch { repository.loadStockMovements().onSuccess { list -> _uiState.update { it.copy(stockMovements = list) } } }
                    }
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.STOCK_MANAGER) {
                        launch { repository.loadSuppliers().onSuccess { list -> _uiState.update { it.copy(suppliers = list) } } }
                        launch { repository.loadPurchaseEntries().onSuccess { list -> _uiState.update { it.copy(purchaseEntries = list) } } }
                        launch {
                            repository.loadStockReport(com.example.data.model.StockReportType.CURRENT_STOCK.apiValue)
                                .onSuccess { r -> _uiState.update { it.copy(activeStockReport = r) } }
                        }
                    }
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER) {
                        launch {
                            repository.loadMasterDashboard(st.masterRange, st.masterCustomFrom.ifBlank { null }, st.masterCustomTo.ifBlank { null }, st.selectedBranchId)
                                .onSuccess { d -> _uiState.update { it.copy(masterDashboard = d) } }
                                .onFailure { err -> coreError.compareAndSet(null, err.message) }
                        }
                        launch { repository.loadMasterStaff().onSuccess { list -> _uiState.update { it.copy(adminStaff = list) } } }
                        launch {
                            repository.loadStaffPerformance(st.masterRange, st.masterCustomFrom.ifBlank { null }, st.masterCustomTo.ifBlank { null }, st.selectedBranchId)
                                .onSuccess { p -> _uiState.update { it.copy(staffPerformance = p) } }
                        }
                        launch { repository.loadBranches().onSuccess { list -> _uiState.update { it.copy(branches = list) } } }
                        launch { repository.loadMasterSettings().onSuccess { cfg -> _uiState.update { it.copy(masterSettings = cfg) } } }
                        launch { repository.loadAdminPhase9Overview().onSuccess { p9 -> _uiState.update { it.copy(adminPhase9Overview = p9) } } }
                        launch { repository.loadAdminNotificationsOverview().onSuccess { ov -> _uiState.update { it.copy(adminNotificationsOverview = ov) } } }
                        launch { repository.loadNotificationDeliveryLogs(st.adminNotificationLogFilter).onSuccess { logs -> _uiState.update { it.copy(adminNotificationLogs = logs) } } }
                    }
                    if (role == UserRole.MASTER_ADMIN || role == UserRole.BRANCH_MANAGER || role == UserRole.COLLECTION_STAFF) {
                        launch { repository.loadCreditCollectionDashboard().onSuccess { cc -> _uiState.update { it.copy(creditCollectionDashboard = cc) } } }
                    }
                    if (role == UserRole.MASTER_ADMIN) {
                        launch { repository.loadProfitReport().onSuccess { p -> _uiState.update { it.copy(profitReport = p) } } }
                        launch { repository.loadAuditLogs(1).onSuccess { a -> _uiState.update { it.copy(auditLogPage = a) } } }
                        launch { repository.loadBackupHistory().onSuccess { b -> _uiState.update { it.copy(backupHistory = b) } } }
                    }
                    if (role != UserRole.STOCK_MANAGER) {
                        launch { repository.loadAdminVisits().onSuccess { list -> _uiState.update { it.copy(adminVisits = list) } } }
                    }
                }
                coreError.get()?.let { msg ->
                    _uiState.update { it.copy(errorMessage = msg) }
                }
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun addFarmer(request: CreateFarmerRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createFarmer(request)
                .onSuccess { farmer ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            adminFarmers = listOf(farmer) + it.adminFarmers,
                            statusMessage = "Farmer ${farmer.fullName} added.",
                        )
                    }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun toggleFarmerStatus(farmer: Farmer) {
        viewModelScope.launch {
            repository.setFarmerActive(farmer.id, !farmer.isActive)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        state.copy(adminFarmers = state.adminFarmers.map { if (it.id == updated.id) updated else it })
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun viewAdminFarmerLedger(farmer: Farmer) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadAdminFarmerLedger(farmer.id)
                .onSuccess { entries ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedAdminFarmerLedger = entries,
                            selectedAdminFarmerName = "${farmer.fullName} (${farmer.farmerCode})",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun addProduct(request: CreateProductRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createProduct(request)
                .onSuccess { product ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            adminProducts = listOf(product) + it.adminProducts,
                            statusMessage = "Product ${product.name} saved.",
                        )
                    }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun createBill(
        farmerId: String,
        items: List<CreateBillLineRequest>,
        amountPaid: Double,
        paymentMode: String,
        notes: String,
        onSuccess: () -> Unit,
    ) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createBill(CreateBillRequest(farmerId, items, amountPaid, paymentMode, notes))
                .onSuccess { resp ->
                    val billNo = resp["bill_number"] ?: ""
                    val billId = resp["bill_id"]
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastCreatedBillId = billId,
                            lastCreatedBillNumber = billNo,
                            statusMessage = "Bill $billNo created and posted to ledger.",
                        )
                    }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun recordPayment(request: RecordPaymentRequest, onSuccess: () -> Unit) {
        if (_uiState.value.isLoading) return
        val safeReq = if (request.idempotencyKey.isBlank()) {
            request.copy(idempotencyKey = java.util.UUID.randomUUID().toString())
        } else {
            request
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.recordPayment(safeReq)
                .onSuccess { payment ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Receipt ${payment.receiptNumber} recorded.",
                        )
                    }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun updateFieldVisit(visitId: String, request: UpdateVisitRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateFieldVisit(visitId, request)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            adminVisits = state.adminVisits.map { if (it.id == updated.id) updated else it },
                            statusMessage = "Visit ${updated.requestCode} updated.",
                        )
                    }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun createStaff(request: CreateStaffRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createStaffUser(request)
                .onSuccess { staff ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            adminStaff = listOf(staff) + it.adminStaff,
                            statusMessage = "Staff account created for ${staff.fullName}.",
                        )
                    }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    // ─── Phase 2: WhatsApp Communication & Consent ───────────────────────────
    fun updateOwnWhatsAppConsent(consent: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateOwnWhatsAppConsent(consent)
                .onSuccess { updated ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            session = SessionState.FarmerSignedIn(updated),
                            statusMessage = if (consent) "WhatsApp updates enabled." else "WhatsApp updates opted out.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun adminToggleFarmerWhatsAppConsent(farmer: Farmer) {
        viewModelScope.launch {
            repository.adminUpdateWhatsAppConsent(farmer.id, !farmer.whatsappConsent, farmer.paymentDueDate)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        state.copy(
                            adminFarmers = state.adminFarmers.map { if (it.id == updated.id) updated else it },
                            statusMessage = "Updated WhatsApp consent for ${updated.fullName}.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun sendBillOnWhatsApp(billId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.sendBillOnWhatsApp(billId)
                .onSuccess { log ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            whatsappMessages = listOf(log) + it.whatsappMessages,
                            statusMessage = "WhatsApp bill message status: ${log.status}",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun refreshWhatsAppHub(
        type: String = _uiState.value.whatsAppTypeFilter,
        status: String = _uiState.value.whatsAppStatusFilter,
        q: String = "",
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, whatsAppTypeFilter = type, whatsAppStatusFilter = status) }
            repository.loadWhatsAppOverview()
                .onSuccess { ov -> _uiState.update { it.copy(whatsAppOverview = ov) } }
            repository.loadWhatsAppTemplates()
                .onSuccess { tpls -> _uiState.update { it.copy(whatsAppTemplates = tpls) } }
            repository.loadWhatsAppMessages(type, status, q.trim())
                .onSuccess { list -> _uiState.update { it.copy(isLoading = false, whatsappMessages = list) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun sendPaymentReceiptOnWhatsApp(paymentId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.sendPaymentReceiptOnWhatsApp(paymentId)
                .onSuccess { log ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            whatsappMessages = listOf(log) + it.whatsappMessages,
                            statusMessage = "WhatsApp payment receipt status: ${log.status}",
                        )
                    }
                    repository.loadWhatsAppOverview().onSuccess { ov -> _uiState.update { it.copy(whatsAppOverview = ov) } }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun sendStatementOnWhatsApp(
        farmerId: String,
        periodLabel: String,
        statementType: String = "monthly",
        fromDate: String? = null,
        toDate: String? = null,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.sendStatementOnWhatsApp(farmerId, periodLabel, statementType, fromDate, toDate)
                .onSuccess { log ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            whatsappMessages = listOf(log) + it.whatsappMessages,
                            statusMessage = "WhatsApp statement status: ${log.status}",
                        )
                    }
                    repository.loadWhatsAppOverview().onSuccess { ov -> _uiState.update { it.copy(whatsAppOverview = ov) } }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun sendManualWhatsApp(farmerId: String, message: String, templateKey: String = "manual_custom") {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.sendManualWhatsApp(farmerId, message, templateKey)
                .onSuccess { log ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            whatsappMessages = listOf(log) + it.whatsappMessages,
                            statusMessage = "WhatsApp message status: ${log.status}",
                        )
                    }
                    repository.loadWhatsAppOverview().onSuccess { ov -> _uiState.update { it.copy(whatsAppOverview = ov) } }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun sendBulkWhatsApp(
        req: com.example.data.model.SendWhatsAppBulkRequest,
        onDone: (com.example.data.model.SendWhatsAppBulkResponse) -> Unit = {},
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.sendBulkWhatsApp(req)
                .onSuccess { res ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Bulk send finished: ${res.sentCount} sent, ${res.failedCount} failed, ${res.skippedCount} skipped.",
                        )
                    }
                    onDone(res)
                    refreshWhatsAppHub()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun updateWhatsAppTemplate(
        templateKey: String,
        req: com.example.data.model.UpdateWhatsAppTemplateRequest,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateWhatsAppTemplate(templateKey, req)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        val exists = state.whatsAppTemplates.any { it.templateKey == updated.templateKey }
                        val nextList = if (exists) {
                            state.whatsAppTemplates.map { if (it.templateKey == updated.templateKey) updated else it }
                        } else {
                            state.whatsAppTemplates + updated
                        }
                        state.copy(
                            isLoading = false,
                            whatsAppTemplates = nextList,
                            statusMessage = "Template ${updated.templateKey} saved.",
                        )
                    }
                    repository.loadWhatsAppOverview().onSuccess { ov -> _uiState.update { it.copy(whatsAppOverview = ov) } }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun sendReminderOnWhatsApp(farmerId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.sendReminderOnWhatsApp(farmerId)
                .onSuccess { log ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            whatsappMessages = listOf(log) + it.whatsappMessages,
                            statusMessage = "Payment reminder status: ${log.status}",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun retryWhatsAppMessage(messageId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.retryWhatsAppMessage(messageId)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            whatsappMessages = state.whatsappMessages.map { if (it.id == updated.id) updated else it },
                            statusMessage = "Retry completed with status: ${updated.status}",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun saveReminderSettings(settings: com.example.data.model.ReminderSettings) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveReminderSettings(settings)
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            reminderSettings = saved,
                            statusMessage = "Payment reminder settings saved.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    // ─── Phase 3: Credit Limits, Overrides, Reports ──────────────────────────
    fun updateFarmerCredit(farmerId: String, req: com.example.data.model.UpdateFarmerCreditRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateFarmerCredit(farmerId, req)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            adminFarmers = state.adminFarmers.map { if (it.id == updated.id) updated else it },
                            statusMessage = "Credit limit updated for ${updated.fullName} (audit logged).",
                        )
                    }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun requestCreditOverride(farmerId: String, billAmount: Double, amountPaid: Double, reason: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.requestCreditOverride(
                com.example.data.model.CreateCreditOverrideRequest(farmerId, billAmount, amountPaid, reason),
            ).onSuccess { ov ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        creditOverrides = listOf(ov) + it.creditOverrides,
                        statusMessage = "Admin approval requested for credit override.",
                    )
                }
            }.onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun reviewCreditOverride(id: String, approve: Boolean) {
        viewModelScope.launch {
            repository.reviewCreditOverride(id, approve)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        state.copy(
                            creditOverrides = state.creditOverrides.map { if (it.id == updated.id) updated.copy(farmerName = it.farmerName, farmerCode = it.farmerCode) else it },
                            statusMessage = "Override request ${updated.status}.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun refreshBusinessReport(from: String? = null, to: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadBusinessReport(from, to)
                .onSuccess { r -> _uiState.update { it.copy(isLoading = false, businessReport = r) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    // ─── Phase 4: Inventory, Batches, Purchases, Suppliers & Reports ─────────
    fun adjustStock(req: com.example.data.model.AdjustStockRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.adjustStock(req)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Stock adjustment recorded & audited.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun transferStock(req: com.example.data.model.TransferStockRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.transferStock(req)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Stock location transfer recorded.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun updateInventoryProduct(productId: String, updates: Map<String, Any?>, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateInventoryProduct(productId, updates)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Product stock details updated.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun toggleBatchRecall(batchId: String, recalled: Boolean, reason: String) {
        viewModelScope.launch {
            repository.setBatchRecall(batchId, recalled, reason)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = if (recalled) "Batch recalled & blocked from billing." else "Batch recall cleared.") }
                    refreshAdminAll()
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun toggleAllowNegativeStock(allow: Boolean) {
        viewModelScope.launch {
            repository.setAllowNegativeStock(allow)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            inventoryDashboard = it.inventoryDashboard.copy(allowNegativeStock = allow),
                            statusMessage = if (allow) "Negative stock temporarily enabled by Admin." else "Negative stock blocked.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun createSupplier(req: com.example.data.model.CreateSupplierRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createSupplier(req)
                .onSuccess { sup ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            suppliers = listOf(sup) + it.suppliers,
                            statusMessage = "Supplier ${sup.supplierName} added.",
                        )
                    }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun openSupplierLedger(supplierId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadSupplierLedger(supplierId)
                .onSuccess { resp -> _uiState.update { it.copy(isLoading = false, selectedSupplierLedger = resp) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun clearSupplierLedger() {
        _uiState.update { it.copy(selectedSupplierLedger = null) }
    }

    fun recordSupplierPayment(req: com.example.data.model.RecordSupplierPaymentRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.recordSupplierPayment(req)
                .onSuccess { pay ->
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Supplier receipt ${pay.receiptNumber} recorded.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun createPurchaseEntry(req: com.example.data.model.CreatePurchaseEntryRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createPurchaseEntry(req)
                .onSuccess { pe ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = if (pe.status == "confirmed") "Purchase ${pe.purchaseCode} confirmed & stock updated." else "Draft ${pe.purchaseCode} saved (stock unchanged).",
                        )
                    }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun confirmPurchaseEntry(purchaseId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.confirmPurchaseEntry(purchaseId)
                .onSuccess { pe ->
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Purchase ${pe.purchaseCode} confirmed; stock & supplier ledger updated.") }
                    refreshAdminAll()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun loadStockReport(
        type: String,
        from: String? = null,
        to: String? = null,
        productId: String? = null,
        supplierId: String? = null,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadStockReport(type, from, to, productId, supplierId)
                .onSuccess { r -> _uiState.update { it.copy(isLoading = false, activeStockReport = r) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    // ─── Phase 5: POS Billing, GST Settings, Barcode, Cash Book & Closing ────
    private fun todayIsoDate(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    fun saveBusinessSettings(settings: com.example.data.model.BusinessSettings, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveBusinessSettings(settings)
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            businessSettings = saved,
                            statusMessage = "Business & GST settings saved.",
                        )
                    }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun lookupBarcode(
        barcode: String,
        onFound: (com.example.data.model.BarcodeLookupResponse) -> Unit,
    ) {
        val code = barcode.trim()
        if (code.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            repository.lookupBarcode(code)
                .onSuccess { resp ->
                    if (resp.warnings.isNotEmpty()) {
                        _uiState.update { it.copy(errorMessage = "${resp.product.name}: ${resp.warnings.joinToString("; ")}") }
                    }
                    onFound(resp)
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message ?: "Barcode not found") } }
        }
    }

    fun submitPosBill(
        request: com.example.data.model.PosBillRequest,
        onSuccess: (com.example.data.model.PosBillReceipt) -> Unit,
    ) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createPosBill(request)
                .onSuccess { receipt ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastPosReceipt = receipt,
                            lastCreatedBillId = receipt.billId,
                            lastCreatedBillNumber = receipt.billNumber,
                            statusMessage = if (receipt.duplicate) {
                                "Invoice ${receipt.billNumber} already recorded (duplicate prevented)."
                            } else {
                                "Invoice ${receipt.billNumber} generated (₹${String.format(java.util.Locale.US, "%.2f", receipt.totalAmount)})."
                            },
                        )
                    }
                    refreshAdminAll()
                    onSuccess(receipt)
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun clearLastPosReceipt() {
        _uiState.update { it.copy(lastPosReceipt = null) }
    }

    fun loadCashBookForDate(date: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadCashBookSummary(date)
                .onSuccess { s -> _uiState.update { it.copy(isLoading = false, cashBookSummary = s) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun recordCashBookEntry(
        req: com.example.data.model.CreateCashBookEntryRequest,
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.recordCashBookEntry(req)
                .onSuccess { entry ->
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Cash book ${entry.txnNumber} posted.") }
                    loadCashBookForDate(req.entryDate)
                    loadShopClosingForDate(req.entryDate)
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun loadShopClosingForDate(date: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadShopClosingSummary(date)
                .onSuccess { s -> _uiState.update { it.copy(isLoading = false, shopClosingSummary = s) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun closeDay(
        date: String,
        actualCash: Double,
        reason: String,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.closeDay(com.example.data.model.CloseDayRequest(date, actualCash, reason))
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Day $date closed and locked.") }
                    loadShopClosingForDate(date)
                    loadCashBookForDate(date)
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun reopenDay(date: String, reason: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.reopenDay(date, reason)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Day $date reopened by Master Admin.") }
                    loadShopClosingForDate(date)
                    loadCashBookForDate(date)
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun loadAccountingReport(
        type: String,
        from: String? = null,
        to: String? = null,
        query: String? = null,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadAccountingReport(type, from, to, query)
                .onSuccess { r -> _uiState.update { it.copy(isLoading = false, activeAccountingReport = r) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    // ─── Phase 6: Sri Kumaran Farmer Rewards, Referrals & Offers ─────────────
    fun setShowFarmerRewardsOverlay(show: Boolean) {
        _uiState.update { it.copy(showFarmerRewardsOverlay = show, errorMessage = null) }
    }

    fun redeemFarmerReward(rewardId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.redeemReward(rewardId, java.util.UUID.randomUUID().toString())
                .onSuccess { r ->
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Redeemed ${r.rewardTitle}! Code: ${r.redemptionCode}") }
                    refreshFarmerAll()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun inviteFarmerReferral(name: String, mobile: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.inviteReferral(name.trim(), mobile.trim())
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Referral invitation recorded for $name.") }
                    refreshFarmerAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun markNotificationRead(id: String) {
        viewModelScope.launch {
            repository.markNotificationRead(id).onSuccess {
                _uiState.update { st ->
                    st.copy(notifications = st.notifications.map { if (it.id == id) it.copy(isRead = true) else it })
                }
            }
        }
    }

    fun saveLoyaltySettings(settings: com.example.data.model.LoyaltySettings, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveLoyaltySettings(settings)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Loyalty & referral rules updated.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun createRewardItem(req: com.example.data.model.CreateRewardRequest, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createRewardCatalogItem(req)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Reward benefit '${req.title}' added.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun adjustLoyaltyPoints(farmerId: String, delta: Int, reason: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.adjustLoyaltyPoints(
                com.example.data.model.AdjustLoyaltyPointsRequest(
                    farmerId = farmerId,
                    pointsDelta = delta,
                    reason = reason.trim(),
                    idempotencyKey = java.util.UUID.randomUUID().toString(),
                ),
            ).onSuccess {
                _uiState.update { it.copy(isLoading = false, statusMessage = "Points adjusted ($delta pts).") }
                refreshAdminAll()
                onSuccess()
            }.onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun updateFarmerMembership(farmerId: String, level: String, reason: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateFarmerMembership(farmerId, level, reason.trim())
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Membership updated to ${level.uppercase()}.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun reviewReferral(referralId: String, status: String, notes: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.reviewReferral(referralId, status, notes.trim())
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Referral marked as $status.") }
                    refreshAdminAll()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun createFarmerOffer(req: com.example.data.model.CreateOfferRequest, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createOffer(req)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Offer '${req.offerName}' published & farmers notified.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun toggleOfferActive(offerId: String, active: Boolean) {
        viewModelScope.launch {
            repository.setOfferActive(offerId, active)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = if (active) "Offer activated." else "Offer paused.") }
                    refreshAdminAll()
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    // ─── Phase 8: Master Admin Control, Branches, Audit, Backups & Settings ──
    fun loadMasterDashboard(
        range: String = _uiState.value.masterRange,
        from: String? = _uiState.value.masterCustomFrom.ifBlank { null },
        to: String? = _uiState.value.masterCustomTo.ifBlank { null },
        branchId: String? = _uiState.value.selectedBranchId,
    ) {
        _uiState.update {
            it.copy(
                masterRange = range,
                masterCustomFrom = from.orEmpty(),
                masterCustomTo = to.orEmpty(),
                selectedBranchId = branchId,
            )
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadMasterDashboard(range, from, to, branchId)
                .onSuccess { d -> _uiState.update { it.copy(isLoading = false, masterDashboard = d) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
            repository.loadStaffPerformance(range, from, to, branchId)
                .onSuccess { p -> _uiState.update { it.copy(staffPerformance = p) } }
        }
    }

    fun updateFarmerProfile(
        farmerId: String,
        req: com.example.data.model.UpdateFarmerProfileRequest,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateFarmerProfile(farmerId, req)
                .onSuccess { updated ->
                    _uiState.update { st ->
                        st.copy(
                            isLoading = false,
                            adminFarmers = st.adminFarmers.map { if (it.id == updated.id) updated else it },
                            statusMessage = "Farmer profile updated for ${updated.fullName}.",
                        )
                    }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun createMasterStaff(req: com.example.data.model.MasterCreateStaffRequest, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createMasterStaff(req)
                .onSuccess { st ->
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Staff account created for ${st.fullName}.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun updateMasterStaff(
        staffId: String,
        req: com.example.data.model.UpdateStaffRequest,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateMasterStaff(staffId, req)
                .onSuccess { st ->
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Updated access for ${st.fullName}.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun createBranch(req: com.example.data.model.CreateBranchRequest, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createBranch(req)
                .onSuccess { br ->
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Branch ${br.branchName} created.") }
                    refreshAdminAll()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun toggleBranchActive(branchId: String, isActive: Boolean) {
        viewModelScope.launch {
            repository.toggleBranchActive(branchId, isActive)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = if (isActive) "Branch activated." else "Branch set inactive.") }
                    refreshAdminAll()
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun loadConsolidatedReport(type: String, range: String = _uiState.value.masterRange) {
        val st = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadConsolidatedReport(type, range, st.masterCustomFrom.ifBlank { null }, st.masterCustomTo.ifBlank { null }, st.selectedBranchId)
                .onSuccess { r -> _uiState.update { it.copy(isLoading = false, consolidatedReport = r) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun loadAuditLogs(page: Int = 1, actionFilter: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadAuditLogs(page, actionFilter?.ifBlank { null })
                .onSuccess { a -> _uiState.update { it.copy(isLoading = false, auditLogPage = a) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun triggerBackupExport(
        exportType: String,
        format: String,
        notes: String = "",
        onReady: (com.example.data.model.BackupExportResponse) -> Unit,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.exportBackup(com.example.data.model.BackupExportRequest(exportType, format, notes))
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastBackupExport = resp,
                            statusMessage = "Exported ${resp.recordCount} records (${resp.filename}).",
                        )
                    }
                    repository.loadBackupHistory().onSuccess { b -> _uiState.update { it.copy(backupHistory = b) } }
                    onReady(resp)
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun saveMasterSettings(settings: com.example.data.model.MasterAdminSettings, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveMasterSettings(settings)
                .onSuccess { saved ->
                    _uiState.update { it.copy(isLoading = false, masterSettings = saved, statusMessage = "Centralized settings saved.") }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    // ─── Phase 9: Digital Passbook, QR Farmer ID, Bill Verification, Certificates & Support ──
    fun setFarmerOverlay(overlay: FarmerOverlay) {
        _uiState.update {
            it.copy(
                activeFarmerOverlay = overlay,
                showFarmerRewardsOverlay = overlay == FarmerOverlay.REWARDS,
                errorMessage = null,
            )
        }
        when (overlay) {
            FarmerOverlay.PASSBOOK -> loadFarmerPassbook()
            FarmerOverlay.QR_ID -> loadFarmerQrId()
            FarmerOverlay.CERTIFICATES -> loadFarmerCertificates()
            else -> Unit
        }
    }

    fun loadFarmerPassbook(
        from: String? = null,
        to: String? = null,
        mode: String = "all",
        sort: String = "asc",
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadFarmerPassbook(from, to, mode, sort)
                .onSuccess { pb -> _uiState.update { it.copy(isLoading = false, farmerPassbook = pb) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun openPassbookBillDetail(billId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadFarmerBillDetail(billId)
                .onSuccess { detail -> _uiState.update { it.copy(isLoading = false, selectedPassbookBillDetail = detail) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun clearPassbookBillDetail() {
        _uiState.update { it.copy(selectedPassbookBillDetail = null) }
    }

    fun submitFarmerCorrectionRequest(req: com.example.data.model.CreateCorrectionRequestBody, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.submitCorrectionRequest(req)
                .onSuccess { created ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            farmerPassbook = state.farmerPassbook.copy(
                                correctionRequests = listOf(created) + state.farmerPassbook.correctionRequests,
                            ),
                            statusMessage = "Verification request ${created.requestCode} submitted to Sri Kumaran Agro Service.",
                        )
                    }
                    onDone()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun openAdminFarmerPassbook(
        farmerId: String,
        mode: String = "all",
        from: String? = null,
        to: String? = null,
        sort: String = "asc",
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, adminTab = AdminTab.PASSBOOK) }
            repository.loadAdminFarmerPassbook(farmerId, mode, from, to, sort)
                .onSuccess { pb -> _uiState.update { it.copy(isLoading = false, adminSelectedPassbook = pb) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
            loadAdminCorrectionRequests()
        }
    }

    fun loadAdminCorrectionRequests(status: String = "all") {
        viewModelScope.launch {
            repository.loadAdminCorrectionRequests(status)
                .onSuccess { list -> _uiState.update { it.copy(adminCorrectionRequests = list) } }
        }
    }

    fun recordAdminLedgerAdjustment(
        farmerId: String,
        req: com.example.data.model.AdminPassbookAdjustmentRequest,
        onDone: () -> Unit = {},
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.recordAdminLedgerAdjustment(farmerId, req)
                .onSuccess { adj ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = if (adj.duplicate) {
                                "Duplicate adjustment ignored (${adj.referenceNumber})."
                            } else {
                                "Adjustment ${adj.referenceNumber} recorded. Updated balance: ₹${"%.2f".format(adj.balanceAfter)}."
                            },
                        )
                    }
                    openAdminFarmerPassbook(farmerId)
                    refreshAdminAll()
                    onDone()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun reverseAdminLedgerEntry(farmerId: String, entryId: String, reason: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.reverseLedgerEntry(entryId, reason)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Audited reversal posted & farmer notified.") }
                    openAdminFarmerPassbook(farmerId)
                    refreshAdminAll()
                    onDone()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun resolveAdminCorrectionRequest(id: String, status: String, notes: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.resolveAdminCorrectionRequest(id, status, notes)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            adminCorrectionRequests = state.adminCorrectionRequests.map { if (it.id == updated.id) updated else it },
                            statusMessage = "Request ${updated.requestCode} marked ${updated.status}.",
                        )
                    }
                    onDone()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun loadFarmerQrId() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadFarmerQrId()
                .onSuccess { qr -> _uiState.update { it.copy(isLoading = false, farmerQrId = qr) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun regenerateFarmerQr() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.regenerateFarmerQrId()
                .onSuccess { qr ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            farmerQrId = qr,
                            statusMessage = "New secure Farmer QR ID issued. Previous QR has been revoked.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun loadFarmerCertificates() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadFarmerCertificates()
                .onSuccess { c -> _uiState.update { it.copy(isLoading = false, farmerCertificates = c) } }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun requestCertificate(periodFrom: String?, asOfDate: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.requestAccountCertificate(periodFrom, asOfDate.ifBlank { todayIsoDate() })
                .onSuccess { cert ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Certificate ${cert.certificateRef} (${cert.status}) created.",
                        )
                    }
                    loadFarmerCertificates()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun fetchBillVerifyCode(billId: String, isFarmer: Boolean, onLoaded: (String?) -> Unit) {
        viewModelScope.launch {
            val res = if (isFarmer) repository.getFarmerBillVerifyToken(billId) else repository.getAdminBillVerifyToken(billId)
            res.onSuccess { tk ->
                _uiState.update { it.copy(activeBillVerifyCode = tk.verificationCode) }
                onLoaded(tk.verificationCode)
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message) }
                onLoaded(null)
            }
        }
    }

    fun verifyBillByCode(code: String) {
        val clean = code.removePrefix("SKAS-VERIFY:").trim().uppercase()
        if (clean.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter a valid bill verification code.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.verifyBillPublic(clean)
                .onSuccess { resp ->
                    _uiState.update { it.copy(isLoading = false, billVerificationResult = resp) }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            billVerificationResult = com.example.data.model.PublicBillVerificationResponse(
                                verificationStatus = "VERIFICATION_UNAVAILABLE",
                            ),
                        )
                    }
                }
        }
    }

    fun clearBillVerification() {
        _uiState.update { it.copy(billVerificationResult = null) }
    }

    fun scanFarmerQr(rawInput: String) {
        val clean = rawInput.trim()
        if (clean.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Scan a Farmer QR code or enter a Farmer ID.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, lastScannedFarmer = null) }
            repository.scanFarmerQr(clean)
                .onSuccess { res ->
                    _uiState.update { it.copy(isLoading = false, lastScannedFarmer = res) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun clearScannedFarmer() {
        _uiState.update { it.copy(lastScannedFarmer = null) }
    }

    fun adminRevokeFarmerQr(farmerId: String, reason: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.adminRevokeFarmerQr(farmerId, reason)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Farmer QR revoked and logged.") }
                    repository.loadAdminPhase9Overview().onSuccess { p9 -> _uiState.update { it.copy(adminPhase9Overview = p9) } }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun adminRegenerateFarmerQr(farmerId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.adminRegenerateFarmerQr(farmerId)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Farmer QR regenerated successfully.") }
                    repository.loadAdminPhase9Overview().onSuccess { p9 -> _uiState.update { it.copy(adminPhase9Overview = p9) } }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun adminReviewCertificate(certId: String, approve: Boolean, notes: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.adminReviewCertificate(certId, approve, notes)
                .onSuccess { c ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Certificate ${c.certificateRef} marked ${c.status}.",
                        )
                    }
                    repository.loadAdminPhase9Overview().onSuccess { p9 -> _uiState.update { it.copy(adminPhase9Overview = p9) } }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun saveSupportSettings(settings: com.example.data.model.SupportConfigResponse, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveSupportSettings(settings)
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            supportConfig = saved,
                            adminPhase9Overview = it.adminPhase9Overview.copy(supportConfig = saved),
                            statusMessage = "WhatsApp Support & Certificate settings saved.",
                        )
                    }
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    // ─── Phase 11: Notifications, Pay Now Intents & Controlled Offline Billing ──
    fun loadMoreNotifications() {
        val st = _uiState.value
        if (!st.notificationsHasMore || st.isLoading) return
        val nextPage = st.notificationsPage + 1
        viewModelScope.launch {
            repository.loadNotificationsPaged(nextPage, 20, st.notificationCategoryFilter).onSuccess { pg ->
                _uiState.update {
                    val merged = (it.notifications + pg.items).distinctBy { n -> n.id }
                    it.copy(
                        notifications = merged,
                        notificationsPage = pg.page,
                        notificationsHasMore = pg.hasMore,
                        unreadNotificationsCount = pg.unreadCount,
                    )
                }
            }
        }
    }

    fun filterNotificationsByCategory(category: String) {
        _uiState.update { it.copy(notificationCategoryFilter = category) }
        viewModelScope.launch {
            repository.loadNotificationsPaged(1, 20, category).onSuccess { pg ->
                _uiState.update {
                    it.copy(
                        notifications = pg.items,
                        notificationsPage = pg.page,
                        notificationsHasMore = pg.hasMore,
                        unreadNotificationsCount = pg.unreadCount,
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            repository.markAllNotificationsRead()
                .onSuccess {
                    _uiState.update { st ->
                        st.copy(
                            notifications = st.notifications.map { it.copy(isRead = true) },
                            unreadNotificationsCount = 0,
                            statusMessage = "All notifications marked as read.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun deleteNotification(id: String) {
        viewModelScope.launch {
            repository.deleteFarmerNotification(id)
                .onSuccess {
                    _uiState.update { st ->
                        val removed = st.notifications.firstOrNull { it.id == id }
                        val nextUnread = if (removed != null && !removed.isRead) {
                            (st.unreadNotificationsCount - 1).coerceAtLeast(0)
                        } else {
                            st.unreadNotificationsCount
                        }
                        st.copy(
                            notifications = st.notifications.filterNot { it.id == id },
                            unreadNotificationsCount = nextUnread,
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun clearAllNotifications() {
        viewModelScope.launch {
            repository.clearFarmerNotifications()
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            notifications = emptyList(),
                            notificationsPage = 1,
                            notificationsHasMore = false,
                            unreadNotificationsCount = 0,
                            statusMessage = "Notification history cleared.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun handleNotificationTap(targetType: String?, targetId: String?, notificationId: String?) {
        if (!notificationId.isNullOrBlank()) {
            markNotificationRead(notificationId)
        }
        val normalizedTarget = targetType?.trim()?.lowercase().orEmpty()
        when (normalizedTarget) {
            "bill" -> {
                val matched = if (!targetId.isNullOrBlank()) {
                    _uiState.value.bills.firstOrNull { it.id == targetId || it.billNumber == targetId }
                } else null
                _uiState.update {
                    it.copy(
                        activeFarmerOverlay = FarmerOverlay.NONE,
                        farmerTab = FarmerTab.BILLS,
                        selectedBill = matched,
                    )
                }
            }
            "payment", "account" -> {
                _uiState.update {
                    it.copy(
                        activeFarmerOverlay = FarmerOverlay.NONE,
                        farmerTab = FarmerTab.ACCOUNT,
                        selectedBill = null,
                    )
                }
            }
            "field_visit" -> {
                _uiState.update {
                    it.copy(
                        activeFarmerOverlay = FarmerOverlay.NONE,
                        farmerTab = FarmerTab.VISITS,
                        selectedBill = null,
                    )
                }
            }
            "offer" -> {
                _uiState.update {
                    it.copy(
                        activeFarmerOverlay = FarmerOverlay.REWARDS,
                        selectedBill = null,
                    )
                }
            }
            else -> {
                _uiState.update { it.copy(activeFarmerOverlay = FarmerOverlay.NOTIFICATIONS) }
            }
        }
    }

    fun syncPushToken(silent: Boolean = false) {
        val session = _uiState.value.session as? SessionState.FarmerSignedIn ?: return
        val context = getApplication<Application>().applicationContext
        val capability = com.example.push.PushTokenManager.capability(context)
        if (capability == com.example.push.PushTokenManager.PushCapability.CONFIG_MISSING) {
            _uiState.update {
                it.copy(
                    pushDeviceStatus = "FCM setup pending (add google-services.json and server FCM variables).",
                    statusMessage = if (!silent) "In-app notifications active. Add google-services.json for background push." else it.statusMessage,
                )
            }
            return
        }
        viewModelScope.launch {
            val token = com.example.push.PushTokenManager.fetchCurrentToken(context)
            if (token.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        pushDeviceStatus = "Unable to obtain FCM token on this device.",
                        errorMessage = if (!silent) "Could not register device for push alerts." else it.errorMessage,
                    )
                }
                return@launch
            }
            val req = com.example.data.model.PushSubscribeRequest(
                channel = "fcm_android",
                endpoint = token,
                deviceToken = token,
                platform = "android",
                appVersion = com.example.push.PushTokenManager.appVersionName(),
                deviceLabel = com.example.push.PushTokenManager.deviceLabel(),
            )
            repository.registerPushDevice(req)
                .onSuccess {
                    com.example.push.PushTokenManager.markRegisteredForUser(context, session.farmer.id)
                    val devices = repository.loadFarmerPushDevices().getOrNull()
                    _uiState.update {
                        it.copy(
                            pushDeviceStatus = if (_uiState.value.pushFcmConfigured || devices?.fcmConfigured == true) {
                                "Push registered & live"
                            } else {
                                "Device registered (awaiting server FCM variables)"
                            },
                            registeredPushDevices = devices?.items ?: it.registeredPushDevices,
                            pushFcmConfigured = devices?.fcmConfigured ?: it.pushFcmConfigured,
                            statusMessage = if (!silent) "Device registered for push notifications." else it.statusMessage,
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            pushDeviceStatus = "Sync failed: ${err.message ?: "Network error"}",
                            errorMessage = if (!silent) err.message else it.errorMessage,
                        )
                    }
                }
        }
    }

    fun refreshAdminNotifications(logStatus: String = _uiState.value.adminNotificationLogFilter) {
        val role = (_uiState.value.session as? SessionState.StaffSignedIn)?.role ?: return
        if (role != UserRole.MASTER_ADMIN && role != UserRole.BRANCH_MANAGER) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, adminNotificationLogFilter = logStatus, errorMessage = null) }
            repository.loadAdminNotificationsOverview()
                .onSuccess { ov -> _uiState.update { it.copy(adminNotificationsOverview = ov) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
            repository.loadNotificationDeliveryLogs(logStatus)
                .onSuccess { logs -> _uiState.update { it.copy(adminNotificationLogs = logs) } }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun toggleAdminNotificationCategory(categoryKey: String, isEnabled: Boolean, pushEnabled: Boolean) {
        viewModelScope.launch {
            repository.updateNotificationCategory(categoryKey, isEnabled, pushEnabled)
                .onSuccess { updated ->
                    _uiState.update { st ->
                        val nextCats = st.adminNotificationsOverview.categories.map {
                            if (it.categoryKey == updated.categoryKey) updated else it
                        }
                        st.copy(
                            adminNotificationsOverview = st.adminNotificationsOverview.copy(categories = nextCats),
                            statusMessage = "Updated ${updated.displayName}.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun saveAdminReminderSchedule(settings: com.example.data.model.ReminderScheduleSettings) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveReminderSchedule(settings)
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            adminNotificationsOverview = it.adminNotificationsOverview.copy(reminderSettings = saved),
                            statusMessage = "Credit reminder schedule saved.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun saveAdminNotificationBranding(branding: com.example.data.model.NotificationBrandingSettings) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveNotificationBranding(branding)
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            adminNotificationsOverview = it.adminNotificationsOverview.copy(branding = saved),
                            statusMessage = "Notification branding updated.",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun searchNotificationFarmers(query: String) {
        viewModelScope.launch {
            repository.searchNotificationFarmers(query.trim())
                .onSuccess { items -> _uiState.update { it.copy(notificationFarmerSearchResults = items) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun previewAdminNotification(req: com.example.data.model.NotificationPreviewRequest) {
        if (req.title.isBlank() && req.message.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter a title or message to preview.") }
            return
        }
        viewModelScope.launch {
            repository.previewAdminNotification(req)
                .onSuccess { preview -> _uiState.update { it.copy(notificationPreview = preview) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun clearNotificationPreview() {
        _uiState.update { it.copy(notificationPreview = null) }
    }

    fun processScheduledNotificationCampaigns() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.processScheduledCampaigns()
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Scheduled check complete: ${resp.processed} campaign(s) processed, ${resp.sentTotal} notification(s) sent.",
                        )
                    }
                    refreshAdminNotifications()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun sendAdminNotificationCampaign(req: com.example.data.model.CreateNotificationCampaignRequest, onSuccess: () -> Unit = {}) {
        if (req.title.isBlank() || req.message.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter both notification title and message.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.sendNotificationCampaign(req)
                .onSuccess { resp ->
                    val msg = if (resp.scheduled) {
                        "Notification scheduled for ${resp.targetCount} farmer(s)."
                    } else {
                        "Campaign sent: ${resp.sentCount} delivered, ${resp.failedCount} failed, ${resp.skippedCount} skipped."
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = msg,
                            notificationPreview = null,
                        )
                    }
                    refreshAdminNotifications()
                    onSuccess()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun runAdminCreditReminders() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.runCreditReminders()
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Credit reminders run: ${resp.sentCount} sent, ${resp.skippedCount} skipped (${resp.eligible} eligible).",
                        )
                    }
                    refreshAdminNotifications()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun sendOrderReadyAlert(farmerId: String, billId: String, billNumber: String) {
        viewModelScope.launch {
            repository.sendOrderReadyNotification(farmerId, billId, billNumber)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Order Ready alert queued for bill $billNumber.") }
                    refreshAdminNotifications()
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun retryAdminNotificationLog(logId: String) {
        viewModelScope.launch {
            repository.retryNotificationDelivery(logId)
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            statusMessage = if (resp.success) "Retry delivered successfully." else "Retry attempted (still failed).",
                        )
                    }
                    refreshAdminNotifications()
                }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun saveNotificationPreferences(prefs: com.example.data.model.NotificationPreferences) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveNotificationPreferences(prefs)
                .onSuccess { saved ->
                    _uiState.update { it.copy(isLoading = false, notificationPrefs = saved, statusMessage = "Notification preferences updated.") }
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun submitFarmerPaymentIntent(amount: Double, mode: String, utr: String, notes: String, onSuccess: () -> Unit = {}) {
        if (amount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "Enter a valid amount greater than ₹0.") }
            return
        }
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.createFarmerPaymentIntent(
                com.example.data.model.CreatePaymentIntentRequest(amount, mode, utr.trim(), notes.trim()),
            ).onSuccess { intent ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        paymentIntents = listOf(intent) + it.paymentIntents,
                        statusMessage = "Payment request ${intent.intentRef} submitted (pending verification).",
                    )
                }
                onSuccess()
            }.onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun saveOfflineBillDraft(
        farmerId: String,
        farmerLabel: String,
        lines: List<com.example.data.model.OfflineDraftLine>,
        amountPaid: Double,
        paymentMode: String,
        notes: String,
        onSaved: () -> Unit = {},
    ) {
        if (farmerId.isBlank() || lines.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Select a farmer and at least one product line.") }
            return
        }
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
        val draft = com.example.data.model.OfflineBillDraft(
            idempotencyKey = java.util.UUID.randomUUID().toString(),
            farmerId = farmerId.trim(),
            farmerLabel = farmerLabel.trim(),
            items = lines,
            amountPaid = amountPaid.coerceAtLeast(0.0),
            paymentMode = paymentMode,
            notes = notes.trim(),
            createdOfflineAt = stamp,
            syncStatus = "pending_sync",
        )
        val updated = listOf(draft) + _uiState.value.offlineBillDrafts
        offlineCache.saveOfflineDrafts(updated)
        _uiState.update {
            it.copy(
                offlineBillDrafts = updated,
                statusMessage = "Draft saved locally as Pending Sync. Official bill number will be generated on server confirmation.",
            )
        }
        onSaved()
    }

    fun removeOfflineBillDraft(idempotencyKey: String) {
        val updated = _uiState.value.offlineBillDrafts.filterNot { it.idempotencyKey == idempotencyKey }
        offlineCache.saveOfflineDrafts(updated)
        _uiState.update { it.copy(offlineBillDrafts = updated) }
    }

    fun retryRejectedDraft(idempotencyKey: String) {
        val updated = _uiState.value.offlineBillDrafts.map {
            if (it.idempotencyKey == idempotencyKey) it.copy(syncStatus = "pending_sync", errorMessage = "") else it
        }
        offlineCache.saveOfflineDrafts(updated)
        _uiState.update { it.copy(offlineBillDrafts = updated) }
        if (_uiState.value.isOnline) syncOfflineBillDrafts()
    }

    fun syncOfflineBillDrafts() {
        val pending = _uiState.value.offlineBillDrafts.filter { it.syncStatus == "pending_sync" }
        if (pending.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "No pending offline drafts to sync.") }
            return
        }
        if (!_uiState.value.isOnline) {
            _uiState.update { it.copy(errorMessage = "Device is offline. Drafts remain safely queued.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.syncOfflineBills(pending)
                .onSuccess { resp ->
                    val mapByKey = resp.results.associateBy { it.idempotencyKey }
                    val merged = _uiState.value.offlineBillDrafts.map { draft ->
                        val res = mapByKey[draft.idempotencyKey] ?: return@map draft
                        draft.copy(
                            syncStatus = res.status,
                            serverBillNumber = res.billNumber.ifBlank { draft.serverBillNumber },
                            errorMessage = res.error,
                        )
                    }
                    offlineCache.saveOfflineDrafts(merged)
                    val syncedCount = resp.results.count { it.status == "synced" || it.status == "duplicate" }
                    val rejCount = resp.results.count { it.status == "rejected" }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            offlineBillDrafts = merged,
                            statusMessage = "Sync done: $syncedCount confirmed, $rejCount rejected (preserved for correction).",
                        )
                    }
                    if (syncedCount > 0) refreshAdminAll()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = "Sync failed: ${err.message}. Drafts preserved.") }
                }
        }
    }

    // ─── Phase 3: Automated Credit Reminder System & Collection Hub ──────────
    fun refreshCreditCollectionDashboard(q: String = "") {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadCreditCollectionDashboard(q)
                .onSuccess { cc ->
                    _uiState.update { it.copy(isLoading = false, creditCollectionDashboard = cc) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun updateCreditStageConfig(stageKey: String, req: com.example.data.model.UpdateCreditStageRequest) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.updateCreditStageConfig(stageKey, req)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Reminder stage '$stageKey' updated.") }
                    refreshCreditCollectionDashboard()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun saveCreditQuietHours(settings: com.example.data.model.CreditReminderSettings) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveCreditQuietHours(settings)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, statusMessage = "Scheduler & quiet hours settings saved (Asia/Kolkata).") }
                    refreshCreditCollectionDashboard()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun toggleFarmerRemindersPaused(farmerId: String, paused: Boolean, reason: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.toggleFarmerRemindersPaused(farmerId, paused, reason)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = if (paused) "Credit reminders paused for farmer." else "Credit reminders resumed for farmer.",
                        )
                    }
                    refreshCreditCollectionDashboard()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun runCreditReminderScheduler(force: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.runCreditReminderScheduler(force)
                .onSuccess { r ->
                    val msg = when {
                        r.quietHoursSkipped -> "Skipped: currently inside quiet hours (Asia/Kolkata)."
                        r.skipped -> r.reason ?: "Scheduler run skipped."
                        else -> "Scheduler run done: ${r.sentCount} sent, ${r.skippedCount} skipped, ${r.cancelledPaidCount} paid/cancelled, ${r.failedCount} failed."
                    }
                    _uiState.update { it.copy(isLoading = false, statusMessage = msg) }
                    refreshCreditCollectionDashboard()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }

    fun retryCreditSchedule(scheduleId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.retryCreditReminderSchedule(scheduleId)
                .onSuccess { r ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = r.message ?: if (r.success) "Reminder retried successfully." else "Retry processed (status: ${r.status ?: "updated"}).",
                        )
                    }
                    refreshCreditCollectionDashboard()
                }
                .onFailure { err -> _uiState.update { it.copy(isLoading = false, errorMessage = err.message) } }
        }
    }
}
