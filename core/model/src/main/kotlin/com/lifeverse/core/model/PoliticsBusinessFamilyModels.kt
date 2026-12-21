package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
data class PoliticalProfile(
  val characterId: Long,
  val politicalInfluence: Int = 5,
  val publicTrust: Int = 50,
  val politicalReputation: Int = 50,
  val partyId: String? = null,
  val partyLoyalty: Int = 0,
  val publicApproval: Int = 50,
  val politicalConnections: Int = 5,
  val politicalExperience: Int = 0,
  val campaignExperience: Int = 0,
  val currentOfficeId: String? = null,
  val currentOfficeTitle: String? = null,
  val officeStartYear: Int? = null,
  val officeTermEndYear: Int? = null,
  val isPartyLeader: Boolean = false,
  val ideologyEconomic: Int = 50,
  val ideologySocial: Int = 50,
) {
  val isActiveInPolitics: Boolean
    get() = partyId != null || politicalExperience > 0 || currentOfficeId != null
}

@Serializable
data class PoliticalParty(
  val id: String,
  val countryId: String,
  val name: String,
  val shortCode: String,
  val foundedYear: Int,
  val ideologyEconomic: Int,
  val ideologySocial: Int,
  val leaderCharId: Long? = null,
  val leaderName: String,
  val popularityPct: Double,
  val treasury: Long,
  val seatsNational: Int,
  val seatsRegional: Int,
  val isRuling: Boolean,
  val coalitionId: String? = null,
  val factionsSummary: String,
)

@Serializable
enum class RelationshipType(val label: String) {
  PARENT("Parent"),
  SIBLING("Sibling"),
  FRIEND("Friend"),
  PARTNER("Partner"),
  SPOUSE("Spouse"),
  CHILD("Child"),
  COLLEAGUE("Colleague"),
  RIVAL("Rival"),
  EXTENDED("Extended Family"),
}

@Serializable
data class RelationshipRecord(
  val id: Long,
  val sourceCharId: Long,
  val targetCharId: Long,
  val targetName: String,
  val targetAge: Int,
  val targetOccupation: String,
  val relationType: RelationshipType,
  val closeness: Int,
  val trust: Int,
  val romance: Int,
  val drama: Int,
  val startedYear: Int,
  val isActive: Boolean,
  val targetAlive: Boolean,
)

@Serializable
data class EducationRecord(
  val id: Long,
  val characterId: Long,
  val stage: EducationStage,
  val institutionName: String,
  val fieldOfStudy: String,
  val startYear: Int,
  val endYear: Int?,
  val gpa: Double,
  val scholarshipPct: Int,
  val completed: Boolean,
)

@Serializable
data class CareerRecord(
  val id: Long,
  val characterId: Long,
  val professionId: String,
  val title: String,
  val employerName: String,
  val sector: String,
  val startYear: Int,
  val endYear: Int?,
  val annualSalary: Long,
  val isFreelance: Boolean,
  val isCurrent: Boolean,
)

@Serializable
enum class BusinessSector(val label: String) {
  TECHNOLOGY("Technology"),
  HEALTHCARE("Healthcare"),
  RETAIL("Retail"),
  MANUFACTURING("Manufacturing"),
  MEDIA("Media"),
  HOSPITALITY("Hospitality"),
  FINANCE("Finance"),
  TRANSPORTATION("Transportation"),
  REAL_ESTATE("Real Estate"),
}

@Serializable
data class BusinessRecord(
  val id: Long,
  val ownerCharId: Long,
  val name: String,
  val sector: BusinessSector,
  val countryId: String,
  val cityId: String,
  val foundedYear: Int,
  val ownershipPct: Double,
  val totalShares: Long,
  val valuation: Long,
  val cashReserve: Long,
  val quarterlyRevenue: Long,
  val quarterlyExpenses: Long,
  val quarterlyProfit: Long,
  val debt: Long,
  val employeesCount: Int,
  val branchesCount: Int,
  val reputation: Int,
  val status: String,
  val wagePerEmployeeAnnual: Long = 0L,
  val isPubliclyOwned: Boolean = false,
  val publicOwnershipPct: Double = 0.0,
  val subsidyReceivedTotal: Long = 0L,
)

@Serializable
data class PropertyRecord(
  val id: Long,
  val ownerCharId: Long,
  val countryId: String,
  val cityId: String,
  val propertyType: String,
  val title: String,
  val purchasePrice: Long,
  val currentValue: Long,
  val mortgageRemaining: Long,
  val monthlyPayment: Long,
  val monthlyRentIncome: Long,
  val conditionPct: Int,
  val purchasedYear: Int,
  val interiorStyle: PropertyInteriorStyle = PropertyInteriorStyle.BASIC,
  val isPrimaryResidence: Boolean = false,
  val lifestylePrestige: Int = 0,
)

@Serializable
data class FinancialAccount(
  val id: Long,
  val characterId: Long,
  val accountType: String,
  val institutionName: String,
  val balance: Long,
  val interestRatePct: Double,
  val monthlyContribution: Long,
  val openedYear: Int,
)

@Serializable
data class LoanRecord(
  val id: Long,
  val characterId: Long,
  val loanType: String,
  val principal: Long,
  val remainingBalance: Long,
  val annualInterestRatePct: Double,
  val monthlyPayment: Long,
  val remainingMonths: Int,
  val originatedYear: Int,
)

@Serializable
data class ElectionRecord(
  val id: Long,
  val countryId: String,
  val regionId: String?,
  val officeTypeId: String,
  val electionYear: Int,
  val status: String,
  val turnoutPct: Double,
  val winnerCharId: Long?,
  val winningPartyId: String?,
  val coalitionFormed: String?,
)

@Serializable
data class ElectionCandidate(
  val id: Long,
  val electionId: Long,
  val characterId: Long,
  val candidateName: String,
  val partyId: String?,
  val campaignBudget: Long,
  val pollSharePct: Double,
  val debateScore: Int,
  val mediaCoverage: Int,
  val votesReceived: Long,
  val isWinner: Boolean,
)

@Serializable
data class GovernmentOfficeHolder(
  val id: Long,
  val countryId: String,
  val regionId: String?,
  val officeTypeId: String,
  val officeTitle: String,
  val holderCharId: Long,
  val holderName: String,
  val partyId: String?,
  val termStartYear: Int,
  val termEndYear: Int,
  val approvalRating: Int,
  val isAppointed: Boolean,
)

@Serializable
data class LegislatureBill(
  val id: Long,
  val countryId: String,
  val title: String,
  val category: String,
  val sponsorCharId: Long,
  val sponsoringPartyId: String?,
  val proposedYear: Int,
  val status: String,
  val votesFor: Int,
  val votesAgainst: Int,
  val fiscalImpact: Long,
  val approvalImpact: Int,
  val summary: String,
)

@Serializable
data class SocialPost(
  val id: Long,
  val authorCharId: Long,
  val authorName: String,
  val handle: String,
  val year: Int,
  val month: Int,
  val content: String,
  val likes: Int,
  val reposts: Int,
  val isPlayerPost: Boolean,
)

@Serializable
data class AchievementRecord(
  val code: String,
  val title: String,
  val description: String,
  val category: String,
  val unlockedYear: Int? = null,
  val isUnlocked: Boolean = false,
)
