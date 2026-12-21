package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class WillStrategy(val label: String, val description: String) {
  EQUAL_SPLIT("Equal Family Split", "Divides estate evenly across surviving spouse and children."),
  DESIGNATED_HEIR("Designated Heir (75%)", "Grants primary heir 75% of estate capital and business control."),
  CHARITY_TRUST("Legacy Foundation (40% Charity)", "Endows 40% to civic charity for dynasty prestige; 60% to family."),
}

@Serializable
data class GenerationRecord(
  val generationNumber: Int,
  val characterId: Long,
  val fullName: String,
  val birthYear: Int,
  val deathYear: Int,
  val lifespan: Int,
  val countryId: String,
  val cityName: String,
  val peakOccupation: String,
  val highestPoliticalOffice: String? = null,
  val peakNetWorth: Long,
  val fameLevel: Int = 0,
  val wasIncarcerated: Boolean = false,
  val achievementsUnlocked: Int = 0,
  val legacyHighlight: String = "",
)

@Serializable
data class FamilySecretRecord(
  val id: String,
  val title: String,
  val description: String,
  val severity: Int,
  val revealedYear: Int? = null,
  val isDiscovered: Boolean = false,
  val isResolved: Boolean = false,
  val reputationRisk: Int = 8,
)

@Serializable
data class SuccessorCandidate(
  val characterId: Long,
  val fullName: String,
  val age: Int,
  val gender: Gender,
  val occupationTitle: String,
  val educationLabel: String,
  val netWorth: Long,
  val closeness: Int,
  val maritalStatus: MaritalStatus,
  val estimatedInheritanceCash: Long,
  val willInheritBusinessesCount: Int,
  val willInheritPropertiesCount: Int,
  val willInheritVehiclesCount: Int = 0,
  val willInheritLuxuryCount: Int = 0,
  val hasDisputeRisk: Boolean = false,
  val disputeNote: String = "",
  val requiresGuardianship: Boolean = false,
)

@Serializable
data class DynastyState(
  val generationNumber: Int = 1,
  val dynastyName: String = "",
  val familyReputation: Int = 50,
  val familyPrestige: Int = 10,
  val totalLegacyWealthTransferred: Long = 0L,
  val willStrategy: WillStrategy = WillStrategy.EQUAL_SPLIT,
  val designatedHeirCharId: Long? = null,
  val ancestors: List<GenerationRecord> = emptyList(),
  val familySecrets: List<FamilySecretRecord> = emptyList(),
  val inheritedBusinessIds: Set<Long> = emptySet(),
  val inheritedResponsibilities: List<String> = emptyList(),
)
