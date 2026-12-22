package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class BillDueDateItem(
    @Json(name = "bill_id") val billId: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "bill_date") val billDate: String = "",
    @Json(name = "due_date") val dueDate: String = "",
    @Json(name = "total_amount") val totalAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "balance_due") val balanceDue: Double = 0.0,
    @Json(name = "days_from_due") val daysFromDue: Int = 0,
    @Json(name = "is_overdue") val isOverdue: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class FarmerAccountSummary(
    @Json(name = "total_purchases") val totalPurchases: Double = 0.0,
    @Json(name = "total_payments") val totalPayments: Double = 0.0,
    @Json(name = "outstanding_credit") val outstandingCredit: Double = 0.0,
    @Json(name = "overdue_amount") val overdueAmount: Double = 0.0,
    @Json(name = "last_payment_date") val lastPaymentDate: String? = null,
    @Json(name = "next_due_date") val nextDueDate: String? = null,
    @Json(name = "unpaid_bills_count") val unpaidBillsCount: Int = 0,
    @Json(name = "bill_due_dates") val billDueDates: List<BillDueDateItem> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class CreditReminderSettings(
    @Json(name = "is_enabled") val isEnabled: Boolean = true,
    @Json(name = "auto_scheduler_enabled") val autoSchedulerEnabled: Boolean = true,
    @Json(name = "quiet_hours_start") val quietHoursStart: Int = 21,
    @Json(name = "quiet_hours_end") val quietHoursEnd: Int = 8,
    val timezone: String = "Asia/Kolkata",
    @Json(name = "default_due_days") val defaultDueDays: Int = 30,
    @Json(name = "max_reminders_per_week") val maxRemindersPerWeek: Int = 3,
    @Json(name = "min_hours_between_reminders") val minHoursBetweenReminders: Int = 24,
    @Json(name = "last_run_at") val lastRunAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreditStageConfig(
    @Json(name = "stage_key") val stageKey: String = "",
    @Json(name = "display_name") val displayName: String = "",
    @Json(name = "day_offset") val dayOffset: Int = 0,
    @Json(name = "is_enabled") val isEnabled: Boolean = true,
    @Json(name = "push_enabled") val pushEnabled: Boolean = true,
    val priority: String = "normal",
    @Json(name = "title_en") val titleEn: String = "",
    @Json(name = "title_ta") val titleTa: String = "",
    @Json(name = "sort_order") val sortOrder: Int = 0,
)

@JsonClass(generateAdapter = true)
data class PendingCreditBillRow(
    @Json(name = "bill_id") val billId: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val village: String = "",
    val district: String = "",
    @Json(name = "preferred_language") val preferredLanguage: String = "en",
    @Json(name = "reminders_paused") val remindersPaused: Boolean = false,
    @Json(name = "bill_date") val billDate: String = "",
    @Json(name = "due_date") val dueDate: String = "",
    @Json(name = "bill_amount") val billAmount: Double = 0.0,
    @Json(name = "amount_paid") val amountPaid: Double = 0.0,
    @Json(name = "due_amount") val dueAmount: Double = 0.0,
    @Json(name = "days_overdue") val daysOverdue: Int = 0,
    @Json(name = "aging_bucket") val agingBucket: String = "upcoming",
)

@JsonClass(generateAdapter = true)
data class CreditReminderScheduleRow(
    val id: String = "",
    @Json(name = "bill_id") val billId: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val village: String = "",
    val district: String = "",
    @Json(name = "stage_key") val stageKey: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "due_date") val dueDate: String = "",
    @Json(name = "scheduled_for_date") val scheduledForDate: String = "",
    @Json(name = "expected_due_amount") val expectedDueAmount: Double = 0.0,
    val status: String = "pending",
    @Json(name = "attempt_count") val attemptCount: Int = 0,
    @Json(name = "last_error") val lastError: String? = null,
    val language: String = "en",
    @Json(name = "executed_at") val executedAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreditExecutionLog(
    val id: String = "",
    @Json(name = "trigger_source") val triggerSource: String = "auto_cron",
    val timezone: String = "Asia/Kolkata",
    @Json(name = "run_date_ist") val runDateIst: String = "",
    @Json(name = "run_hour_ist") val runHourIst: Int = 0,
    @Json(name = "quiet_hours_skipped") val quietHoursSkipped: Boolean = false,
    @Json(name = "evaluated_count") val evaluatedCount: Int = 0,
    @Json(name = "sent_count") val sentCount: Int = 0,
    @Json(name = "skipped_count") val skippedCount: Int = 0,
    @Json(name = "cancelled_paid_count") val cancelledPaidCount: Int = 0,
    @Json(name = "failed_count") val failedCount: Int = 0,
    @Json(name = "error_message") val errorMessage: String? = null,
    @Json(name = "executed_at") val executedAt: String = "",
)

@JsonClass(generateAdapter = true)
data class CreditCollectionDashboardResponse(
    @Json(name = "today_ist") val todayIst: String = "",
    @Json(name = "total_outstanding_credit") val totalOutstandingCredit: Double = 0.0,
    @Json(name = "total_overdue_credit") val totalOverdueCredit: Double = 0.0,
    @Json(name = "farmers_with_pending_count") val farmersWithPendingCount: Int = 0,
    @Json(name = "farmers_overdue_7_count") val farmersOverdue7Count: Int = 0,
    @Json(name = "farmers_overdue_15_count") val farmersOverdue15Count: Int = 0,
    @Json(name = "farmers_overdue_30_count") val farmersOverdue30Count: Int = 0,
    @Json(name = "collection_this_month") val collectionThisMonth: Double = 0.0,
    @Json(name = "quiet_hours_active") val quietHoursActive: Boolean = false,
    val settings: CreditReminderSettings = CreditReminderSettings(),
    val stages: List<CreditStageConfig> = emptyList(),
    @Json(name = "pending_bills") val pendingBills: List<PendingCreditBillRow> = emptyList(),
    @Json(name = "recent_schedules") val recentSchedules: List<CreditReminderScheduleRow> = emptyList(),
    @Json(name = "failed_schedules") val failedSchedules: List<CreditReminderScheduleRow> = emptyList(),
    @Json(name = "execution_logs") val executionLogs: List<CreditExecutionLog> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class UpdateCreditStageRequest(
    @Json(name = "day_offset") val dayOffset: Int,
    @Json(name = "is_enabled") val isEnabled: Boolean,
    @Json(name = "push_enabled") val pushEnabled: Boolean,
    val priority: String = "normal",
)

@JsonClass(generateAdapter = true)
data class UpdateCreditStageResponse(
    val stage: CreditStageConfig = CreditStageConfig(),
)

@JsonClass(generateAdapter = true)
data class UpdateQuietHoursResponse(
    val settings: CreditReminderSettings = CreditReminderSettings(),
)

@JsonClass(generateAdapter = true)
data class PauseFarmerRemindersRequest(
    val paused: Boolean,
    val reason: String = "",
)

@JsonClass(generateAdapter = true)
data class RunCreditSchedulerRequest(
    val force: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class RunCreditSchedulerResponse(
    val skipped: Boolean = false,
    val reason: String? = null,
    @Json(name = "quiet_hours_skipped") val quietHoursSkipped: Boolean = false,
    @Json(name = "evaluated_count") val evaluatedCount: Int = 0,
    @Json(name = "sent_count") val sentCount: Int = 0,
    @Json(name = "skipped_count") val skippedCount: Int = 0,
    @Json(name = "cancelled_paid_count") val cancelledPaidCount: Int = 0,
    @Json(name = "failed_count") val failedCount: Int = 0,
    val error: String? = null,
)

@JsonClass(generateAdapter = true)
data class RetryCreditScheduleResponse(
    val success: Boolean = false,
    val status: String? = null,
    val message: String? = null,
    val schedule: CreditReminderScheduleRow? = null,
)
