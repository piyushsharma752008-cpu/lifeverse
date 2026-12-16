package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class EventCategory(val label: String) {
  LIFE_MILESTONE("Milestone"),
  CHILDHOOD("Childhood"),
  EDUCATION("Education"),
  CAREER("Career"),
  FINANCE("Finance"),
  RELATIONSHIP("Relationship"),
  HEALTH("Health"),
  POLITICAL("Politics"),
  ECONOMIC("Economy"),
  COUNTRY("National"),
  NEWS("News"),
  RANDOM("Life Event"),
}

@Serializable
enum class EventSourceType(val label: String) {
  HANDWRITTEN("Handwritten"),
  PROCEDURAL("Procedural"),
  SCHEDULED("Scheduled"),
  CHARACTER_SPECIFIC("Character"),
  COUNTRY_SPECIFIC("Country"),
  POLITICAL("Political"),
  ECONOMIC("Economic"),
  RELATIONSHIP("Relationship"),
}

@Serializable
data class EventConsequence(
  val healthDelta: Int = 0,
  val happinessDelta: Int = 0,
  val looksDelta: Int = 0,
  val reputationDelta: Int = 0,
  val karmaDelta: Int = 0,
  val stressDelta: Int = 0,
  val cashDelta: Long = 0L,
  val ambitionDelta: Int = 0,
  val intelligenceDelta: Int = 0,
  val creativityDelta: Int = 0,
  val disciplineDelta: Int = 0,
  val charismaDelta: Int = 0,
  val empathyDelta: Int = 0,
  val sociabilityDelta: Int = 0,
  val riskToleranceDelta: Int = 0,
  val patienceDelta: Int = 0,
  val politicalInfluenceDelta: Int = 0,
  val publicTrustDelta: Int = 0,
  val politicalReputationDelta: Int = 0,
  val politicalConnectionsDelta: Int = 0,
  val outcomeLog: String,
  val newsHeadline: String? = null,
)

@Serializable
data class EventChoice(
  val id: String,
  val label: String,
  val hint: String = "",
  val minIntelligence: Int = 0,
  val minCharisma: Int = 0,
  val minCash: Long = 0L,
  val consequence: EventConsequence,
)

@Serializable
data class EventCondition(
  val minAge: Int = 0,
  val maxAge: Int = 120,
  val countryIds: Set<String> = emptySet(),
  val educationStages: Set<EducationStage> = emptySet(),
  val requiresOccupation: Boolean? = null,
  val requiresPoliticalInvolvement: Boolean = false,
  val minWealth: Long? = null,
  val minHealth: Int? = null,
  val maxHealth: Int? = null,
  val minAmbition: Int? = null,
  val minIntelligence: Int? = null,
  val minCharisma: Int? = null,
  val minRiskTolerance: Int? = null,
)

@Serializable
data class EventDefinition(
  val id: String,
  val title: String,
  val description: String,
  val category: EventCategory,
  val sourceType: EventSourceType,
  val condition: EventCondition,
  val probabilityWeight: Double = 1.0,
  val priority: Int = 10,
  val isRepeatable: Boolean = false,
  val choices: List<EventChoice>,
)

data class EventEvalContext(
  val player: Character,
  val politicalProfile: PoliticalProfile,
  val currentDate: SimDate,
  val country: CountryConfig,
  val triggeredEventIds: Set<String>,
  val recentCategories: List<EventCategory>,
)

@Serializable
data class PendingEventPrompt(
  val eventId: String,
  val title: String,
  val description: String,
  val category: EventCategory,
  val sourceType: EventSourceType,
  val choices: List<EventChoice>,
)

@Serializable
data class LifeEventRecord(
  val id: Long,
  val sequenceNo: Long,
  val year: Int,
  val month: Int,
  val day: Int,
  val category: EventCategory,
  val title: String,
  val description: String,
  val choiceMade: String? = null,
  val deltaSummary: String = "",
  val isMajor: Boolean = false,
  val isPolitical: Boolean = false,
  val isNews: Boolean = false,
)

@Serializable
data class NewsItem(
  val id: Long,
  val year: Int,
  val month: Int,
  val countryId: String,
  val category: String,
  val headline: String,
  val summary: String,
  val impactTag: String,
)

@Serializable
enum class ActivityCategory(val label: String) {
  HEALTH("Health & Wellness"),
  MIND("Mind & Study"),
  SOCIAL("Social & Family"),
  CAREER("Work & Hustle"),
  CIVIC("Civic & Politics"),
  LEISURE("Leisure & Life"),
}

@Serializable
data class ActivityDefinition(
  val id: String,
  val title: String,
  val subtitle: String,
  val category: ActivityCategory,
  val minAge: Int,
  val maxAge: Int,
  val cost: Long = 0L,
)

@Serializable
data class WorldState(
  val saveSlotId: String,
  val saveVersion: Int,
  val seed: Long,
  val rngState: RngState,
  val currentDate: SimDate,
  val difficulty: Difficulty,
  val scenario: StartingScenario,
  val playerCharacterId: Long,
  val activeCountryId: String,
  val inflationIndex: Double,
  val globalGdpGrowthPct: Double,
  val nextSequenceNo: Long,
)

data class GameSnapshot(
  val world: WorldState,
  val player: Character,
  val politicalProfile: PoliticalProfile,
  val countryState: CountryRuntimeState,
  val countryConfig: CountryConfig,
  val allCountriesState: List<CountryRuntimeState> = emptyList(),
  val relationships: List<RelationshipRecord> = emptyList(),
  val educationHistory: List<EducationRecord> = emptyList(),
  val careerHistory: List<CareerRecord> = emptyList(),
  val parties: List<PoliticalParty> = emptyList(),
  val elections: List<ElectionRecord> = emptyList(),
  val electionCandidates: List<ElectionCandidate> = emptyList(),
  val officeHolders: List<GovernmentOfficeHolder> = emptyList(),
  val bills: List<LegislatureBill> = emptyList(),
  val businesses: List<BusinessRecord> = emptyList(),
  val properties: List<PropertyRecord> = emptyList(),
  val accounts: List<FinancialAccount> = emptyList(),
  val loans: List<LoanRecord> = emptyList(),
  val achievements: List<AchievementRecord> = emptyList(),
  val recentEvents: List<LifeEventRecord> = emptyList(),
  val totalEventCount: Int = 0,
  val recentNews: List<NewsItem> = emptyList(),
  val socialPosts: List<SocialPost> = emptyList(),
  val pendingEvent: PendingEventPrompt? = null,
  val triggeredEventIds: Set<String> = emptySet(),
  val lastAgeUpDurationMs: Long = 0L,
  val examRecords: List<ExamRecord> = emptyList(),
  val npcDetails: List<NpcDetail> = emptyList(),
  val diplomacyRelations: List<DiplomacyRelation> = emptyList(),
  val pendingBuyoutOffers: List<BuyoutOffer> = emptyList(),
  val activeCampaign: PoliticalCampaignState? = null,
  val governanceRules: List<GovernmentGovernanceRule> = emptyList(),
  val salaryStructures: List<SalaryStructure> = emptyList(),
  val publicCompensationRecords: List<PublicEmployeeCompensationRecord> = emptyList(),
  val payCommissionProposals: List<PublicPayCommissionProposal> = emptyList(),
  val pensionPolicies: List<PensionPolicy> = emptyList(),
  val minimumWagePolicies: List<MinimumWagePolicy> = emptyList(),
  val governmentBudgets: List<GovernmentBudget> = emptyList(),
  val budgetAllocations: List<BudgetAllocation> = emptyList(),
  val governmentRevenues: List<GovernmentRevenueRecord> = emptyList(),
  val governmentDebt: GovernmentDebtRecord? = null,
  val publicEnterprises: List<PublicEnterprise> = emptyList(),
  val enterpriseOwnerships: List<EnterpriseOwnershipRecord> = emptyList(),
  val enterpriseFinancials: List<EnterpriseFinancialRecord> = emptyList(),
  val enterpriseEmployees: List<EnterpriseEmployeeSummary> = emptyList(),
  val industrialPrograms: List<IndustrialProgram> = emptyList(),
  val industrialZones: List<IndustrialZone> = emptyList(),
  val industrialSectors: List<IndustrialSectorMetric> = emptyList(),
  val subsidyPrograms: List<SubsidyProgram> = emptyList(),
  val subsidyPayments: List<SubsidyPaymentRecord> = emptyList(),
  val ppps: List<PublicPrivatePartnership> = emptyList(),
  val privatizationRecords: List<PrivatizationRecord> = emptyList(),
  val nationalizationRecords: List<NationalizationRecord> = emptyList(),
  val economicPolicyHistory: List<EconomicPolicyHistoryEntry> = emptyList(),
  val economicIndicators: List<EconomicIndicatorSnapshot> = emptyList(),
)
