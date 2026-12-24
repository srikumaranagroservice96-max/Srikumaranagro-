package com.example.data.repository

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
import com.example.data.model.LedgerEntry
import com.example.data.model.LogoutRequest
import com.example.data.model.Payment
import com.example.data.model.Product
import com.example.data.model.RecordPaymentRequest
import com.example.data.model.RefreshSessionRequest
import com.example.data.model.SendOtpRequest
import com.example.data.model.SendOtpResponse
import com.example.data.model.StaffLoginRequest
import com.example.data.model.StaffUser
import com.example.data.model.UpdateVisitRequest
import com.example.data.model.VerifyOtpRequest
import com.example.data.network.ApiClient
import com.example.data.network.BackendConfig
import com.example.data.network.BackendHealthResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class BackendNotConfiguredException :
    IllegalStateException(
        run {
            val missing = BackendConfig.missingSettings()
            if (missing.isNotEmpty()) {
                "Missing or invalid Nhost configuration: ${missing.joinToString(", ")}. Set them in AI Studio Secrets."
            } else {
                "Nhost backend is not configured yet. Set NHOST_SUBDOMAIN and NHOST_REGION (or API_BASE_URL) in AI Studio Secrets."
            }
        },
    )

class AgroRepository {
    @Volatile
    private var accessToken: String? = null

    @Volatile
    private var refreshHandle: String? = null

    private val refreshMutex = Mutex()

    @Volatile
    var onSessionExpired: (() -> Unit)? = null

    @Volatile
    var onTokensRotated: ((accessToken: String, refreshHandle: String?) -> Unit)? = null

    private val apiClient = ApiClient { accessToken }
    private val service get() = apiClient.service

    val isBackendConfigured: Boolean get() = BackendConfig.isConfigured

    suspend fun checkBackendHealth(): BackendHealthResult = apiClient.probeBackendHealth()

    fun setSessionToken(token: String?) {
        accessToken = token
    }

    fun setSessionCredentials(token: String?, refreshHandle: String?) {
        accessToken = token
        this.refreshHandle = refreshHandle?.takeIf { it.isNotBlank() }
    }

    fun currentAccessToken(): String = accessToken.orEmpty()
    fun currentRefreshHandle(): String? = refreshHandle

    fun clearSession() {
        accessToken = null
        refreshHandle = null
    }

    private fun toIndianE164(mobile: String): String {
        val digits = mobile.filter { it.isDigit() }
        val ten = when {
            digits.length == 12 && digits.startsWith("91") -> digits.drop(2)
            digits.length == 11 && digits.startsWith("0") -> digits.drop(1)
            else -> digits
        }
        return if (ten.matches(Regex("^[6-9]\\d{9}$"))) "+91$ten" else mobile.trim()
    }

    private suspend fun tryRefreshFarmerSession(): Boolean = refreshMutex.withLock {
        val currentHandle = refreshHandle?.takeIf { it.isNotBlank() } ?: return@withLock false
        val previousToken = accessToken
        return@withLock try {
            val resp = service.refreshSession(RefreshSessionRequest(currentHandle))
            if (resp.accessToken.isBlank()) {
                false
            } else {
                val nextHandle = resp.sessionRefreshHandle?.takeIf { it.isNotBlank() } ?: currentHandle
                accessToken = resp.accessToken
                refreshHandle = nextHandle
                onTokensRotated?.invoke(resp.accessToken, nextHandle)
                true
            }
        } catch (_: Throwable) {
            // If another thread failed to refresh while the token remained unchanged, report failure.
            accessToken != previousToken && !accessToken.isNullOrBlank()
        }
    }

    private enum class AuthErrorContext {
        SEND_OTP,
        OTP_STATUS,
        VERIFY_OTP,
        REGISTER_REQUEST,
        ADMIN_LOGIN,
        PASSWORD_RESET,
        LOGOUT,
        GENERAL,
    }

    private fun extractHttpErrorMessage(http: retrofit2.HttpException): String? {
        val raw = try { http.response()?.errorBody()?.string() } catch (_: Exception) { null }
        if (raw.isNullOrBlank()) return null
        return try {
            val json = org.json.JSONObject(raw)
            json.optString("error").takeIf { it.isNotBlank() }
                ?: json.optString("message").takeIf { it.isNotBlank() }
                ?: json.optString("msg").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun isGatewayJwtError(msg: String?): Boolean {
        if (msg.isNullOrBlank()) return false
        val lower = msg.lowercase()
        return lower.contains("invalid jwt") ||
            lower.contains("missing authorization") ||
            lower.contains("no api key") ||
            lower.contains("invalid api key") ||
            lower.contains("jwt expired")
    }

    private suspend fun <T> guarded(
        allowRefreshRetry: Boolean = true,
        block: suspend () -> T,
    ): Result<T> {
        if (!BackendConfig.isConfigured) {
            return Result.failure(BackendNotConfiguredException())
        }
        return try {
            Result.success(block())
        } catch (http: retrofit2.HttpException) {
            if (http.code() == 401 && allowRefreshRetry && !refreshHandle.isNullOrBlank()) {
                if (tryRefreshFarmerSession()) {
                    return guarded(allowRefreshRetry = false, block = block)
                }
            }
            val parsed = extractHttpErrorMessage(http)
            val fallback = when (http.code()) {
                401 -> "Your session expired. Please sign in again."
                403 -> "Access denied or account is inactive."
                404 -> "Requested resource was not found."
                429 -> "Too many attempts. Please wait and try again."
                502, 503, 504 -> "Backend server is temporarily unavailable or restarting. Please try again shortly."
                else -> "Request failed (${http.code()}). Please try again."
            }
            if (http.code() == 401 && (!accessToken.isNullOrBlank() || !refreshHandle.isNullOrBlank())) {
                onSessionExpired?.invoke()
            }
            Result.failure(IllegalStateException(parsed ?: fallback))
        } catch (_: java.net.SocketTimeoutException) {
            Result.failure(IllegalStateException("Server response timed out. Please retry in a few seconds."))
        } catch (_: java.io.IOException) {
            Result.failure(IllegalStateException("Network failure. Please check your internet connection and retry."))
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    private suspend fun <T> guardedAuth(
        context: AuthErrorContext = AuthErrorContext.GENERAL,
        block: suspend () -> T,
    ): Result<T> {
        if (!BackendConfig.isConfigured) {
            return Result.failure(BackendNotConfiguredException())
        }
        return try {
            Result.success(block())
        } catch (http: retrofit2.HttpException) {
            val parsed = extractHttpErrorMessage(http)
            val message = when (http.code()) {
                401 -> {
                    if (isGatewayJwtError(parsed)) {
                        "Backend gateway rejected the request ($parsed). Verify API_BASE_URL and server authentication configuration."
                    } else {
                        when (context) {
                            AuthErrorContext.VERIFY_OTP ->
                                parsed ?: "Incorrect OTP code. Please check the 6-digit code and try again."
                            AuthErrorContext.ADMIN_LOGIN ->
                                parsed ?: "Invalid admin email or password."
                            AuthErrorContext.SEND_OTP ->
                                parsed ?: "Unable to authorize OTP request with the backend server. Check API_BASE_URL and server deployment."
                            AuthErrorContext.OTP_STATUS ->
                                parsed ?: "Unable to check OTP delivery status right now."
                            AuthErrorContext.REGISTER_REQUEST ->
                                parsed ?: "Unable to submit registration request right now. Check Nhost Functions deployment."
                            AuthErrorContext.PASSWORD_RESET ->
                                parsed ?: "Unable to request password reset right now."
                            AuthErrorContext.LOGOUT, AuthErrorContext.GENERAL ->
                                parsed ?: "Authentication request was rejected by the server (401)."
                        }
                    }
                }
                403 -> parsed ?: when (context) {
                    AuthErrorContext.SEND_OTP, AuthErrorContext.VERIFY_OTP ->
                        "This farmer account is pending approval or inactive. Please contact Sri Kumaran Agro Service."
                    else -> "Access denied or account is inactive."
                }
                404 -> parsed ?: when (context) {
                    AuthErrorContext.SEND_OTP, AuthErrorContext.VERIFY_OTP ->
                        "This mobile number is not registered. Tap New Farmer Request Approval to request access."
                    else -> "Authentication endpoint was not found. Verify NHOST_SUBDOMAIN, NHOST_REGION, and Nhost Functions deployment."
                }
                429 -> parsed ?: "Too many attempts. Please wait and try again."
                502, 503, 504 -> parsed ?: when (context) {
                    AuthErrorContext.SEND_OTP, AuthErrorContext.OTP_STATUS, AuthErrorContext.VERIFY_OTP ->
                        "OTP service is temporarily unavailable. Please try again shortly."
                    else -> "Authentication server is temporarily unavailable. Please try again shortly."
                }
                else -> parsed ?: "Request failed (${http.code()}). Please try again."
            }
            Result.failure(IllegalStateException(message))
        } catch (_: java.net.SocketTimeoutException) {
            Result.failure(IllegalStateException("Server response timed out. Please retry in a few seconds."))
        } catch (_: java.io.IOException) {
            Result.failure(IllegalStateException("Network failure. Please check your internet connection and retry."))
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    // Auth & OTP
    suspend fun sendFarmerOtp(mobile: String): Result<SendOtpResponse> = guardedAuth(AuthErrorContext.SEND_OTP) {
        service.sendFarmerOtp(SendOtpRequest(mobileNumber = mobile, phone = toIndianE164(mobile)))
    }

    suspend fun checkFarmerOtpStatus(otpId: String): Result<com.example.data.model.OtpStatusResponse> = guardedAuth(AuthErrorContext.OTP_STATUS) {
        service.getFarmerOtpStatus(otpId.trim())
    }

    suspend fun verifyFarmerOtp(mobile: String, otp: String): Result<AuthSessionResponse> = guardedAuth(AuthErrorContext.VERIFY_OTP) {
        service.verifyFarmerOtp(
            VerifyOtpRequest(
                mobileNumber = mobile,
                otp = otp,
                phone = toIndianE164(mobile),
            ),
        ).also {
            if (it.accessToken.isNotBlank()) accessToken = it.accessToken
            if (!it.sessionRefreshHandle.isNullOrBlank()) refreshHandle = it.sessionRefreshHandle
        }
    }

    suspend fun submitRegistrationRequest(req: FarmerRegistrationRequest): Result<String> = guardedAuth(AuthErrorContext.REGISTER_REQUEST) {
        val resp = service.submitRegistrationRequest(req)
        (resp["message"] as? String)?.takeIf { it.isNotBlank() }
            ?: "Registration request submitted. An admin will review and approve your account before OTP sign-in."
    }

    suspend fun loginStaff(email: String, password: String): Result<AuthSessionResponse> = guardedAuth(AuthErrorContext.ADMIN_LOGIN) {
        service.loginStaff(StaffLoginRequest(email, password)).also {
            if (it.accessToken.isNotBlank()) accessToken = it.accessToken
        }
    }

    suspend fun changeStaffPassword(currentPassword: String, newPassword: String): Result<AuthSessionResponse> = guarded {
        service.changeStaffPassword(
            com.example.data.model.ChangeStaffPasswordRequest(currentPassword, newPassword),
        ).also {
            if (it.accessToken.isNotBlank()) accessToken = it.accessToken
        }
    }

    suspend fun requestAdminPasswordReset(email: String): Result<com.example.data.model.SimpleMessageResponse> = guardedAuth(AuthErrorContext.PASSWORD_RESET) {
        service.requestAdminPasswordReset(com.example.data.model.RequestPasswordResetBody(email))
    }

    suspend fun verifySession(): Result<AuthSessionResponse> = guarded {
        service.getSessionMe()
    }

    suspend fun logoutWithCapturedToken(): Result<com.example.data.model.SimpleMessageResponse> {
        val token = accessToken
        val rh = refreshHandle
        accessToken = null
        refreshHandle = null
        if (token.isNullOrBlank() && rh.isNullOrBlank()) {
            return Result.success(com.example.data.model.SimpleMessageResponse(success = true))
        }
        return guardedAuth(AuthErrorContext.LOGOUT) {
            service.logout(
                bearerToken = if (token.isNullOrBlank()) "" else "Bearer $token",
                body = LogoutRequest(refreshHandle = rh),
            )
        }
    }

    // Farmer
    suspend fun loadFarmerDashboard(): Result<FarmerDashboardResponse> = guarded {
        service.getFarmerDashboard()
    }

    suspend fun loadFarmerBills(status: String? = null): Result<List<Bill>> = guarded {
        service.getFarmerBills(status).items
    }

    suspend fun loadFarmerLedger(): Result<List<LedgerEntry>> = guarded {
        service.getFarmerLedger().items
    }

    suspend fun loadFarmerPayments(): Result<List<Payment>> = guarded {
        service.getFarmerPayments().items
    }

    suspend fun loadFarmerVisits(): Result<List<FieldVisitRequest>> = guarded {
        service.getFarmerFieldVisits().items
    }

    suspend fun createFieldVisit(req: CreateFieldVisitRequest): Result<FieldVisitRequest> = guarded {
        service.createFieldVisit(req)
    }

    suspend fun loadFarmerNotifications(): Result<List<AppNotification>> = guarded {
        service.getFarmerNotifications().items
    }

    // Admin / Staff
    suspend fun loadFarmers(query: String? = null): Result<List<Farmer>> = guarded {
        service.getFarmers(query).items
    }

    suspend fun createFarmer(req: CreateFarmerRequest): Result<Farmer> = guarded {
        service.createFarmer(req)
    }

    suspend fun setFarmerActive(id: String, active: Boolean): Result<Farmer> = guarded {
        service.setFarmerActive(id, mapOf("is_active" to active))
    }

    suspend fun loadAdminFarmerLedger(farmerId: String): Result<List<LedgerEntry>> = guarded {
        service.getAdminFarmerLedger(farmerId).items
    }

    suspend fun loadProducts(): Result<List<Product>> = guarded {
        service.getProducts().items
    }

    suspend fun createProduct(req: CreateProductRequest): Result<Product> = guarded {
        service.createProduct(req)
    }

    suspend fun createBill(req: CreateBillRequest): Result<Map<String, String>> = guarded {
        service.createBill(req)
    }

    suspend fun recordPayment(req: RecordPaymentRequest): Result<Payment> = guarded {
        service.recordPayment(req)
    }

    suspend fun loadAdminVisits(): Result<List<FieldVisitRequest>> = guarded {
        service.getAdminFieldVisits().items
    }

    suspend fun updateFieldVisit(id: String, req: UpdateVisitRequest): Result<FieldVisitRequest> = guarded {
        service.updateFieldVisit(id, req)
    }

    suspend fun loadStaffUsers(): Result<List<StaffUser>> = guarded {
        service.getStaffUsers().items
    }

    suspend fun createStaffUser(req: CreateStaffRequest): Result<StaffUser> = guarded {
        service.createStaffUser(req)
    }

    // Phase 2: Statement & WhatsApp Communication
    suspend fun loadFarmerStatement(): Result<com.example.data.model.FarmerStatementResponse> = guarded {
        service.getFarmerStatement()
    }

    suspend fun updateFarmerProfile(request: com.example.data.model.FarmerSelfProfileUpdateRequest): Result<Farmer> = guarded {
        service.updateFarmerProfile(request)
    }

    suspend fun updateOwnWhatsAppConsent(consent: Boolean): Result<Farmer> = guarded {
        service.updateOwnWhatsAppConsent(com.example.data.model.UpdateWhatsAppConsentRequest(consent))
    }

    suspend fun adminUpdateWhatsAppConsent(farmerId: String, consent: Boolean, dueDate: String? = null): Result<Farmer> = guarded {
        service.adminUpdateWhatsAppConsent(farmerId, com.example.data.model.UpdateWhatsAppConsentRequest(consent, dueDate))
    }

    suspend fun loadWhatsAppMessages(
        type: String = "all",
        status: String = "all",
        q: String = "",
    ): Result<List<com.example.data.model.WhatsAppMessageLog>> = guarded {
        service.getWhatsAppMessages(type, status, q).items
    }

    suspend fun loadWhatsAppOverview(): Result<com.example.data.model.WhatsAppOverviewResponse> = guarded {
        service.getWhatsAppOverview()
    }

    suspend fun loadWhatsAppTemplates(): Result<List<com.example.data.model.WhatsAppTemplateConfig>> = guarded {
        service.getWhatsAppTemplates().items
    }

    suspend fun updateWhatsAppTemplate(
        templateKey: String,
        req: com.example.data.model.UpdateWhatsAppTemplateRequest,
    ): Result<com.example.data.model.WhatsAppTemplateConfig> = guarded {
        service.updateWhatsAppTemplate(templateKey, req).template
    }

    suspend fun loadReminderSettings(): Result<com.example.data.model.ReminderSettings> = guarded {
        service.getReminderSettings()
    }

    suspend fun saveReminderSettings(settings: com.example.data.model.ReminderSettings): Result<com.example.data.model.ReminderSettings> = guarded {
        service.saveReminderSettings(settings)
    }

    suspend fun sendBillOnWhatsApp(billId: String): Result<com.example.data.model.WhatsAppMessageLog> = guarded {
        service.sendBillOnWhatsApp(com.example.data.model.SendWhatsAppBillRequest(billId, attachPdf = true))
    }

    suspend fun sendPaymentReceiptOnWhatsApp(paymentId: String): Result<com.example.data.model.WhatsAppMessageLog> = guarded {
        service.sendPaymentReceiptOnWhatsApp(com.example.data.model.SendWhatsAppPaymentRequest(paymentId))
    }

    suspend fun sendStatementOnWhatsApp(
        farmerId: String,
        periodLabel: String,
        statementType: String = "monthly",
        fromDate: String? = null,
        toDate: String? = null,
    ): Result<com.example.data.model.WhatsAppMessageLog> = guarded {
        service.sendStatementOnWhatsApp(
            com.example.data.model.SendWhatsAppStatementRequest(farmerId, periodLabel, statementType, fromDate, toDate),
        )
    }

    suspend fun sendReminderOnWhatsApp(farmerId: String): Result<com.example.data.model.WhatsAppMessageLog> = guarded {
        service.sendReminderOnWhatsApp(com.example.data.model.SendWhatsAppReminderRequest(farmerId))
    }

    suspend fun sendManualWhatsApp(
        farmerId: String,
        message: String,
        templateKey: String = "manual_custom",
    ): Result<com.example.data.model.WhatsAppMessageLog> = guarded {
        service.sendManualWhatsApp(com.example.data.model.SendWhatsAppManualRequest(farmerId, message, templateKey))
    }

    suspend fun sendBulkWhatsApp(
        req: com.example.data.model.SendWhatsAppBulkRequest,
    ): Result<com.example.data.model.SendWhatsAppBulkResponse> = guarded {
        service.sendBulkWhatsApp(req)
    }

    suspend fun retryWhatsAppMessage(messageId: String): Result<com.example.data.model.WhatsAppMessageLog> = guarded {
        service.retryWhatsAppMessage(messageId)
    }

    // Phase 3: Credit Management, Overdue, Collector & BI Reports
    suspend fun updateFarmerCredit(farmerId: String, req: com.example.data.model.UpdateFarmerCreditRequest): Result<Farmer> = guarded {
        service.updateFarmerCredit(farmerId, req)
    }

    suspend fun loadCreditOverrides(): Result<List<com.example.data.model.CreditOverrideRequest>> = guarded {
        service.getCreditOverrides().items
    }

    suspend fun requestCreditOverride(req: com.example.data.model.CreateCreditOverrideRequest): Result<com.example.data.model.CreditOverrideRequest> = guarded {
        service.createCreditOverride(req)
    }

    suspend fun reviewCreditOverride(id: String, approve: Boolean): Result<com.example.data.model.CreditOverrideRequest> = guarded {
        service.reviewCreditOverride(id, mapOf("status" to if (approve) "approved" else "rejected"))
    }

    suspend fun loadOverdueBills(): Result<List<com.example.data.model.OverdueBillRow>> = guarded {
        service.getOverdueBills().items
    }

    suspend fun loadCollectorDashboard(): Result<com.example.data.model.CollectorDashboardResponse> = guarded {
        service.getCollectorDashboard()
    }

    suspend fun loadBusinessReport(from: String? = null, to: String? = null): Result<com.example.data.model.BusinessReportResponse> = guarded {
        service.getBusinessReport(from, to)
    }

    suspend fun loadProfitReport(): Result<com.example.data.model.ProfitReportResponse> = guarded {
        service.getProfitReport()
    }

    suspend fun loadCreditReport(): Result<List<com.example.data.model.CreditReportRow>> = guarded {
        service.getCreditReport().items
    }

    // Phase 4: Inventory, Batches, Purchases, Suppliers & Stock Reports
    suspend fun loadInventoryDashboard(): Result<com.example.data.model.InventoryDashboard> = guarded {
        service.getInventoryDashboard()
    }

    suspend fun setAllowNegativeStock(allow: Boolean): Result<Unit> = guarded {
        service.updateInventorySettings(mapOf("allow_negative_stock" to allow))
    }

    suspend fun loadInventoryProducts(q: String? = null, status: String? = null): Result<List<Product>> = guarded {
        service.getInventoryProducts(query = q, status = status).items
    }

    suspend fun updateInventoryProduct(productId: String, updates: Map<String, Any?>): Result<Product> = guarded {
        service.updateInventoryProduct(productId, updates)
    }

    suspend fun loadProductBatches(productId: String? = null, expiryStatus: String? = null): Result<List<com.example.data.model.ProductBatch>> = guarded {
        service.getProductBatches(productId, expiryStatus).items
    }

    suspend fun setBatchRecall(batchId: String, recalled: Boolean, reason: String): Result<com.example.data.model.ProductBatch> = guarded {
        service.setBatchRecall(batchId, mapOf("is_recalled" to recalled, "reason" to reason))
    }

    suspend fun loadStockMovements(productId: String? = null): Result<List<com.example.data.model.StockMovement>> = guarded {
        service.getStockMovements(productId).items
    }

    suspend fun adjustStock(req: com.example.data.model.AdjustStockRequest): Result<Unit> = guarded {
        service.adjustStock(req)
    }

    suspend fun transferStock(req: com.example.data.model.TransferStockRequest): Result<Unit> = guarded {
        service.transferStock(req)
    }

    suspend fun loadLowStockAlerts(): Result<List<com.example.data.model.LowStockAlert>> = guarded {
        service.getLowStockAlerts().items
    }

    suspend fun loadSuppliers(): Result<List<com.example.data.model.Supplier>> = guarded {
        service.getSuppliers().items
    }

    suspend fun createSupplier(req: com.example.data.model.CreateSupplierRequest): Result<com.example.data.model.Supplier> = guarded {
        service.createSupplier(req)
    }

    suspend fun loadSupplierLedger(supplierId: String): Result<com.example.data.model.SupplierLedgerResponse> = guarded {
        service.getSupplierLedger(supplierId)
    }

    suspend fun recordSupplierPayment(req: com.example.data.model.RecordSupplierPaymentRequest): Result<com.example.data.model.SupplierPayment> = guarded {
        service.recordSupplierPayment(req)
    }

    suspend fun loadPurchaseEntries(): Result<List<com.example.data.model.PurchaseEntry>> = guarded {
        service.getPurchaseEntries().items
    }

    suspend fun createPurchaseEntry(req: com.example.data.model.CreatePurchaseEntryRequest): Result<com.example.data.model.PurchaseEntry> = guarded {
        service.createPurchaseEntry(req)
    }

    suspend fun confirmPurchaseEntry(purchaseId: String): Result<com.example.data.model.PurchaseEntry> = guarded {
        service.confirmPurchaseEntry(purchaseId)
    }

    suspend fun loadStockReport(
        type: String,
        from: String? = null,
        to: String? = null,
        productId: String? = null,
        supplierId: String? = null,
    ): Result<com.example.data.model.StockReportResponse> = guarded {
        service.getStockReport(type, from, to, productId, supplierId)
    }

    // Phase 5: POS Billing, GST Settings, Barcode, Cash Book & Shop Closing
    suspend fun loadBusinessSettings(): Result<com.example.data.model.BusinessSettings> = guarded {
        service.getBusinessSettings()
    }

    suspend fun saveBusinessSettings(settings: com.example.data.model.BusinessSettings): Result<com.example.data.model.BusinessSettings> = guarded {
        service.saveBusinessSettings(settings)
    }

    suspend fun lookupBarcode(code: String): Result<com.example.data.model.BarcodeLookupResponse> = guarded {
        service.lookupBarcode(code.trim())
    }

    suspend fun createPosBill(req: com.example.data.model.PosBillRequest): Result<com.example.data.model.PosBillReceipt> = guarded {
        service.createPosBill(req)
    }

    suspend fun loadCashBookSummary(date: String): Result<com.example.data.model.DailyAccountingSummary> = guarded {
        service.getCashBookSummary(date)
    }

    suspend fun recordCashBookEntry(req: com.example.data.model.CreateCashBookEntryRequest): Result<com.example.data.model.CashBookEntry> = guarded {
        service.recordCashBookEntry(req)
    }

    suspend fun loadShopClosingSummary(date: String): Result<com.example.data.model.DailyAccountingSummary> = guarded {
        service.getShopClosingSummary(date)
    }

    suspend fun closeDay(req: com.example.data.model.CloseDayRequest): Result<com.example.data.model.DailyShopClosing> = guarded {
        service.closeDay(req)
    }

    suspend fun reopenDay(date: String, reason: String): Result<com.example.data.model.DailyShopClosing> = guarded {
        service.reopenDay(date, mapOf("reason" to reason))
    }

    suspend fun loadAccountingReport(
        type: String,
        from: String? = null,
        to: String? = null,
        query: String? = null,
    ): Result<com.example.data.model.AccountingReportResponse> = guarded {
        service.getAccountingReport(type, from, to, query)
    }

    // Phase 6: Sri Kumaran Farmer Rewards & CRM
    suspend fun loadFarmerRewards(): Result<com.example.data.model.FarmerRewardsResponse> = guarded {
        service.getFarmerRewards()
    }

    suspend fun redeemReward(rewardId: String, idempotencyKey: String): Result<com.example.data.model.RewardRedemption> = guarded {
        service.redeemReward(com.example.data.model.RedeemRewardRequest(rewardId, idempotencyKey))
    }

    suspend fun inviteReferral(name: String, mobile: String): Result<com.example.data.model.FarmerReferral> = guarded {
        service.inviteReferral(com.example.data.model.CreateReferralRequest(name, mobile))
    }

    suspend fun markNotificationRead(id: String): Result<Unit> = guarded {
        service.markNotificationRead(id)
    }

    suspend fun loadAdminLoyaltyDashboard(): Result<com.example.data.model.AdminLoyaltyDashboard> = guarded {
        service.getAdminLoyaltyDashboard()
    }

    suspend fun saveLoyaltySettings(settings: com.example.data.model.LoyaltySettings): Result<com.example.data.model.LoyaltySettings> = guarded {
        service.saveLoyaltySettings(settings)
    }

    suspend fun createRewardCatalogItem(req: com.example.data.model.CreateRewardRequest): Result<com.example.data.model.RewardCatalogItem> = guarded {
        service.createRewardCatalogItem(req)
    }

    suspend fun adjustLoyaltyPoints(req: com.example.data.model.AdjustLoyaltyPointsRequest): Result<Unit> = guarded {
        service.adjustLoyaltyPoints(req)
    }

    suspend fun updateFarmerMembership(farmerId: String, level: String, reason: String): Result<Farmer> = guarded {
        service.updateFarmerMembership(farmerId, mapOf("membership_level" to level, "reason" to reason))
    }

    suspend fun reviewReferral(referralId: String, status: String, notes: String): Result<com.example.data.model.FarmerReferral> = guarded {
        service.reviewReferral(referralId, mapOf("status" to status, "admin_notes" to notes))
    }

    suspend fun createOffer(req: com.example.data.model.CreateOfferRequest): Result<com.example.data.model.FarmerOffer> = guarded {
        service.createOffer(req)
    }

    suspend fun setOfferActive(offerId: String, active: Boolean): Result<com.example.data.model.FarmerOffer> = guarded {
        service.setOfferActive(offerId, mapOf("is_active" to active))
    }

    // Phase 8: Master Admin Control, Multi-Branch, Staff RBAC, Audit Logs, Backups & Settings
    suspend fun loadMasterDashboard(
        range: String = "last_30_days",
        from: String? = null,
        to: String? = null,
        branchId: String? = null,
    ): Result<com.example.data.model.MasterDashboardResponse> = guarded {
        service.getMasterDashboard(range, from, to, branchId)
    }

    suspend fun updateFarmerProfile(
        farmerId: String,
        request: com.example.data.model.UpdateFarmerProfileRequest,
    ): Result<Farmer> = guarded {
        service.updateFarmerProfile(farmerId, request)
    }

    suspend fun loadMasterStaff(): Result<List<StaffUser>> = guarded {
        service.getMasterStaff().items
    }

    suspend fun createMasterStaff(
        request: com.example.data.model.MasterCreateStaffRequest,
    ): Result<StaffUser> = guarded {
        service.createMasterStaff(request)
    }

    suspend fun updateMasterStaff(
        staffId: String,
        request: com.example.data.model.UpdateStaffRequest,
    ): Result<StaffUser> = guarded {
        service.updateMasterStaff(staffId, request)
    }

    suspend fun loadStaffPerformance(
        range: String = "last_30_days",
        from: String? = null,
        to: String? = null,
        branchId: String? = null,
    ): Result<com.example.data.model.StaffPerformanceResponse> = guarded {
        service.getStaffPerformance(range, from, to, branchId)
    }

    suspend fun loadBranches(): Result<List<com.example.data.model.ShopBranch>> = guarded {
        service.getBranches().items
    }

    suspend fun createBranch(
        request: com.example.data.model.CreateBranchRequest,
    ): Result<com.example.data.model.ShopBranch> = guarded {
        service.createBranch(request)
    }

    suspend fun toggleBranchActive(branchId: String, isActive: Boolean): Result<com.example.data.model.ShopBranch> = guarded {
        service.updateBranch(branchId, mapOf("is_active" to isActive))
    }

    suspend fun loadConsolidatedReport(
        type: String,
        range: String = "last_30_days",
        from: String? = null,
        to: String? = null,
        branchId: String? = null,
    ): Result<com.example.data.model.ConsolidatedReportResponse> = guarded {
        service.getConsolidatedReport(type, range, from, to, branchId)
    }

    suspend fun loadAuditLogs(page: Int = 1, action: String? = null): Result<com.example.data.model.AuditLogPageResponse> = guarded {
        service.getAuditLogs(page, action)
    }

    suspend fun loadBackupHistory(): Result<com.example.data.model.BackupHistoryResponse> = guarded {
        service.getBackupHistory()
    }

    suspend fun exportBackup(request: com.example.data.model.BackupExportRequest): Result<com.example.data.model.BackupExportResponse> = guarded {
        service.exportBackup(request)
    }

    suspend fun loadMasterSettings(): Result<com.example.data.model.MasterAdminSettings> = guarded {
        service.getMasterSettings()
    }

    suspend fun saveMasterSettings(settings: com.example.data.model.MasterAdminSettings): Result<com.example.data.model.MasterAdminSettings> = guarded {
        service.saveMasterSettings(settings)
    }

    // Phase 9: Digital Passbook, QR Farmer ID, Bill QR Verification, Certificates & WhatsApp Support
    suspend fun loadFarmerPassbook(
        from: String? = null,
        to: String? = null,
        mode: String = "all",
        sort: String = "asc",
    ): Result<com.example.data.model.FarmerPassbookResponse> = guarded {
        service.getFarmerPassbook(from?.ifBlank { null }, to?.ifBlank { null }, mode, sort)
    }

    suspend fun loadFarmerQrId(): Result<com.example.data.model.FarmerQrIdResponse> = guarded {
        service.getFarmerQrId()
    }

    suspend fun regenerateFarmerQrId(): Result<com.example.data.model.FarmerQrIdResponse> = guarded {
        service.regenerateFarmerQrId()
    }

    suspend fun scanFarmerQr(tokenOrCode: String): Result<com.example.data.model.StaffQrScanResult> = guarded {
        service.scanFarmerQr(com.example.data.model.StaffQrScanRequest(tokenOrCode.trim()))
    }

    suspend fun getFarmerBillVerifyToken(billId: String): Result<com.example.data.model.BillVerifyTokenResponse> = guarded {
        service.getFarmerBillVerifyToken(billId)
    }

    suspend fun getAdminBillVerifyToken(billId: String): Result<com.example.data.model.BillVerifyTokenResponse> = guarded {
        service.getAdminBillVerifyToken(billId)
    }

    suspend fun verifyBillPublic(code: String): Result<com.example.data.model.PublicBillVerificationResponse> = guarded {
        service.verifyBillPublic(code.trim().uppercase())
    }

    suspend fun loadFarmerCertificates(): Result<com.example.data.model.FarmerCertificatesResponse> = guarded {
        service.getFarmerCertificates()
    }

    suspend fun requestAccountCertificate(periodFrom: String?, asOfDate: String): Result<com.example.data.model.AccountCertificate> = guarded {
        service.requestAccountCertificate(com.example.data.model.RequestCertificateBody(periodFrom?.ifBlank { null }, asOfDate.trim()))
    }

    suspend fun loadFarmerSupportConfig(): Result<com.example.data.model.SupportConfigResponse> = guarded {
        service.getFarmerSupportConfig()
    }

    suspend fun loadAdminPhase9Overview(): Result<com.example.data.model.AdminPhase9Overview> = guarded {
        service.getAdminPhase9Overview()
    }

    suspend fun adminRevokeFarmerQr(farmerId: String, reason: String): Result<Unit> = guarded {
        service.adminRevokeFarmerQr(farmerId, mapOf("reason" to reason.ifBlank { "Revoked by Admin" }))
    }

    suspend fun adminRegenerateFarmerQr(farmerId: String): Result<Unit> = guarded {
        service.adminRegenerateFarmerQr(farmerId)
    }

    suspend fun adminReviewCertificate(certId: String, approve: Boolean, notes: String): Result<com.example.data.model.AccountCertificate> = guarded {
        service.adminReviewCertificate(certId, mapOf("status" to if (approve) "approved" else "rejected", "notes" to notes.trim()))
    }

    suspend fun saveSupportSettings(settings: com.example.data.model.SupportConfigResponse): Result<com.example.data.model.SupportConfigResponse> = guarded {
        service.saveSupportSettings(settings)
    }

    // Phase 11: Mobile Push Notifications, Payment Intents & Offline Bill Sync
    suspend fun loadPwaVersion(): Result<com.example.data.model.PwaVersionResponse> = guarded {
        service.getPwaVersion()
    }

    suspend fun loadNotificationsPaged(page: Int = 1, limit: Int = 20, category: String = "all"): Result<com.example.data.model.PaginatedNotificationsResponse> = guarded {
        service.getFarmerNotificationsPaged(page, limit, category)
    }

    suspend fun markAllNotificationsRead(): Result<Unit> = guarded {
        service.markAllNotificationsRead()
    }

    suspend fun deleteFarmerNotification(id: String): Result<Unit> = guarded {
        service.deleteFarmerNotification(id)
    }

    suspend fun clearFarmerNotifications(): Result<Unit> = guarded {
        service.clearFarmerNotifications()
    }

    suspend fun loadNotificationPreferences(): Result<com.example.data.model.NotificationPreferences> = guarded {
        service.getNotificationPreferences()
    }

    suspend fun saveNotificationPreferences(prefs: com.example.data.model.NotificationPreferences): Result<com.example.data.model.NotificationPreferences> = guarded {
        service.saveNotificationPreferences(prefs)
    }

    suspend fun registerPushDevice(req: com.example.data.model.PushSubscribeRequest): Result<Unit> = guarded {
        service.subscribePush(req)
    }

    suspend fun unregisterPushDevice(token: String): Result<Unit> = guarded {
        service.unsubscribePush(mapOf("device_token" to token, "endpoint" to token))
    }

    suspend fun loadFarmerPushDevices(): Result<com.example.data.model.PushDevicesResponse> = guarded {
        service.getFarmerPushDevices()
    }

    suspend fun loadAdminNotificationsOverview(): Result<com.example.data.model.AdminNotificationsOverviewResponse> = guarded {
        service.getAdminNotificationsOverview()
    }

    suspend fun updateNotificationCategory(key: String, isEnabled: Boolean, pushEnabled: Boolean): Result<com.example.data.model.NotificationCategorySetting> = guarded {
        service.updateNotificationCategory(key, com.example.data.model.NotificationCategoryUpdateRequest(isEnabled, pushEnabled))
    }

    suspend fun saveReminderSchedule(settings: com.example.data.model.ReminderScheduleSettings): Result<com.example.data.model.ReminderScheduleSettings> = guarded {
        service.saveReminderSchedule(settings)
    }

    suspend fun saveNotificationBranding(branding: com.example.data.model.NotificationBrandingSettings): Result<com.example.data.model.NotificationBrandingSettings> = guarded {
        service.saveNotificationBranding(branding)
    }

    suspend fun searchNotificationFarmers(query: String): Result<List<com.example.data.model.NotificationFarmerMatch>> = guarded {
        service.searchNotificationFarmers(query).items
    }

    suspend fun previewAdminNotification(req: com.example.data.model.NotificationPreviewRequest): Result<com.example.data.model.NotificationPreviewResponse> = guarded {
        service.previewAdminNotification(req)
    }

    suspend fun sendNotificationCampaign(req: com.example.data.model.CreateNotificationCampaignRequest): Result<com.example.data.model.CampaignDispatchResponse> = guarded {
        service.sendNotificationCampaign(req)
    }

    suspend fun processScheduledCampaigns(): Result<com.example.data.model.ProcessScheduledResponse> = guarded {
        service.processScheduledCampaigns()
    }

    suspend fun runCreditReminders(): Result<com.example.data.model.RunCreditRemindersResponse> = guarded {
        service.runCreditReminders()
    }

    suspend fun sendOrderReadyNotification(farmerId: String, billId: String, billNumber: String): Result<Unit> = guarded {
        service.sendOrderReadyNotification(com.example.data.model.OrderReadyNotifyRequest(farmerId, billId, billNumber))
    }

    suspend fun loadNotificationDeliveryLogs(status: String = "all"): Result<List<com.example.data.model.NotificationDeliveryLog>> = guarded {
        service.getNotificationDeliveryLogs(status).items
    }

    suspend fun retryNotificationDelivery(logId: String): Result<com.example.data.model.RetryDeliveryResponse> = guarded {
        service.retryNotificationDelivery(logId)
    }

    suspend fun loadFarmerPaymentIntents(): Result<List<com.example.data.model.FarmerPaymentIntent>> = guarded {
        service.getFarmerPaymentIntents().items
    }

    suspend fun createFarmerPaymentIntent(req: com.example.data.model.CreatePaymentIntentRequest): Result<com.example.data.model.FarmerPaymentIntent> = guarded {
        service.createFarmerPaymentIntent(req)
    }

    suspend fun loadOfflineCatalog(): Result<com.example.data.model.OfflineCatalogResponse> = guarded {
        service.getOfflineCatalog()
    }

    suspend fun syncOfflineBills(drafts: List<com.example.data.model.OfflineBillDraft>): Result<com.example.data.model.OfflineSyncResponse> = guarded {
        service.syncOfflineBills(com.example.data.model.OfflineSyncRequest(drafts))
    }

    suspend fun loadCreditCollectionDashboard(q: String = ""): Result<com.example.data.model.CreditCollectionDashboardResponse> = guarded {
        service.getCreditCollectionDashboard(q)
    }

    suspend fun updateCreditStageConfig(stageKey: String, req: com.example.data.model.UpdateCreditStageRequest): Result<com.example.data.model.CreditStageConfig> = guarded {
        service.updateCreditStageConfig(stageKey, req).stage
    }

    suspend fun saveCreditQuietHours(settings: com.example.data.model.CreditReminderSettings): Result<com.example.data.model.CreditReminderSettings> = guarded {
        service.updateCreditQuietHours(settings).settings
    }

    suspend fun toggleFarmerRemindersPaused(farmerId: String, paused: Boolean, reason: String): Result<Unit> = guarded {
        service.toggleFarmerRemindersPaused(farmerId, com.example.data.model.PauseFarmerRemindersRequest(paused, reason))
        Unit
    }

    suspend fun runCreditReminderScheduler(force: Boolean): Result<com.example.data.model.RunCreditSchedulerResponse> = guarded {
        service.runCreditReminderScheduler(com.example.data.model.RunCreditSchedulerRequest(force))
    }

    suspend fun retryCreditReminderSchedule(scheduleId: String): Result<com.example.data.model.RetryCreditScheduleResponse> = guarded {
        service.retryCreditReminderSchedule(scheduleId)
    }

    // Phase 5: Digital Passbook, Bill Details, Corrections & Admin Control
    suspend fun loadFarmerBillDetail(billId: String): Result<com.example.data.model.PassbookBillDetailResponse> = guarded {
        service.getFarmerBillDetail(billId)
    }

    suspend fun submitCorrectionRequest(req: com.example.data.model.CreateCorrectionRequestBody): Result<com.example.data.model.AccountCorrectionRequest> = guarded {
        service.createFarmerCorrectionRequest(req).request
    }

    suspend fun loadAdminFarmerPassbook(
        farmerId: String,
        mode: String = "all",
        from: String? = null,
        to: String? = null,
        sort: String = "asc",
    ): Result<com.example.data.model.FarmerPassbookResponse> = guarded {
        service.getAdminFarmerPassbook(farmerId, mode, from?.ifBlank { null }, to?.ifBlank { null }, sort)
    }

    suspend fun recordAdminLedgerAdjustment(
        farmerId: String,
        req: com.example.data.model.AdminPassbookAdjustmentRequest,
    ): Result<com.example.data.model.AdminPassbookAdjustmentResult> = guarded {
        service.recordAdminLedgerAdjustment(farmerId, req).adjustment
    }

    suspend fun reverseLedgerEntry(entryId: String, reason: String): Result<Unit> = guarded {
        service.reverseLedgerEntry(com.example.data.model.ReverseLedgerEntryRequest(entryId, reason))
        Unit
    }

    suspend fun loadAdminCorrectionRequests(status: String = "all"): Result<List<com.example.data.model.AccountCorrectionRequest>> = guarded {
        service.getAdminCorrectionRequests(status).items
    }

    suspend fun resolveAdminCorrectionRequest(
        id: String,
        status: String,
        adminNotes: String,
    ): Result<com.example.data.model.AccountCorrectionRequest> = guarded {
        service.resolveAdminCorrectionRequest(id, com.example.data.model.ResolveCorrectionRequestBody(status, adminNotes)).request
    }
}
