package com.example.data.network

import com.example.data.model.AppNotification
import com.example.data.model.AuthSessionResponse
import com.example.data.model.Bill
import com.example.data.model.CreateBillRequest
import com.example.data.model.CreateFarmerRequest
import com.example.data.model.CreateFieldVisitRequest
import com.example.data.model.CreateProductRequest
import com.example.data.model.CreateStaffRequest
import com.example.data.model.Farmer
import com.example.data.model.FarmerDashboardResponse
import com.example.data.model.FarmerRegistrationRequest
import com.example.data.model.FieldVisitRequest
import com.example.data.model.ItemsResponse
import com.example.data.model.LedgerEntry
import com.example.data.model.Payment
import com.example.data.model.Product
import com.example.data.model.RecordPaymentRequest
import com.example.data.model.SendOtpRequest
import com.example.data.model.SendOtpResponse
import com.example.data.model.StaffLoginRequest
import com.example.data.model.StaffUser
import com.example.data.model.UpdateVisitRequest
import com.example.data.model.VerifyOtpRequest
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface AgroApiService {
    // Auth & OTP (dedicated Nhost Functions under /v1/api/auth/*)
    @POST("auth/send-otp")
    suspend fun sendFarmerOtp(@Body request: SendOtpRequest): SendOtpResponse

    @GET("auth/farmer/otp-status/{otp_id}")
    suspend fun getFarmerOtpStatus(@Path("otp_id") otpId: String): com.example.data.model.OtpStatusResponse

    @POST("auth/verify-otp")
    suspend fun verifyFarmerOtp(@Body request: VerifyOtpRequest): AuthSessionResponse

    @POST("auth/refresh")
    suspend fun refreshSession(@Body request: com.example.data.model.RefreshSessionRequest): AuthSessionResponse

    @POST("auth/farmer/register-request")
    suspend fun submitRegistrationRequest(@Body request: FarmerRegistrationRequest): Map<String, Any>

    @POST("auth/staff/login")
    suspend fun loginStaff(@Body request: StaffLoginRequest): AuthSessionResponse

    @POST("auth/staff/change-password")
    suspend fun changeStaffPassword(@Body request: com.example.data.model.ChangeStaffPasswordRequest): AuthSessionResponse

    @POST("auth/staff/request-password-reset")
    suspend fun requestAdminPasswordReset(@Body request: com.example.data.model.RequestPasswordResetBody): com.example.data.model.SimpleMessageResponse

    @GET("auth/me")
    suspend fun getSessionMe(): AuthSessionResponse

    @POST("auth/logout")
    suspend fun logout(
        @retrofit2.http.Header("Authorization") bearerToken: String,
        @Body body: com.example.data.model.LogoutRequest = com.example.data.model.LogoutRequest(),
    ): com.example.data.model.SimpleMessageResponse

    // Farmer endpoints (strictly scoped by server JWT farmer_id)
    @GET("farmer/dashboard")
    suspend fun getFarmerDashboard(): FarmerDashboardResponse

    @GET("farmer/bills")
    suspend fun getFarmerBills(@Query("status") status: String? = null): ItemsResponse<Bill>

    @GET("farmer/ledger")
    suspend fun getFarmerLedger(): ItemsResponse<LedgerEntry>

    @GET("farmer/payments")
    suspend fun getFarmerPayments(): ItemsResponse<Payment>

    @GET("farmer/field-visits")
    suspend fun getFarmerFieldVisits(): ItemsResponse<FieldVisitRequest>

    @POST("farmer/field-visits")
    suspend fun createFieldVisit(@Body request: CreateFieldVisitRequest): FieldVisitRequest

    @GET("farmer/notifications")
    suspend fun getFarmerNotifications(): ItemsResponse<AppNotification>

    // Admin / Staff endpoints (strictly role-checked on server)
    @GET("admin/farmers")
    suspend fun getFarmers(@Query("q") query: String? = null): ItemsResponse<Farmer>

    @POST("admin/farmers")
    suspend fun createFarmer(@Body request: CreateFarmerRequest): Farmer

    @PATCH("admin/farmers/{id}/status")
    suspend fun setFarmerActive(@Path("id") id: String, @Body body: Map<String, Boolean>): Farmer

    @GET("admin/farmers/{id}/ledger")
    suspend fun getAdminFarmerLedger(@Path("id") id: String): ItemsResponse<LedgerEntry>

    @GET("admin/products")
    suspend fun getProducts(): ItemsResponse<Product>

    @POST("admin/products")
    suspend fun createProduct(@Body request: CreateProductRequest): Product

    @POST("admin/bills")
    suspend fun createBill(@Body request: CreateBillRequest): Map<String, String>

    @POST("admin/payments")
    suspend fun recordPayment(@Body request: RecordPaymentRequest): Payment

    @GET("admin/field-visits")
    suspend fun getAdminFieldVisits(): ItemsResponse<FieldVisitRequest>

    @PATCH("admin/field-visits/{id}")
    suspend fun updateFieldVisit(@Path("id") id: String, @Body request: UpdateVisitRequest): FieldVisitRequest

    @GET("admin/staff")
    suspend fun getStaffUsers(): ItemsResponse<StaffUser>

    @POST("admin/staff")
    suspend fun createStaffUser(@Body request: CreateStaffRequest): StaffUser

    // Phase 2: Farmer Statement & WhatsApp Consent
    @GET("farmer/statement")
    suspend fun getFarmerStatement(): com.example.data.model.FarmerStatementResponse

    @PATCH("farmer/profile")
    suspend fun updateFarmerProfile(@Body request: com.example.data.model.FarmerSelfProfileUpdateRequest): Farmer

    @PATCH("farmer/whatsapp-consent")
    suspend fun updateOwnWhatsAppConsent(@Body request: com.example.data.model.UpdateWhatsAppConsentRequest): Farmer

    // Phase 2: Admin WhatsApp Communication Center
    @PATCH("admin/farmers/{id}/whatsapp-consent")
    suspend fun adminUpdateWhatsAppConsent(
        @Path("id") farmerId: String,
        @Body request: com.example.data.model.UpdateWhatsAppConsentRequest,
    ): Farmer

    @GET("admin/whatsapp/messages")
    suspend fun getWhatsAppMessages(
        @Query("type") type: String = "all",
        @Query("status") status: String = "all",
        @Query("q") q: String = "",
    ): ItemsResponse<com.example.data.model.WhatsAppMessageLog>

    @GET("admin/whatsapp/overview")
    suspend fun getWhatsAppOverview(): com.example.data.model.WhatsAppOverviewResponse

    @GET("admin/whatsapp/templates")
    suspend fun getWhatsAppTemplates(): com.example.data.model.WhatsAppTemplatesResponse

    @PUT("admin/whatsapp/templates/{templateKey}")
    suspend fun updateWhatsAppTemplate(
        @Path("templateKey") templateKey: String,
        @Body request: com.example.data.model.UpdateWhatsAppTemplateRequest,
    ): com.example.data.model.UpdateWhatsAppTemplateResponse

    @GET("admin/whatsapp/reminder-settings")
    suspend fun getReminderSettings(): com.example.data.model.ReminderSettings

    @retrofit2.http.PUT("admin/whatsapp/reminder-settings")
    suspend fun saveReminderSettings(@Body request: com.example.data.model.ReminderSettings): com.example.data.model.ReminderSettings

    @POST("admin/whatsapp/send-bill")
    suspend fun sendBillOnWhatsApp(@Body request: com.example.data.model.SendWhatsAppBillRequest): com.example.data.model.WhatsAppMessageLog

    @POST("admin/whatsapp/send-payment")
    suspend fun sendPaymentReceiptOnWhatsApp(@Body request: com.example.data.model.SendWhatsAppPaymentRequest): com.example.data.model.WhatsAppMessageLog

    @POST("admin/whatsapp/send-statement")
    suspend fun sendStatementOnWhatsApp(@Body request: com.example.data.model.SendWhatsAppStatementRequest): com.example.data.model.WhatsAppMessageLog

    @POST("admin/whatsapp/send-reminder")
    suspend fun sendReminderOnWhatsApp(@Body request: com.example.data.model.SendWhatsAppReminderRequest): com.example.data.model.WhatsAppMessageLog

    @POST("admin/whatsapp/send-manual")
    suspend fun sendManualWhatsApp(@Body request: com.example.data.model.SendWhatsAppManualRequest): com.example.data.model.WhatsAppMessageLog

    @POST("admin/whatsapp/send-bulk")
    suspend fun sendBulkWhatsApp(@Body request: com.example.data.model.SendWhatsAppBulkRequest): com.example.data.model.SendWhatsAppBulkResponse

    @POST("admin/whatsapp/retry/{id}")
    suspend fun retryWhatsAppMessage(@Path("id") messageId: String): com.example.data.model.WhatsAppMessageLog

    // Phase 3: Credit Management, Overdue, Collector Dashboard & Reports
    @PATCH("admin/farmers/{id}/credit")
    suspend fun updateFarmerCredit(
        @Path("id") farmerId: String,
        @Body request: com.example.data.model.UpdateFarmerCreditRequest,
    ): Farmer

    @GET("admin/credit-overrides")
    suspend fun getCreditOverrides(): ItemsResponse<com.example.data.model.CreditOverrideRequest>

    @POST("admin/credit-overrides")
    suspend fun createCreditOverride(@Body request: com.example.data.model.CreateCreditOverrideRequest): com.example.data.model.CreditOverrideRequest

    @PATCH("admin/credit-overrides/{id}")
    suspend fun reviewCreditOverride(@Path("id") id: String, @Body body: Map<String, String>): com.example.data.model.CreditOverrideRequest

    @GET("admin/overdue-bills")
    suspend fun getOverdueBills(): ItemsResponse<com.example.data.model.OverdueBillRow>

    @GET("collector/dashboard")
    suspend fun getCollectorDashboard(): com.example.data.model.CollectorDashboardResponse

    @GET("admin/reports/business")
    suspend fun getBusinessReport(@Query("from") from: String? = null, @Query("to") to: String? = null): com.example.data.model.BusinessReportResponse

    @GET("admin/reports/profit")
    suspend fun getProfitReport(): com.example.data.model.ProfitReportResponse

    @GET("admin/reports/credit")
    suspend fun getCreditReport(): ItemsResponse<com.example.data.model.CreditReportRow>

    // Phase 4: Inventory, Batches, Expiry, Purchases, Suppliers & Stock Reports
    @POST("admin/bills/{id}/cancel")
    suspend fun cancelBill(@Path("id") billId: String, @Body body: Map<String, String>): Map<String, String>

    @GET("inventory/dashboard")
    suspend fun getInventoryDashboard(): com.example.data.model.InventoryDashboard

    @PATCH("inventory/settings")
    suspend fun updateInventorySettings(@Body body: Map<String, Boolean>): Map<String, Boolean>

    @GET("inventory/products")
    suspend fun getInventoryProducts(
        @Query("q") query: String? = null,
        @Query("status") status: String? = null,
        @Query("category") category: String? = null,
        @Query("supplier_id") supplierId: String? = null,
    ): ItemsResponse<Product>

    @PATCH("inventory/products/{id}")
    suspend fun updateInventoryProduct(
        @Path("id") productId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): Product

    @GET("inventory/batches")
    suspend fun getProductBatches(
        @Query("product_id") productId: String? = null,
        @Query("expiry_status") expiryStatus: String? = null,
    ): ItemsResponse<com.example.data.model.ProductBatch>

    @PATCH("inventory/batches/{id}/recall")
    suspend fun setBatchRecall(
        @Path("id") batchId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any>,
    ): com.example.data.model.ProductBatch

    @GET("inventory/movements")
    suspend fun getStockMovements(@Query("product_id") productId: String? = null): ItemsResponse<com.example.data.model.StockMovement>

    @POST("inventory/adjust")
    suspend fun adjustStock(@Body request: com.example.data.model.AdjustStockRequest): Map<String, Any>

    @POST("inventory/transfer")
    suspend fun transferStock(@Body request: com.example.data.model.TransferStockRequest): Map<String, Any>

    @GET("inventory/low-stock")
    suspend fun getLowStockAlerts(): ItemsResponse<com.example.data.model.LowStockAlert>

    @GET("inventory/suppliers")
    suspend fun getSuppliers(): ItemsResponse<com.example.data.model.Supplier>

    @POST("inventory/suppliers")
    suspend fun createSupplier(@Body request: com.example.data.model.CreateSupplierRequest): com.example.data.model.Supplier

    @GET("inventory/suppliers/{id}/ledger")
    suspend fun getSupplierLedger(@Path("id") supplierId: String): com.example.data.model.SupplierLedgerResponse

    @POST("inventory/supplier-payments")
    suspend fun recordSupplierPayment(@Body request: com.example.data.model.RecordSupplierPaymentRequest): com.example.data.model.SupplierPayment

    @GET("inventory/purchases")
    suspend fun getPurchaseEntries(): ItemsResponse<com.example.data.model.PurchaseEntry>

    @POST("inventory/purchases")
    suspend fun createPurchaseEntry(@Body request: com.example.data.model.CreatePurchaseEntryRequest): com.example.data.model.PurchaseEntry

    @POST("inventory/purchases/{id}/confirm")
    suspend fun confirmPurchaseEntry(@Path("id") purchaseId: String): com.example.data.model.PurchaseEntry

    @GET("inventory/reports/{type}")
    suspend fun getStockReport(
        @Path("type") type: String,
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("product_id") productId: String? = null,
        @Query("supplier_id") supplierId: String? = null,
    ): com.example.data.model.StockReportResponse

    // Phase 5: Professional POS Billing, GST Settings, Barcode, Cash Book & Closing
    @GET("pos/settings")
    suspend fun getBusinessSettings(): com.example.data.model.BusinessSettings

    @retrofit2.http.PUT("pos/settings")
    suspend fun saveBusinessSettings(
        @Body request: com.example.data.model.BusinessSettings,
    ): com.example.data.model.BusinessSettings

    @GET("pos/barcode/{code}")
    suspend fun lookupBarcode(
        @Path("code") barcode: String,
    ): com.example.data.model.BarcodeLookupResponse

    @POST("pos/bills")
    suspend fun createPosBill(
        @Body request: com.example.data.model.PosBillRequest,
    ): com.example.data.model.PosBillReceipt

    @GET("accounting/cash-book")
    suspend fun getCashBookSummary(
        @Query("date") date: String,
    ): com.example.data.model.DailyAccountingSummary

    @POST("accounting/cash-book")
    suspend fun recordCashBookEntry(
        @Body request: com.example.data.model.CreateCashBookEntryRequest,
    ): com.example.data.model.CashBookEntry

    @GET("accounting/closing")
    suspend fun getShopClosingSummary(
        @Query("date") date: String,
    ): com.example.data.model.DailyAccountingSummary

    @POST("accounting/closing")
    suspend fun closeDay(
        @Body request: com.example.data.model.CloseDayRequest,
    ): com.example.data.model.DailyShopClosing

    @POST("accounting/closing/{date}/reopen")
    suspend fun reopenDay(
        @Path("date") date: String,
        @Body body: Map<String, String>,
    ): com.example.data.model.DailyShopClosing

    @GET("accounting/reports/{type}")
    suspend fun getAccountingReport(
        @Path("type") type: String,
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("q") query: String? = null,
    ): com.example.data.model.AccountingReportResponse

    // Phase 6: Sri Kumaran Farmer Rewards, Referrals, Smart Offers & Notifications
    @GET("farmer/rewards")
    suspend fun getFarmerRewards(): com.example.data.model.FarmerRewardsResponse

    @POST("farmer/rewards/redeem")
    suspend fun redeemReward(
        @Body request: com.example.data.model.RedeemRewardRequest,
    ): com.example.data.model.RewardRedemption

    @POST("farmer/referrals")
    suspend fun inviteReferral(
        @Body request: com.example.data.model.CreateReferralRequest,
    ): com.example.data.model.FarmerReferral

    @POST("farmer/notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: String): Map<String, Boolean>

    @GET("loyalty/dashboard")
    suspend fun getAdminLoyaltyDashboard(): com.example.data.model.AdminLoyaltyDashboard

    @retrofit2.http.PUT("loyalty/settings")
    suspend fun saveLoyaltySettings(
        @Body request: com.example.data.model.LoyaltySettings,
    ): com.example.data.model.LoyaltySettings

    @POST("loyalty/rewards")
    suspend fun createRewardCatalogItem(
        @Body request: com.example.data.model.CreateRewardRequest,
    ): com.example.data.model.RewardCatalogItem

    @POST("loyalty/adjust")
    suspend fun adjustLoyaltyPoints(
        @Body request: com.example.data.model.AdjustLoyaltyPointsRequest,
    ): Map<String, Any>

    @PATCH("loyalty/farmers/{id}/membership")
    suspend fun updateFarmerMembership(
        @Path("id") farmerId: String,
        @Body body: Map<String, String>,
    ): Farmer

    @PATCH("loyalty/referrals/{id}")
    suspend fun reviewReferral(
        @Path("id") referralId: String,
        @Body body: Map<String, String>,
    ): com.example.data.model.FarmerReferral

    @POST("loyalty/offers")
    suspend fun createOffer(
        @Body request: com.example.data.model.CreateOfferRequest,
    ): com.example.data.model.FarmerOffer

    @PATCH("loyalty/offers/{id}")
    suspend fun setOfferActive(
        @Path("id") offerId: String,
        @Body body: Map<String, Boolean>,
    ): com.example.data.model.FarmerOffer

    // Phase 8: Master Admin Control, Multi-Branch, Staff RBAC, Audit Logs, Backups & Settings
    @GET("master/dashboard")
    suspend fun getMasterDashboard(
        @Query("range") range: String = "last_30_days",
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("branch_id") branchId: String? = null,
    ): com.example.data.model.MasterDashboardResponse

    @PATCH("admin/farmers/{id}/profile")
    suspend fun updateFarmerProfile(
        @Path("id") farmerId: String,
        @Body request: com.example.data.model.UpdateFarmerProfileRequest,
    ): Farmer

    @GET("master/staff")
    suspend fun getMasterStaff(): ItemsResponse<StaffUser>

    @POST("master/staff")
    suspend fun createMasterStaff(
        @Body request: com.example.data.model.MasterCreateStaffRequest,
    ): StaffUser

    @PATCH("master/staff/{id}")
    suspend fun updateMasterStaff(
        @Path("id") staffId: String,
        @Body request: com.example.data.model.UpdateStaffRequest,
    ): StaffUser

    @GET("master/staff/performance")
    suspend fun getStaffPerformance(
        @Query("range") range: String = "last_30_days",
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("branch_id") branchId: String? = null,
    ): com.example.data.model.StaffPerformanceResponse

    @GET("master/branches")
    suspend fun getBranches(): ItemsResponse<com.example.data.model.ShopBranch>

    @POST("master/branches")
    suspend fun createBranch(
        @Body request: com.example.data.model.CreateBranchRequest,
    ): com.example.data.model.ShopBranch

    @PATCH("master/branches/{id}")
    suspend fun updateBranch(
        @Path("id") branchId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): com.example.data.model.ShopBranch

    @GET("master/reports/{type}")
    suspend fun getConsolidatedReport(
        @Path("type") type: String,
        @Query("range") range: String = "last_30_days",
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("branch_id") branchId: String? = null,
    ): com.example.data.model.ConsolidatedReportResponse

    @GET("master/audit-logs")
    suspend fun getAuditLogs(
        @Query("page") page: Int = 1,
        @Query("action") action: String? = null,
    ): com.example.data.model.AuditLogPageResponse

    @GET("master/backups/history")
    suspend fun getBackupHistory(): com.example.data.model.BackupHistoryResponse

    @POST("master/backups/export")
    suspend fun exportBackup(
        @Body request: com.example.data.model.BackupExportRequest,
    ): com.example.data.model.BackupExportResponse

    @GET("master/settings")
    suspend fun getMasterSettings(): com.example.data.model.MasterAdminSettings

    @retrofit2.http.PUT("master/settings")
    suspend fun saveMasterSettings(
        @Body request: com.example.data.model.MasterAdminSettings,
    ): com.example.data.model.MasterAdminSettings

    // Phase 9: Farmer Digital Passbook, QR Farmer ID, Bill QR Verification, Certificates & WhatsApp Support
    @GET("farmer/passbook")
    suspend fun getFarmerPassbook(
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("mode") mode: String = "all",
        @Query("sort") sort: String = "asc",
    ): com.example.data.model.FarmerPassbookResponse

    @GET("farmer/qr-id")
    suspend fun getFarmerQrId(): com.example.data.model.FarmerQrIdResponse

    @POST("farmer/qr-id/regenerate")
    suspend fun regenerateFarmerQrId(): com.example.data.model.FarmerQrIdResponse

    @POST("staff/qr/scan-farmer")
    suspend fun scanFarmerQr(
        @Body request: com.example.data.model.StaffQrScanRequest,
    ): com.example.data.model.StaffQrScanResult

    @GET("farmer/bills/{id}/verify-token")
    suspend fun getFarmerBillVerifyToken(@Path("id") billId: String): com.example.data.model.BillVerifyTokenResponse

    @GET("admin/bills/{id}/verify-token")
    suspend fun getAdminBillVerifyToken(@Path("id") billId: String): com.example.data.model.BillVerifyTokenResponse

    @GET("public/verify-bill/{code}")
    suspend fun verifyBillPublic(@Path("code") code: String): com.example.data.model.PublicBillVerificationResponse

    @GET("farmer/certificates")
    suspend fun getFarmerCertificates(): com.example.data.model.FarmerCertificatesResponse

    @POST("farmer/certificates")
    suspend fun requestAccountCertificate(
        @Body request: com.example.data.model.RequestCertificateBody,
    ): com.example.data.model.AccountCertificate

    @GET("farmer/support-config")
    suspend fun getFarmerSupportConfig(): com.example.data.model.SupportConfigResponse

    @GET("admin/phase9/overview")
    suspend fun getAdminPhase9Overview(): com.example.data.model.AdminPhase9Overview

    @POST("admin/farmers/{id}/qr/revoke")
    suspend fun adminRevokeFarmerQr(
        @Path("id") farmerId: String,
        @Body body: Map<String, String>,
    ): Map<String, Boolean>

    @POST("admin/farmers/{id}/qr/regenerate")
    suspend fun adminRegenerateFarmerQr(
        @Path("id") farmerId: String,
    ): Map<String, @JvmSuppressWildcards Any>

    @PATCH("admin/certificates/{id}")
    suspend fun adminReviewCertificate(
        @Path("id") certId: String,
        @Body body: Map<String, String>,
    ): com.example.data.model.AccountCertificate

    @retrofit2.http.PUT("admin/support-settings")
    suspend fun saveSupportSettings(
        @Body request: com.example.data.model.SupportConfigResponse,
    ): com.example.data.model.SupportConfigResponse

    // Phase 11: Push Notifications, Offline Billing Sync, Payment Intents & PWA Version
    @GET("pwa/version")
    suspend fun getPwaVersion(): com.example.data.model.PwaVersionResponse

    @GET("farmer/notifications/paged")
    suspend fun getFarmerNotificationsPaged(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20,
        @Query("category") category: String = "all",
    ): com.example.data.model.PaginatedNotificationsResponse

    @POST("farmer/notifications/read-all")
    suspend fun markAllNotificationsRead(): Map<String, Boolean>

    @retrofit2.http.DELETE("farmer/notifications/{id}")
    suspend fun deleteFarmerNotification(@Path("id") id: String): Map<String, Boolean>

    @retrofit2.http.DELETE("farmer/notifications")
    suspend fun clearFarmerNotifications(): Map<String, Boolean>

    @GET("farmer/notification-prefs")
    suspend fun getNotificationPreferences(): com.example.data.model.NotificationPreferences

    @retrofit2.http.PUT("farmer/notification-prefs")
    suspend fun saveNotificationPreferences(
        @Body request: com.example.data.model.NotificationPreferences,
    ): com.example.data.model.NotificationPreferences

    @POST("push/subscribe")
    suspend fun subscribePush(@Body request: com.example.data.model.PushSubscribeRequest): Map<String, @JvmSuppressWildcards Any>

    @POST("push/unsubscribe")
    suspend fun unsubscribePush(@Body request: Map<String, String>): Map<String, Boolean>

    @GET("farmer/push/devices")
    suspend fun getFarmerPushDevices(): com.example.data.model.PushDevicesResponse

    // Admin Notification Control Panel
    @GET("admin/notifications/overview")
    suspend fun getAdminNotificationsOverview(): com.example.data.model.AdminNotificationsOverviewResponse

    @retrofit2.http.PUT("admin/notifications/categories/{key}")
    suspend fun updateNotificationCategory(
        @Path("key") key: String,
        @Body request: com.example.data.model.NotificationCategoryUpdateRequest,
    ): com.example.data.model.NotificationCategorySetting

    @retrofit2.http.PUT("admin/notifications/reminder-schedule")
    suspend fun saveReminderSchedule(
        @Body request: com.example.data.model.ReminderScheduleSettings,
    ): com.example.data.model.ReminderScheduleSettings

    @retrofit2.http.PUT("admin/notifications/branding")
    suspend fun saveNotificationBranding(
        @Body request: com.example.data.model.NotificationBrandingSettings,
    ): com.example.data.model.NotificationBrandingSettings

    @GET("admin/notifications/farmers/search")
    suspend fun searchNotificationFarmers(
        @Query("q") query: String = "",
    ): ItemsResponse<com.example.data.model.NotificationFarmerMatch>

    @POST("admin/notifications/preview")
    suspend fun previewAdminNotification(
        @Body request: com.example.data.model.NotificationPreviewRequest,
    ): com.example.data.model.NotificationPreviewResponse

    @POST("admin/notifications/campaigns")
    suspend fun sendNotificationCampaign(
        @Body request: com.example.data.model.CreateNotificationCampaignRequest,
    ): com.example.data.model.CampaignDispatchResponse

    @POST("admin/notifications/campaigns/process-scheduled")
    suspend fun processScheduledCampaigns(): com.example.data.model.ProcessScheduledResponse

    @POST("admin/notifications/credit-reminders/run")
    suspend fun runCreditReminders(): com.example.data.model.RunCreditRemindersResponse

    @POST("admin/notifications/order-ready")
    suspend fun sendOrderReadyNotification(
        @Body request: com.example.data.model.OrderReadyNotifyRequest,
    ): Map<String, @JvmSuppressWildcards Any>

    @GET("admin/notifications/logs")
    suspend fun getNotificationDeliveryLogs(
        @Query("status") status: String = "all",
        @Query("limit") limit: Int = 80,
    ): ItemsResponse<com.example.data.model.NotificationDeliveryLog>

    @POST("admin/notifications/logs/{id}/retry")
    suspend fun retryNotificationDelivery(
        @Path("id") id: String,
    ): com.example.data.model.RetryDeliveryResponse

    @GET("farmer/payment-intents")
    suspend fun getFarmerPaymentIntents(): ItemsResponse<com.example.data.model.FarmerPaymentIntent>

    @POST("farmer/payment-intents")
    suspend fun createFarmerPaymentIntent(
        @Body request: com.example.data.model.CreatePaymentIntentRequest,
    ): com.example.data.model.FarmerPaymentIntent

    @GET("staff/offline-catalog")
    suspend fun getOfflineCatalog(): com.example.data.model.OfflineCatalogResponse

    @POST("staff/offline-bills/sync")
    suspend fun syncOfflineBills(
        @Body request: com.example.data.model.OfflineSyncRequest,
    ): com.example.data.model.OfflineSyncResponse

    @GET("admin/credit-collection/dashboard")
    suspend fun getCreditCollectionDashboard(
        @Query("q") q: String = "",
    ): com.example.data.model.CreditCollectionDashboardResponse

    @PUT("admin/credit-collection/stages/{stageKey}")
    suspend fun updateCreditStageConfig(
        @Path("stageKey") stageKey: String,
        @Body request: com.example.data.model.UpdateCreditStageRequest,
    ): com.example.data.model.UpdateCreditStageResponse

    @PUT("admin/credit-collection/quiet-hours")
    suspend fun updateCreditQuietHours(
        @Body request: com.example.data.model.CreditReminderSettings,
    ): com.example.data.model.UpdateQuietHoursResponse

    @PATCH("admin/credit-collection/farmers/{id}/pause")
    suspend fun toggleFarmerRemindersPaused(
        @Path("id") farmerId: String,
        @Body request: com.example.data.model.PauseFarmerRemindersRequest,
    ): Map<String, @JvmSuppressWildcards Any>

    @POST("admin/credit-collection/run-scheduler")
    suspend fun runCreditReminderScheduler(
        @Body request: com.example.data.model.RunCreditSchedulerRequest,
    ): com.example.data.model.RunCreditSchedulerResponse

    @POST("admin/credit-collection/schedules/{id}/retry")
    suspend fun retryCreditReminderSchedule(
        @Path("id") scheduleId: String,
    ): com.example.data.model.RetryCreditScheduleResponse

    // Phase 5: Farmer Digital Passbook, Bill-Wise Details, Verification & Admin Control
    @GET("farmer/bills/{id}/detail")
    suspend fun getFarmerBillDetail(
        @Path("id") billId: String,
    ): com.example.data.model.PassbookBillDetailResponse

    @POST("farmer/correction-requests")
    suspend fun createFarmerCorrectionRequest(
        @Body request: com.example.data.model.CreateCorrectionRequestBody,
    ): com.example.data.model.CorrectionRequestSingleResponse

    @GET("admin/passbook/{farmerId}")
    suspend fun getAdminFarmerPassbook(
        @Path("farmerId") farmerId: String,
        @Query("mode") mode: String = "all",
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("sort") sort: String = "asc",
    ): com.example.data.model.FarmerPassbookResponse

    @POST("admin/passbook/{farmerId}/adjust")
    suspend fun recordAdminLedgerAdjustment(
        @Path("farmerId") farmerId: String,
        @Body request: com.example.data.model.AdminPassbookAdjustmentRequest,
    ): com.example.data.model.AdminPassbookAdjustmentResponse

    @POST("admin/ledger/reverse")
    suspend fun reverseLedgerEntry(
        @Body request: com.example.data.model.ReverseLedgerEntryRequest,
    ): Map<String, @JvmSuppressWildcards Any>

    @GET("admin/correction-requests")
    suspend fun getAdminCorrectionRequests(
        @Query("status") status: String = "all",
    ): com.example.data.model.CorrectionRequestsListResponse

    @PATCH("admin/correction-requests/{id}")
    suspend fun resolveAdminCorrectionRequest(
        @Path("id") id: String,
        @Body request: com.example.data.model.ResolveCorrectionRequestBody,
    ): com.example.data.model.CorrectionRequestSingleResponse
}
