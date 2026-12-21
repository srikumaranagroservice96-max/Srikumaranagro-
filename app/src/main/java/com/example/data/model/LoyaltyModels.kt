package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class LoyaltySettings(
    val enabled: Boolean = false,
    @Json(name = "program_name") val programName: String = "Sri Kumaran Farmer Rewards",
    @Json(name = "earn_spend_unit") val earnSpendUnit: Double = 1000.0,
    @Json(name = "earn_points_per_unit") val earnPointsPerUnit: Int = 10,
    @Json(name = "max_points_per_bill") val maxPointsPerBill: Int = 500,
    @Json(name = "award_on_unpaid_credit") val awardOnUnpaidCredit: Boolean = false,
    @Json(name = "redemption_points_unit") val redemptionPointsUnit: Int = 500,
    @Json(name = "redemption_value_inr") val redemptionValueInr: Double = 50.0,
    @Json(name = "min_redeem_points") val minRedeemPoints: Int = 100,
    @Json(name = "max_discount_per_bill") val maxDiscountPerBill: Double = 500.0,
    @Json(name = "gold_threshold") val goldThreshold: Double = 25000.0,
    @Json(name = "platinum_threshold") val platinumThreshold: Double = 75000.0,
    @Json(name = "gold_bonus_percent") val goldBonusPercent: Double = 10.0,
    @Json(name = "platinum_bonus_percent") val platinumBonusPercent: Double = 20.0,
    @Json(name = "referral_enabled") val referralEnabled: Boolean = false,
    @Json(name = "referral_reward_points") val referralRewardPoints: Int = 100,
    @Json(name = "referral_min_purchase") val referralMinPurchase: Double = 1000.0,
    @Json(name = "referral_max_per_farmer") val referralMaxPerFarmer: Int = 10,
    @Json(name = "referral_start_date") val referralStartDate: String? = null,
    @Json(name = "referral_end_date") val referralEndDate: String? = null,
)

@JsonClass(generateAdapter = true)
data class LoyaltyLedgerEntry(
    val id: String = "",
    @Json(name = "farmer_id") val farmerId: String = "",
    @Json(name = "farmer_name") val farmerName: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "bill_number") val billNumber: String = "",
    @Json(name = "txn_type") val txnType: String = "earn",
    @Json(name = "points_delta") val pointsDelta: Int = 0,
    @Json(name = "balance_after") val balanceAfter: Int = 0,
    val description: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class RewardCatalogItem(
    val id: String = "",
    val title: String = "",
    @Json(name = "reward_type") val rewardType: String = "purchase_discount",
    val description: String = "",
    @Json(name = "points_required") val pointsRequired: Int = 0,
    @Json(name = "benefit_value_inr") val benefitValueInr: Double = 0.0,
    @Json(name = "is_active") val isActive: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class CreateRewardRequest(
    val title: String,
    @Json(name = "reward_type") val rewardType: String,
    val description: String,
    @Json(name = "points_required") val pointsRequired: Int,
    @Json(name = "benefit_value_inr") val benefitValueInr: Double,
)

@JsonClass(generateAdapter = true)
data class RewardRedemption(
    val id: String = "",
    @Json(name = "redemption_code") val redemptionCode: String = "",
    @Json(name = "reward_title") val rewardTitle: String = "",
    @Json(name = "points_used") val pointsUsed: Int = 0,
    @Json(name = "benefit_value_inr") val benefitValueInr: Double = 0.0,
    @Json(name = "balance_after") val balanceAfter: Int = 0,
    val status: String = "confirmed",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class FarmerReferral(
    val id: String = "",
    @Json(name = "referrer_farmer_id") val referrerFarmerId: String = "",
    @Json(name = "referrer_name") val referrerName: String = "",
    @Json(name = "referrer_code") val referrerCode: String = "",
    @Json(name = "referral_code") val referralCode: String = "",
    @Json(name = "referred_name") val referredName: String = "",
    @Json(name = "referred_mobile") val referredMobile: String = "",
    val status: String = "invited",
    @Json(name = "suspicious_flag") val suspiciousFlag: Boolean = false,
    @Json(name = "reward_points") val rewardPoints: Int = 0,
    @Json(name = "admin_notes") val adminNotes: String = "",
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class FarmerOffer(
    val id: String = "",
    @Json(name = "offer_name") val offerName: String = "",
    @Json(name = "offer_type") val offerType: String = "seasonal",
    val description: String = "",
    @Json(name = "eligible_tiers") val eligibleTiers: List<String> = emptyList(),
    @Json(name = "min_purchase_amount") val minPurchaseAmount: Double = 0.0,
    @Json(name = "discount_type") val discountType: String = "flat",
    @Json(name = "discount_value") val discountValue: Double = 0.0,
    @Json(name = "valid_from") val validFrom: String = "",
    @Json(name = "valid_to") val validTo: String? = null,
    @Json(name = "usage_limit") val usageLimit: Int = 0,
    @Json(name = "used_count") val usedCount: Int = 0,
    @Json(name = "image_url") val imageUrl: String? = null,
    @Json(name = "is_active") val isActive: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class CreateOfferRequest(
    @Json(name = "offer_name") val offerName: String,
    @Json(name = "offer_type") val offerType: String,
    val description: String,
    @Json(name = "eligible_tiers") val eligibleTiers: List<String> = emptyList(),
    @Json(name = "min_purchase_amount") val minPurchaseAmount: Double = 0.0,
    @Json(name = "discount_type") val discountType: String = "flat",
    @Json(name = "discount_value") val discountValue: Double = 0.0,
    @Json(name = "valid_to") val validTo: String? = null,
    @Json(name = "usage_limit") val usageLimit: Int = 0,
)

@JsonClass(generateAdapter = true)
data class FarmerRewardsResponse(
    val enabled: Boolean = false,
    @Json(name = "program_name") val programName: String = "Sri Kumaran Farmer Rewards",
    @Json(name = "referral_code") val referralCode: String = "",
    @Json(name = "membership_level") val membershipLevel: String = "silver",
    @Json(name = "loyalty_status") val loyaltyStatus: String = "active",
    @Json(name = "points_balance") val pointsBalance: Int = 0,
    @Json(name = "total_points_earned") val totalPointsEarned: Int = 0,
    @Json(name = "total_points_redeemed") val totalPointsRedeemed: Int = 0,
    @Json(name = "min_redeem_points") val minRedeemPoints: Int = 100,
    @Json(name = "earn_spend_unit") val earnSpendUnit: Double = 1000.0,
    @Json(name = "earn_points_per_unit") val earnPointsPerUnit: Int = 10,
    @Json(name = "referral_enabled") val referralEnabled: Boolean = false,
    @Json(name = "referral_reward_points") val referralRewardPoints: Int = 0,
    val history: List<LoyaltyLedgerEntry> = emptyList(),
    @Json(name = "available_rewards") val availableRewards: List<RewardCatalogItem> = emptyList(),
    val redemptions: List<RewardRedemption> = emptyList(),
    val referrals: List<FarmerReferral> = emptyList(),
    val offers: List<FarmerOffer> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class LoyaltyFarmerSummary(
    val id: String = "",
    @Json(name = "farmer_code") val farmerCode: String = "",
    @Json(name = "full_name") val fullName: String = "",
    @Json(name = "mobile_number") val mobileNumber: String = "",
    val village: String = "",
    @Json(name = "membership_level") val membershipLevel: String = "silver",
    @Json(name = "loyalty_status") val loyaltyStatus: String = "active",
    @Json(name = "points_balance") val pointsBalance: Int = 0,
    @Json(name = "total_points_earned") val totalPointsEarned: Int = 0,
    @Json(name = "total_points_redeemed") val totalPointsRedeemed: Int = 0,
    @Json(name = "total_purchase") val totalPurchase: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class AdminLoyaltyDashboard(
    val settings: LoyaltySettings = LoyaltySettings(),
    @Json(name = "total_loyalty_farmers") val totalLoyaltyFarmers: Int = 0,
    @Json(name = "total_points_issued") val totalPointsIssued: Int = 0,
    @Json(name = "total_points_redeemed") val totalPointsRedeemed: Int = 0,
    @Json(name = "outstanding_points") val outstandingPoints: Int = 0,
    @Json(name = "points_liability_inr") val pointsLiabilityInr: Double = 0.0,
    @Json(name = "top_farmers") val topFarmers: List<LoyaltyFarmerSummary> = emptyList(),
    val catalog: List<RewardCatalogItem> = emptyList(),
    val referrals: List<FarmerReferral> = emptyList(),
    val offers: List<FarmerOffer> = emptyList(),
    @Json(name = "offer_redemptions_count") val offerRedemptionsCount: Int = 0,
    @Json(name = "recent_ledger") val recentLedger: List<LoyaltyLedgerEntry> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class RedeemRewardRequest(
    @Json(name = "reward_id") val rewardId: String,
    @Json(name = "idempotency_key") val idempotencyKey: String,
)

@JsonClass(generateAdapter = true)
data class CreateReferralRequest(
    @Json(name = "referred_name") val referredName: String,
    @Json(name = "referred_mobile") val referredMobile: String,
)

@JsonClass(generateAdapter = true)
data class AdjustLoyaltyPointsRequest(
    @Json(name = "farmer_id") val farmerId: String,
    @Json(name = "points_delta") val pointsDelta: Int,
    val reason: String,
    @Json(name = "idempotency_key") val idempotencyKey: String,
)
