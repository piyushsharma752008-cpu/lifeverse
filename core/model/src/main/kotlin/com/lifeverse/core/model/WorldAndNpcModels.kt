package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
data class NpcDetail(
  val characterId: Long,
  val fullName: String,
  val gender: Gender,
  val birthYear: Int,
  val age: Int,
  val isAlive: Boolean,
  val countryId: String,
  val cityId: String,
  val occupationTitle: String,
  val annualIncome: Long,
  val netWorth: Long,
  val maritalStatus: MaritalStatus,
  val lifeGoal: String,
  val personalitySummary: String,
  val lastLifeUpdate: String,
  val temperament: String = "Balanced",
  val ambitionScore: Int = 55,
  val memoriesSummary: String = "",
  val schoolOrigin: Boolean = false,
)

@Serializable
data class DiplomacyRelation(
  val countryAId: String,
  val countryBId: String,
  val tradeOpennessScore: Int,
  val visaEaseScore: Int,
  val diplomaticStanding: Int,
  val summary: String,
)

@Serializable
enum class MacroCycle(val label: String) {
  EXPANSION("Economic Boom"),
  STEADY("Steady Growth"),
  SLOWDOWN("Cooling Growth"),
  RECESSION("Recession"),
}

@Serializable
data class BuyoutOffer(
  val businessId: Long,
  val businessName: String,
  val buyerName: String,
  val offerAmount: Long,
  val expiresYear: Int,
)
