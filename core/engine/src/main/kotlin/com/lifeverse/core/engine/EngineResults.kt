package com.lifeverse.core.engine

import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.ExamRecord
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.ProfessionDefinition
import com.lifeverse.core.model.PropertyListing

/**
 * Output of advancing the simulation clock by one or more years via [SimulationEngine.ageUp].
 */
data class AgeUpResult(
  val snapshot: GameSnapshot,
  val newEvents: List<LifeEventRecord>,
  val newNews: List<NewsItem>,
  val elapsedMs: Long,
)

/**
 * Output of resolving an interactive [com.lifeverse.core.model.PendingEventPrompt] choice.
 */
data class EventResolutionResult(
  val snapshot: GameSnapshot,
  val loggedEvent: LifeEventRecord,
  val newNews: List<NewsItem>,
)

/**
 * Output of performing a lifestyle, study, work, or civic activity.
 */
data class ActivityResult(
  val snapshot: GameSnapshot,
  val loggedEvent: LifeEventRecord,
  val feedbackMessage: String,
)

/**
 * Unified output of Stage 3 & Stage 5 player actions across education, career, business,
 * family/NPCs, banking, real estate, and international relocation.
 */
data class EngineActionResult(
  val snapshot: GameSnapshot,
  val loggedEvent: LifeEventRecord?,
  val feedbackMessage: String,
  val success: Boolean = true,
)

/**
 * Output of attempting a domestic entrance or foreign licensing exam.
 */
data class ExamAttemptResult(
  val snapshot: GameSnapshot,
  val examRecord: ExamRecord,
  val scoreAchieved: Int,
  val passed: Boolean,
  val loggedEvent: LifeEventRecord,
  val feedbackMessage: String,
)

/**
 * Career eligibility summary for a profession localized to the player's current country and city.
 */
data class ProfessionEligibility(
  val profession: ProfessionDefinition,
  val isEligible: Boolean,
  val missingRequirements: List<String>,
  val localizedAnnualSalary: Long,
)

/**
 * Higher-education or vocational program option localized to the player's current country.
 */
data class EducationProgramOption(
  val id: String,
  val stage: EducationStage,
  val title: String,
  val fieldOfStudy: String,
  val durationYears: Int,
  val annualTuitionLocal: Long,
  val requiredExamId: String?,
  val isEligible: Boolean,
  val missingReason: String?,
)

/**
 * Assessment of international relocation eligibility, visa pathway, and cost in current local currency.
 */
data class RelocationEligibility(
  val targetCountryId: String,
  val isEligible: Boolean,
  val visaPathwayLabel: String,
  val reasons: List<String>,
  val relocationCostLocal: Long,
)

/**
 * Real-estate listing localized into the player's current country and city pricing.
 */
data class LocalizedPropertyListing(
  val listing: PropertyListing,
  val localPrice: Long,
  val localMonthlyRent: Long,
  val minDownPaymentLocal: Long,
)

/**
 * Player-initiated social interactions with NPC relatives, friends, partners, colleagues, and rivals.
 */
enum class NpcInteractionType(val label: String) {
  CHAT("Catch Up"),
  DEEP_TALK("Heart-to-Heart"),
  GIFT("Send Gift"),
  FIRST_DATE("First Date"),
  DATE("Go on Date"),
  ANNIVERSARY_CELEBRATION("Anniversary"),
  PROPOSE_MARRIAGE("Propose Marriage"),
  COUPLES_THERAPY("Couples Therapy"),
  HAVE_CHILD("Have a Child"),
  ADOPT_CHILD("Adopt Child"),
  FAMILY_CELEBRATION("Family Celebration"),
  RESOLVE_DISPUTE("Resolve Dispute"),
  MEND_FENCES("Mend Fences"),
  BREAK_UP("End Relationship"),
}
