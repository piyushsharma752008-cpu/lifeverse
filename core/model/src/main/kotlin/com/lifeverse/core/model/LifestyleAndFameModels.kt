package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class PropertyInteriorStyle(
  val label: String,
  val upgradeUsdCost: Long,
  val valueMultiplier: Double,
  val rentMultiplier: Double,
  val prestigeBonus: Int,
) {
  BASIC("Standard Interior", 0L, 1.0, 1.0, 2),
  MODERN_MINIMAL("Modern Minimalist", 4_500L, 1.08, 1.10, 6),
  CLASSIC_HERITAGE("Classic Heritage", 9_500L, 1.16, 1.18, 10),
  SMART_LUXURY("Smart Home & Security", 18_000L, 1.25, 1.26, 15),
  DESIGNER_PENTHOUSE("Bespoke Designer Suite", 38_000L, 1.40, 1.38, 22),
}

@Serializable
enum class VehicleCategory(val label: String) {
  COMMUTER("City Commuter"),
  SUV("Family SUV"),
  ELECTRIC("Electric EV"),
  SPORTS("Sports Coupe"),
  LUXURY("Executive Flagship"),
  CLASSIC("Vintage Collector"),
}

@Serializable
data class VehicleRecord(
  val id: Long,
  val ownerCharId: Long,
  val countryId: String,
  val name: String,
  val category: VehicleCategory,
  val purchasePrice: Long,
  val currentValue: Long,
  val conditionPct: Int,
  val annualMaintenanceCost: Long,
  val prestigeBonus: Int,
  val purchasedYear: Int,
)

@Serializable
enum class LuxuryAssetCategory(val label: String) {
  WATCH("Fine Timepiece"),
  FINE_ART("Fine Art"),
  JEWELRY("Heirloom Jewelry"),
  COLLECTIBLE("Rare Collectible"),
  DESIGNER("Bespoke Wardrobe"),
  AVIATION_YACHT("Private Charter / Yacht"),
}

@Serializable
data class LuxuryAssetRecord(
  val id: Long,
  val ownerCharId: Long,
  val name: String,
  val category: LuxuryAssetCategory,
  val purchasePrice: Long,
  val currentValue: Long,
  val prestigeBonus: Int,
  val purchasedYear: Int,
)

@Serializable
enum class CelebrityTier(val label: String, val minFame: Int) {
  PRIVATE_CITIZEN("Private Citizen", 0),
  LOCAL_BUZZ("Local Buzz", 15),
  RISING_STAR("Rising Star", 35),
  NATIONAL_ICON("National Icon", 62),
  GLOBAL_SUPERSTAR("Global Superstar", 84),
}

@Serializable
data class BrandDealRecord(
  val id: Long,
  val brandName: String,
  val category: String,
  val annualPayout: Long,
  val yearsRemaining: Int,
  val minFameRequired: Int,
  val reputationImpact: Int,
)

@Serializable
data class FameAwardRecord(
  val id: Long,
  val year: Int,
  val title: String,
  val category: String,
  val prestigeGain: Int,
)

@Serializable
data class FameProfile(
  val fameScore: Int = 0,
  val followersCount: Long = 0L,
  val publicApproval: Int = 50,
  val controversyHeat: Int = 0,
  val verifiedHandle: String? = null,
  val activeBrandDeals: List<BrandDealRecord> = emptyList(),
  val awards: List<FameAwardRecord> = emptyList(),
  val interviewsDone: Int = 0,
  val viralPostsCount: Int = 0,
) {
  val celebrityTier: CelebrityTier
    get() = CelebrityTier.entries.lastOrNull { fameScore >= it.minFame } ?: CelebrityTier.PRIVATE_CITIZEN
}
