package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Agriculture
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.localization.stringsFor
import com.example.data.model.AppLanguage
import com.example.data.model.Farmer
import com.example.ui.screens.AccountLedgerScreen
import com.example.ui.screens.AdminPortalScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BillVerificationDialog
import com.example.ui.screens.BillsScreen
import com.example.ui.screens.BrandOpeningScreen
import com.example.ui.screens.ChangePasswordScreen
import com.example.ui.screens.FarmerCertificatesScreen
import com.example.ui.screens.FarmerDashboardScreen
import com.example.ui.screens.FarmerMoreMenuDialog
import com.example.ui.screens.FarmerNotificationsScreen
import com.example.ui.screens.FarmerPassbookScreen
import com.example.ui.screens.FarmerPayNowScreen
import com.example.ui.screens.FarmerProfileCompletionScreen
import com.example.ui.screens.FarmerProfileScreen
import com.example.ui.screens.FarmerQrIdScreen
import com.example.ui.screens.FarmerRewardsScreen
import com.example.ui.screens.FieldVisitScreen
import com.example.ui.screens.LandingScreen
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.SoftMintContainer
import com.example.ui.theme.SriKumaranAgroTheme
import com.example.ui.viewmodel.AgroViewModel
import com.example.ui.viewmodel.EntryStage
import com.example.ui.viewmodel.FarmerOverlay
import com.example.ui.viewmodel.FarmerTab
import com.example.ui.viewmodel.MainUiState
import com.example.ui.viewmodel.SessionState
import com.example.util.Phase9Exporter

class MainActivity : ComponentActivity() {
    private val pendingNotificationIntent = mutableStateOf<android.content.Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingNotificationIntent.value = intent
        setContent {
            val vm: AgroViewModel = viewModel()
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val activeNotifIntent by pendingNotificationIntent

            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(lifecycleOwner, uiState.session) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME &&
                        uiState.session is SessionState.FarmerSignedIn
                    ) {
                        vm.refreshFarmerSilently()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }

            androidx.compose.runtime.LaunchedEffect(uiState.session) {
                if (uiState.session is SessionState.FarmerSignedIn) {
                    while (true) {
                        kotlinx.coroutines.delay(30_000L)
                        if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                            vm.refreshFarmerSilently()
                        }
                    }
                }
            }

            androidx.compose.runtime.LaunchedEffect(activeNotifIntent, uiState.session) {
                val targetIntent = activeNotifIntent ?: return@LaunchedEffect
                if (uiState.session is SessionState.FarmerSignedIn) {
                    val targetType = targetIntent.getStringExtra(com.example.util.LocalNotificationHelper.EXTRA_TARGET_TYPE)
                    val targetId = targetIntent.getStringExtra(com.example.util.LocalNotificationHelper.EXTRA_TARGET_ID)
                    val notifId = targetIntent.getStringExtra(com.example.util.LocalNotificationHelper.EXTRA_NOTIFICATION_ID)
                    if (!targetType.isNullOrBlank() || !notifId.isNullOrBlank()) {
                        vm.handleNotificationTap(targetType, targetId, notifId)
                        pendingNotificationIntent.value = null
                    }
                }
            }

            SriKumaranAgroTheme(isTamil = uiState.language == AppLanguage.TAMIL) {
                AnimatedContent(
                    targetState = uiState.session,
                    contentKey = { it::class },
                    transitionSpec = {
                        (fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                            scaleIn(initialScale = 0.96f, animationSpec = tween(420, easing = FastOutSlowInEasing)))
                            .togetherWith(fadeOut(tween(260)))
                    },
                    label = "session_portal_transition",
                ) { session ->
                when (session) {
                    is SessionState.Unauthenticated -> {
                        Crossfade(
                            targetState = uiState.entryStage,
                            animationSpec = tween(durationMillis = 360),
                            label = "entry_stage_fade",
                        ) { stage ->
                            when (stage) {
                                EntryStage.SPLASH -> BrandOpeningScreen(
                                    onFinished = { vm.setEntryStage(EntryStage.LANDING) },
                                )

                                EntryStage.LANDING -> LandingScreen(
                                    language = uiState.language,
                                    onToggleLanguage = vm::toggleLanguage,
                                    onFarmerLogin = { vm.openAuth() },
                                )

                                EntryStage.AUTH -> AuthScreen(
                                    uiState = uiState,
                                    onToggleLanguage = vm::toggleLanguage,
                                    onBackToLanding = { vm.setEntryStage(EntryStage.LANDING) },
                                    onSendOtp = vm::sendOtp,
                                    onVerifyOtp = vm::verifyOtp,
                                    onResetOtp = vm::resetOtpStep,
                                    onCheckOtpStatus = vm::checkOtpStatus,
                                    onRequestRegistration = vm::submitFarmerRegistrationRequest,
                                    onClearMessages = vm::clearMessages,
                                    onRetryBackendHealth = vm::refreshBackendHealth,
                                )
                            }
                        }
                    }

                    is SessionState.FarmerSignedIn -> {
                        if (uiState.requiresProfileCompletion) {
                            FarmerProfileCompletionScreen(
                                farmer = session.farmer,
                                language = uiState.language,
                                isLoading = uiState.isLoading,
                                errorMessage = uiState.errorMessage,
                                onToggleLanguage = vm::toggleLanguage,
                                onSubmitProfile = vm::completeFarmerProfile,
                                onSignOut = vm::signOut,
                            )
                        } else when (uiState.activeFarmerOverlay) {
                            FarmerOverlay.REWARDS -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing),
                            ) {
                                FarmerRewardsScreen(
                                    rewards = uiState.farmerRewards,
                                    notifications = uiState.notifications,
                                    statusMessage = uiState.statusMessage,
                                    errorMessage = uiState.errorMessage,
                                    onBack = { vm.setFarmerOverlay(FarmerOverlay.NONE) },
                                    onRedeemReward = vm::redeemFarmerReward,
                                    onInviteReferral = vm::inviteFarmerReferral,
                                    onMarkNotificationRead = vm::markNotificationRead,
                                )
                            }

                            FarmerOverlay.PASSBOOK -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing),
                            ) {
                                FarmerPassbookScreen(
                                    farmer = session.farmer,
                                    passbook = uiState.farmerPassbook,
                                    selectedBillDetail = uiState.selectedPassbookBillDetail,
                                    statusMessage = uiState.statusMessage,
                                    errorMessage = uiState.errorMessage,
                                    onFilterPassbook = { from, to, mode, sort -> vm.loadFarmerPassbook(from, to, mode, sort) },
                                    onOpenBillDetail = vm::openPassbookBillDetail,
                                    onClearBillDetail = vm::clearPassbookBillDetail,
                                    onSubmitCorrection = vm::submitFarmerCorrectionRequest,
                                    onBack = { vm.setFarmerOverlay(FarmerOverlay.NONE) },
                                )
                            }

                            FarmerOverlay.QR_ID -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing),
                            ) {
                                FarmerQrIdScreen(
                                    qrId = uiState.farmerQrId,
                                    statusMessage = uiState.statusMessage,
                                    errorMessage = uiState.errorMessage,
                                    onRegenerate = vm::regenerateFarmerQr,
                                    onBack = { vm.setFarmerOverlay(FarmerOverlay.NONE) },
                                )
                            }

                            FarmerOverlay.CERTIFICATES -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing),
                            ) {
                                FarmerCertificatesScreen(
                                    farmer = session.farmer,
                                    response = uiState.farmerCertificates,
                                    statusMessage = uiState.statusMessage,
                                    errorMessage = uiState.errorMessage,
                                    onRequestCertificate = { f, a -> vm.requestCertificate(f, a) },
                                    onBack = { vm.setFarmerOverlay(FarmerOverlay.NONE) },
                                )
                            }

                            FarmerOverlay.NOTIFICATIONS -> Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing),
                            ) {
                                FarmerNotificationsScreen(
                                    notifications = uiState.notifications,
                                    unreadCount = uiState.unreadNotificationsCount,
                                    activeCategory = uiState.notificationCategoryFilter,
                                    hasMore = uiState.notificationsHasMore,
                                    prefs = uiState.notificationPrefs,
                                    pushFcmConfigured = uiState.pushFcmConfigured,
                                    pushDeviceStatus = uiState.pushDeviceStatus,
                                    registeredDevices = uiState.registeredPushDevices,
                                    onFilterCategory = vm::filterNotificationsByCategory,
                                    onLoadMore = vm::loadMoreNotifications,
                                    onMarkRead = vm::markNotificationRead,
                                    onMarkAllRead = vm::markAllNotificationsRead,
                                    onDeleteNotification = vm::deleteNotification,
                                    onClearAll = vm::clearAllNotifications,
                                    onOpenTarget = { n -> vm.handleNotificationTap(n.targetType, n.targetId, n.id) },
                                    onSyncPushDevice = { vm.syncPushToken(silent = false) },
                                    onSavePrefs = vm::saveNotificationPreferences,
                                    onBack = { vm.setFarmerOverlay(FarmerOverlay.NONE) },
                                )
                            }

                            FarmerOverlay.NONE -> FarmerShell(
                                farmer = session.farmer,
                                uiState = uiState,
                                onSelectTab = vm::setFarmerTab,
                                onToggleLanguage = vm::toggleLanguage,
                                onRefresh = vm::refreshFarmerAll,
                                onSelectBill = vm::selectBill,
                                onFetchBillVerifyCode = vm::fetchBillVerifyCode,
                                onVerifyBillCode = vm::verifyBillByCode,
                                onSubmitVisit = vm::submitFieldVisit,
                                onSubmitPaymentIntent = { amt, mode, utr, note ->
                                    vm.submitFarmerPaymentIntent(amt, mode, utr, note)
                                },
                                onToggleWhatsAppConsent = vm::updateOwnWhatsAppConsent,
                                onUpdateProfile = vm::updateFarmerProfile,
                                onOpenRewards = { vm.setFarmerOverlay(FarmerOverlay.REWARDS) },
                                onOpenPassbook = { vm.setFarmerOverlay(FarmerOverlay.PASSBOOK) },
                                onOpenQrId = { vm.setFarmerOverlay(FarmerOverlay.QR_ID) },
                                onOpenCertificates = { vm.setFarmerOverlay(FarmerOverlay.CERTIFICATES) },
                                onOpenNotifications = { vm.setFarmerOverlay(FarmerOverlay.NOTIFICATIONS) },
                                onClearMessages = vm::clearMessages,
                                onSignOut = vm::signOut,
                            )
                        }
                    }

                    is SessionState.StaffSignedIn -> {
                        if (uiState.mustChangePassword) {
                            ChangePasswordScreen(
                                email = session.staff.email,
                                isLoading = uiState.isLoading,
                                errorMessage = uiState.errorMessage,
                                onChangePassword = vm::changeAdminPassword,
                                onSignOut = vm::signOut,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing),
                            ) {
                                AdminPortalScreen(
                                    staff = session.staff,
                                    role = session.role,
                                    uiState = uiState,
                                    onSelectTab = vm::setAdminTab,
                                    onToggleLanguage = vm::toggleLanguage,
                                    onRefresh = vm::refreshAdminAll,
                                    onSignOut = vm::signOut,
                                    onAddFarmer = vm::addFarmer,
                                    onToggleFarmerActive = vm::toggleFarmerStatus,
                                    onViewFarmerLedger = vm::viewAdminFarmerLedger,
                                    onClearFarmerLedger = vm::clearSelectedAdminLedger,
                                    onAddProduct = vm::addProduct,
                                    onCreateBill = vm::createBill,
                                    onRecordPayment = vm::recordPayment,
                                    onUpdateVisit = vm::updateFieldVisit,
                                    onCreateStaff = vm::createStaff,
                                    onSendBillWhatsApp = vm::sendBillOnWhatsApp,
                                    onSendPaymentWhatsApp = vm::sendPaymentReceiptOnWhatsApp,
                                    onSendStatementWhatsApp = { f, p, t, from, to -> vm.sendStatementOnWhatsApp(f, p, t, from, to) },
                                    onSendReminderWhatsApp = vm::sendReminderOnWhatsApp,
                                    onSendManualWhatsApp = vm::sendManualWhatsApp,
                                    onSendBulkWhatsApp = vm::sendBulkWhatsApp,
                                    onRetryWhatsApp = vm::retryWhatsAppMessage,
                                    onRefreshWhatsAppHub = vm::refreshWhatsAppHub,
                                    onUpdateWhatsAppTemplate = vm::updateWhatsAppTemplate,
                                    onSaveReminderSettings = vm::saveReminderSettings,
                                    onToggleFarmerConsent = vm::adminToggleFarmerWhatsAppConsent,
                                    onUpdateFarmerCredit = vm::updateFarmerCredit,
                                    onRequestCreditOverride = vm::requestCreditOverride,
                                    onReviewCreditOverride = vm::reviewCreditOverride,
                                    onRefreshBusinessReport = vm::refreshBusinessReport,
                                    onAdjustStock = vm::adjustStock,
                                    onTransferStock = vm::transferStock,
                                    onUpdateInventoryProduct = vm::updateInventoryProduct,
                                    onToggleBatchRecall = vm::toggleBatchRecall,
                                    onToggleAllowNegativeStock = vm::toggleAllowNegativeStock,
                                    onCreateSupplier = vm::createSupplier,
                                    onOpenSupplierLedger = vm::openSupplierLedger,
                                    onCloseSupplierLedger = vm::clearSupplierLedger,
                                    onRecordSupplierPayment = vm::recordSupplierPayment,
                                    onCreatePurchaseEntry = vm::createPurchaseEntry,
                                    onConfirmPurchaseEntry = vm::confirmPurchaseEntry,
                                    onLoadStockReport = vm::loadStockReport,
                                    onLookupBarcode = vm::lookupBarcode,
                                    onSubmitPosBill = vm::submitPosBill,
                                    onClearPosReceipt = vm::clearLastPosReceipt,
                                    onSaveBusinessSettings = vm::saveBusinessSettings,
                                    onLoadCashBookDate = vm::loadCashBookForDate,
                                    onAddCashBookEntry = vm::recordCashBookEntry,
                                    onLoadShopClosingDate = vm::loadShopClosingForDate,
                                    onCloseDay = { d, actual, r -> vm.closeDay(d, actual, r) },
                                    onReopenDay = { d, r -> vm.reopenDay(d, r) },
                                    onLoadAccountingReport = { t, f, to, q -> vm.loadAccountingReport(t, f, to, q) },
                                    onSaveLoyaltySettings = vm::saveLoyaltySettings,
                                    onCreateReward = vm::createRewardItem,
                                    onAdjustLoyaltyPoints = vm::adjustLoyaltyPoints,
                                    onUpdateFarmerMembership = vm::updateFarmerMembership,
                                    onReviewReferral = vm::reviewReferral,
                                    onCreateOffer = vm::createFarmerOffer,
                                    onToggleOfferActive = vm::toggleOfferActive,
                                    onLoadMasterDashboard = vm::loadMasterDashboard,
                                    onUpdateFarmerProfile = vm::updateFarmerProfile,
                                    onCreateMasterStaff = vm::createMasterStaff,
                                    onUpdateMasterStaff = vm::updateMasterStaff,
                                    onCreateBranch = vm::createBranch,
                                    onToggleBranchActive = vm::toggleBranchActive,
                                    onLoadConsolidatedReport = { t -> vm.loadConsolidatedReport(t) },
                                    onLoadAuditLogs = { p, a -> vm.loadAuditLogs(p, a) },
                                    onExportBackup = { t, f, cb -> vm.triggerBackupExport(t, f, "", cb) },
                                    onSaveMasterSettings = { cfg -> vm.saveMasterSettings(cfg) },
                                    onScanFarmerQr = vm::scanFarmerQr,
                                    onClearScannedFarmer = vm::clearScannedFarmer,
                                    onVerifyBillCode = vm::verifyBillByCode,
                                    onAdminRevokeQr = vm::adminRevokeFarmerQr,
                                    onAdminRegenerateQr = vm::adminRegenerateFarmerQr,
                                    onAdminReviewCertificate = vm::adminReviewCertificate,
                                    onSaveSupportSettings = { cfg -> vm.saveSupportSettings(cfg) },
                                    onSaveOfflineDraft = { fId, fLabel, lines, paid, mode, note ->
                                        vm.saveOfflineBillDraft(fId, fLabel, lines, paid, mode, note)
                                    },
                                    onSyncOfflineDrafts = vm::syncOfflineBillDrafts,
                                    onRetryOfflineDraft = vm::retryRejectedDraft,
                                    onDeleteOfflineDraft = vm::removeOfflineBillDraft,
                                    onRefreshAdminNotifications = { st -> vm.refreshAdminNotifications(st) },
                                    onSearchNotificationFarmers = vm::searchNotificationFarmers,
                                    onPreviewAdminNotification = vm::previewAdminNotification,
                                    onClearNotificationPreview = vm::clearNotificationPreview,
                                    onProcessScheduledCampaigns = vm::processScheduledNotificationCampaigns,
                                    onToggleAdminNotificationCategory = vm::toggleAdminNotificationCategory,
                                    onSaveAdminReminderSchedule = vm::saveAdminReminderSchedule,
                                    onSaveAdminNotificationBranding = vm::saveAdminNotificationBranding,
                                    onSendAdminNotificationCampaign = vm::sendAdminNotificationCampaign,
                                    onRunAdminCreditReminders = vm::runAdminCreditReminders,
                                    onRetryAdminNotificationLog = vm::retryAdminNotificationLog,
                                    onRefreshCreditCollection = vm::refreshCreditCollectionDashboard,
                                    onUpdateCreditStage = vm::updateCreditStageConfig,
                                    onSaveCreditQuietHours = vm::saveCreditQuietHours,
                                    onToggleFarmerRemindersPaused = vm::toggleFarmerRemindersPaused,
                                    onRunCreditReminderScheduler = vm::runCreditReminderScheduler,
                                    onRetryCreditSchedule = vm::retryCreditSchedule,
                                    onOpenAdminFarmerPassbook = { id, mode, from, to, sort -> vm.openAdminFarmerPassbook(id, mode, from, to, sort) },
                                    onRecordAdminLedgerAdjustment = vm::recordAdminLedgerAdjustment,
                                    onReverseAdminLedgerEntry = vm::reverseAdminLedgerEntry,
                                    onResolveAdminCorrectionRequest = vm::resolveAdminCorrectionRequest,
                                )
                            }
                        }
                    }
                }
                }

                uiState.billVerificationResult?.let { vr ->
                    BillVerificationDialog(
                        result = vr,
                        onDismiss = vm::clearBillVerification,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingNotificationIntent.value = intent
    }
}

private data class NavItem(
    val tab: FarmerTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

@Composable
private fun FarmerShell(
    farmer: Farmer,
    uiState: MainUiState,
    onSelectTab: (FarmerTab) -> Unit,
    onToggleLanguage: () -> Unit,
    onRefresh: () -> Unit,
    onSelectBill: (com.example.data.model.Bill?) -> Unit,
    onFetchBillVerifyCode: (String, Boolean, (String?) -> Unit) -> Unit,
    onVerifyBillCode: (String) -> Unit,
    onSubmitVisit: (String, String, String, String, String, String, String, () -> Unit) -> Unit,
    onSubmitPaymentIntent: (Double, String, String, String) -> Unit,
    onToggleWhatsAppConsent: (Boolean) -> Unit,
    onUpdateProfile: (String, String, String, String, String) -> Unit,
    onOpenRewards: () -> Unit,
    onOpenPassbook: () -> Unit,
    onOpenQrId: () -> Unit,
    onOpenCertificates: () -> Unit,
    onOpenNotifications: () -> Unit,
    onClearMessages: () -> Unit,
    onSignOut: () -> Unit,
) {
    val s = stringsFor(uiState.language)
    val context = LocalContext.current
    var showMoreMenu by remember { mutableStateOf(false) }
    val openWhatsAppSupport: () -> Unit = {
        val cfg = uiState.supportConfig.let {
            if (it.whatsappSupportNumber.isNotBlank()) it
            else it.copy(whatsappSupportNumber = uiState.shopWhatsAppNumber)
        }
        if (cfg.whatsappSupportNumber.isNotBlank()) {
            Phase9Exporter.openWhatsAppSupport(context, cfg, farmer.farmerCode)
        } else {
            onSelectTab(FarmerTab.ACCOUNT)
        }
    }

    val navItems = listOf(
        NavItem(FarmerTab.HOME, s.navHome, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
        NavItem(FarmerTab.BILLS, s.navBills, Icons.Rounded.ReceiptLong, Icons.Outlined.ReceiptLong, "nav_bills"),
        NavItem(FarmerTab.ACCOUNT, s.navAccount, Icons.Rounded.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet, "nav_account"),
        NavItem(FarmerTab.PAY_NOW, "Pay Now", Icons.Rounded.Payments, Icons.Outlined.Payments, "nav_pay_now"),
        NavItem(FarmerTab.PROFILE, s.navProfile, Icons.Rounded.Person, Icons.Outlined.Person, "nav_profile"),
    )

    if (uiState.farmerTab != FarmerTab.HOME && uiState.selectedBill == null) {
        BackHandler { onSelectTab(FarmerTab.HOME) }
    }

    if (showMoreMenu) {
        FarmerMoreMenuDialog(
            language = uiState.language,
            onDismiss = { showMoreMenu = false },
            onOpenPassbook = onOpenPassbook,
            onOpenQrId = onOpenQrId,
            onOpenCertificates = onOpenCertificates,
            onOpenFieldVisit = { onSelectTab(FarmerTab.VISITS) },
            onOpenNotifications = onOpenNotifications,
            onOpenWhatsApp = openWhatsAppSupport,
            onToggleLanguage = onToggleLanguage,
            onLogout = onSignOut,
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    navItems.forEach { item ->
                        val selected = uiState.farmerTab == item.tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { onSelectTab(item.tab) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                )
                            },
                            label = { Text(item.label, maxLines = 1) },
                            modifier = Modifier.testTag(item.testTag),
                        )
                    }
                }
                androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
                    FarmerStatusStrip(uiState = uiState, onRefresh = onRefresh, onDismiss = onClearMessages)
                    Box(modifier = Modifier.weight(1f)) {
                        FarmerTabContent(
                            farmer, uiState, onSelectTab, onToggleLanguage, onRefresh, onSelectBill,
                            onFetchBillVerifyCode, onVerifyBillCode, onSubmitVisit, onSubmitPaymentIntent,
                            onToggleWhatsAppConsent, onUpdateProfile, onOpenRewards, onOpenPassbook, onOpenQrId,
                            onOpenCertificates, onOpenNotifications, { showMoreMenu = true },
                            openWhatsAppSupport, onSignOut,
                        )
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.statusBars,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        navItems.forEach { item ->
                            val selected = uiState.farmerTab == item.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { onSelectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                    )
                                },
                                label = { Text(item.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(item.testTag),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    FarmerStatusStrip(uiState = uiState, onRefresh = onRefresh, onDismiss = onClearMessages)
                    Box(modifier = Modifier.weight(1f)) {
                        FarmerTabContent(
                            farmer, uiState, onSelectTab, onToggleLanguage, onRefresh, onSelectBill,
                            onFetchBillVerifyCode, onVerifyBillCode, onSubmitVisit, onSubmitPaymentIntent,
                            onToggleWhatsAppConsent, onUpdateProfile, onOpenRewards, onOpenPassbook, onOpenQrId,
                            onOpenCertificates, onOpenNotifications, { showMoreMenu = true },
                            openWhatsAppSupport, onSignOut,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FarmerStatusStrip(
    uiState: MainUiState,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (uiState.isLoading) {
        androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    if (!uiState.statusMessage.isNullOrBlank()) {
        androidx.compose.material3.Surface(
            color = SoftMintContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = uiState.statusMessage,
                    color = ForestGreen,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("OK") }
            }
        }
    }
    if (!uiState.errorMessage.isNullOrBlank()) {
        androidx.compose.material3.Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = uiState.errorMessage,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.TextButton(onClick = onRefresh) { Text("Retry") }
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    }
}

@Composable
private fun FarmerTabContent(
    farmer: Farmer,
    uiState: MainUiState,
    onSelectTab: (FarmerTab) -> Unit,
    onToggleLanguage: () -> Unit,
    onRefresh: () -> Unit,
    onSelectBill: (com.example.data.model.Bill?) -> Unit,
    onFetchBillVerifyCode: (String, Boolean, (String?) -> Unit) -> Unit,
    onVerifyBillCode: (String) -> Unit,
    onSubmitVisit: (String, String, String, String, String, String, String, () -> Unit) -> Unit,
    onSubmitPaymentIntent: (Double, String, String, String) -> Unit,
    onToggleWhatsAppConsent: (Boolean) -> Unit,
    onUpdateProfile: (String, String, String, String, String) -> Unit,
    onOpenRewards: () -> Unit,
    onOpenPassbook: () -> Unit,
    onOpenQrId: () -> Unit,
    onOpenCertificates: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onOpenWhatsAppSupport: () -> Unit,
    onSignOut: () -> Unit,
) {
    when (uiState.farmerTab) {
        FarmerTab.HOME -> FarmerDashboardScreen(
            farmer = farmer,
            uiState = uiState,
            onToggleLanguage = onToggleLanguage,
            onRefresh = onRefresh,
            onRequestFieldVisit = { onSelectTab(FarmerTab.VISITS) },
            onOpenBills = { onSelectTab(FarmerTab.BILLS) },
            onOpenLedger = { onSelectTab(FarmerTab.ACCOUNT) },
            onOpenPayNow = { onSelectTab(FarmerTab.PAY_NOW) },
            onOpenRewards = onOpenRewards,
            onOpenPassbook = onOpenPassbook,
            onOpenQrId = onOpenQrId,
            onOpenCertificates = onOpenCertificates,
            onOpenNotifications = onOpenNotifications,
            onOpenMoreMenu = onOpenMoreMenu,
        )

        FarmerTab.BILLS -> BillsScreen(
            farmer = farmer,
            uiState = uiState,
            onSelectBill = onSelectBill,
            onFetchBillVerifyCode = onFetchBillVerifyCode,
            onVerifyBillCode = onVerifyBillCode,
        )

        FarmerTab.ACCOUNT -> AccountLedgerScreen(
            farmer = farmer,
            uiState = uiState,
        )

        FarmerTab.PAY_NOW -> FarmerPayNowScreen(
            farmer = farmer,
            isOnline = uiState.isOnline,
            isOfflineData = uiState.isOfflineData,
            lastSyncedAt = uiState.lastSyncedAt,
            paymentIntents = uiState.paymentIntents,
            onSubmitPaymentIntent = onSubmitPaymentIntent,
            onOpenWhatsAppSupport = onOpenWhatsAppSupport,
        )

        FarmerTab.VISITS -> FieldVisitScreen(
            farmer = farmer,
            uiState = uiState,
            onSubmitVisit = onSubmitVisit,
        )

        FarmerTab.PROFILE -> FarmerProfileScreen(
            farmer = farmer,
            uiState = uiState,
            onToggleLanguage = onToggleLanguage,
            onToggleWhatsAppConsent = onToggleWhatsAppConsent,
            onUpdateProfile = onUpdateProfile,
            onSignOut = onSignOut,
        )
    }
}
